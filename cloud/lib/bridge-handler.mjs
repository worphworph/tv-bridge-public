import {randomUUID,timingSafeEqual,createHash} from 'node:crypto';
import {actionTool,validateSteps,capabilitiesFor,supportedAction,supportedStep,describeExecution,canClaimInMode,classifyAck,validateWaitMs,waitForReceipt,validProtocol15Receipt} from './actions.mjs';
import {transferStore,fileTool,validId,MAX_EXPORT,MAX_READ} from './transfers.mjs';
import {matchCredential} from './auth.mjs';
import {active,commandOf,remember,summary,setCommand,ledgerFull,publicationPossible,publicationBlocked} from './queue.mjs';
import {verifyBuildTicket} from './build-ticket.mjs';
// Shared relay contract; each host supplies isolated storage and credentials.
export function createBridgeHandler({storage,transaction,env,BlobPreconditionFailedError,version='0.5.2',signals=null}) {
const {get,put,list,del,head}=storage;
const fileProgress=(c,n)=>({
 chunks_requested:c.requested?.length??c.requestedCount??null,highest_requested_index:c.progress??null,total_chunks:c.file.chunks,
 legacy_requested_estimate:c.requested==null&&c.requestedCount==null?((c.progress??-1)+1):null,
 chunks_served:c.served?.length??c.servedCount??null,chunks_saved:c.savedChunks??null,
 request_attempts:c.requestAttempts??null,retries:c.requestAttempts==null?null:Math.max(0,c.requestAttempts-(c.requested?.length??c.requestedCount??0)),
 last_progress_at:c.lastProgressAt??null,seconds_since_progress:c.lastProgressAt==null?null:Math.max(0,Math.floor((n-c.lastProgressAt)/1000)),
 stalled:c.state==='claimed'&&c.lastProgressAt!=null?n-c.lastProgressAt>=30000:null,
 commit_started:c.commitStarted===true,progress_reporting:c.progressReporting===true,
 last_failure:c.lastFailure??null,device_retries:c.deviceRetries??null
});
const canCancel=c=>c?.file&&(c.state==='queued'||c.state==='claimed'&&
 (c.progressReporting===true?!c.commitStarted:c.file.chunks>0&&(c.progress??-1)<c.file.chunks-1));
const isDiscarded=(s,key,n)=>!!s.sealedStages?.[key]||(s.discarded?.[key]??0)>n;
function isPinned(s,id,reverse){return active(s.command)&&(reverse?s.command.export&&s.command.id===id:s.command.file?.id===id);}
async function deleting(id,reverse,deleteBytes){const key=(reverse?'export:':'file:')+id;
 const allowed=await transaction((s,n)=>{if(isPinned(s,id,reverse))return false;s.discarded??={};if(!s.discarded[key]&&Object.keys(s.discarded).length>=512)throw Error('recovery capacity');if(s.stageLocks?.[key])return false;
  const sealed=s.sealedStages?.[key];if(sealed&&sealed.cleanupAfter>n)return false;
  s.discarded[key]=Math.max(s.discarded[key]??0,n+48*3600000);return {token:sealed?.token??null};});
 if(!allowed)return false;
 await deleteBytes();
 if(allowed.token)await transaction(s=>{if(s.sealedStages?.[key]?.token===allowed.token)delete s.sealedStages[key];});
 return true;
}
async function stageWrite(id,reverse,fn){const key=(reverse?'export:':'file:')+id,token=randomUUID();
 const ok=await transaction((s,n)=>{s.stageLocks??={};if(s.stageLocks[key]||(s.discarded?.[key]??0)>n||s.sealedStages?.[key]||Object.keys(s.stageLocks).length>=128||(!reverse&&isPinned(s,id,false))||(reverse&&!isPinned(s,id,true)))return false;s.stageLocks[key]={token,started:n};return true;});
 if(!ok)throw Error('stage operation blocked');
 let result,failure,failed=false;
 try{result=await fn();}catch(e){failure=e;failed=true;}
 // Check ownership and release atomically. A sealed request can complete or
 // fail after writing R2; in either case only its exact unreachable identity
 // is eligible for cleanup, not an active transfer or another stage.
 const outcome=await transaction((s,n)=>{
  if(s.stageLocks?.[key]?.token===token){delete s.stageLocks[key];return 'owned';}
  const sealed=s.sealedStages?.[key];
  if(sealed?.token===token){sealed.cleanupAfter=n;return 'sealed';}
  return 'lost';
 });
 if(outcome==='sealed'){
  try{await (reverse?exports:transfers).discard(id);}catch(e){console.warn('Sealed stage cleanup pending',e.name);}
  throw Error('stage operation sealed');
 }
 if(outcome!=='owned')throw Error('stage operation sealed');
 if(failed)throw failure;
 return result;
}
async function cleanupSealedStages(){
 const due=await transaction((s,n)=>Object.entries(s.sealedStages??{}).filter(([,v])=>v.cleanupAfter<=n).slice(0,8).map(([key])=>key));
 for(const key of due)try{const [kind,id]=key.split(':');await (kind==='export'?exports:transfers).discard(id);}catch(e){console.warn('Sealed stage cleanup pending',e.name);}
}
const transfers=transferStore(storage,false,{discard:(id,fn)=>deleting(id,false,fn),write:(id,fn)=>stageWrite(id,false,fn)});
const exports=transferStore(storage,true,{discard:(id,fn)=>deleting(id,true,fn),write:(id,fn)=>stageWrite(id,true,fn)});
// Optional hints are never authoritative; losing them must not lose or replay work.
async function hint(kind,id){if(!signals)return;try{await signals.notify(kind,id);}catch{}}
async function waitReceipt(initial,wait){
 const options={onError:e=>reportFailure('receipt_wait',e)};
 if(signals&&initial?.id)options.sleep=async ms=>{
  const start=performance.now();
  let signaled=false;
  try{signaled=await signals.wait(initial.id,Math.max(1,Math.min(3000,Math.ceil(ms))))===true;}catch{}
  const remaining=ms-(performance.now()-start);
  if(!signaled&&remaining>0)await new Promise(r=>setTimeout(r,remaining));
 };
 return waitForReceipt(initial,wait,commandReceipt,options);
}
async function signalQueued(result){if(result?.state==='queued')await hint('queued',result.id);return result;}

const idempotencyProperties={request_id:{type:'string',maxLength:36},request_time_ms:{type:'integer',minimum:0}};
const withIdempotency=t=>({...t,description:t.description+' For mutating queue requests (and ordinary file init), optional UUID request_id and request_time_ms (Unix milliseconds) together deduplicate one exact request for five minutes; reuse both only to recover a lost response.',inputSchema:{...t.inputSchema,properties:{...t.inputSchema.properties,...idempotencyProperties}}});
const tools=[withIdempotency(actionTool),withIdempotency(fileTool),
{name:'tv_queue_status',description:'List redacted active, in-flight staging and recent command states; one physical execution slot. No URLs or page bodies.',inputSchema:{type:'object',properties:{},additionalProperties:false},annotations:{readOnlyHint:true}},
{name:'tv_queue_control',description:'Cancel an exact queued command before claim, acknowledge an exact uncertain outcome after user-authorized manual verification, or seal a specifically identified stage lock without reusing its identity. Never retries a command or claims undo. Abandon leaves outcome unknown.',inputSchema:{type:'object',properties:{op:{enum:['cancel_queued','resolve_uncertain','seal_staging']},id:{type:'string',maxLength:36},expected_state:{enum:['queued','uncertain','stage_locked']},stage_kind:{enum:['file','export']},expected_started_at:{type:'integer'},resolution:{enum:['abandoned_unknown','observed_effect','observed_no_effect']},confirmed:{type:'boolean'}},required:['op','id','expected_state','confirmed'],additionalProperties:false},annotations:{readOnlyHint:false,destructiveHint:true,idempotentHint:true}},
{name:'tv_capabilities',description:'Read supported native browser actions for the paired device. Does not retrieve browsing data.',inputSchema:{type:'object',properties:{},additionalProperties:false},annotations:{readOnlyHint:true}},

{name:'tv_status',description:'Check whether the paired TV browser was recently active.',inputSchema:{type:'object',properties:{},additionalProperties:false},annotations:{readOnlyHint:true,openWorldHint:false}},
{name:'tv_open_url',description:'Open an HTTP(S) page on the user’s paired TV when explicitly requested. Returns queued status; check tv_command_status for acknowledgement. Never claim the page loaded.',inputSchema:{type:'object',properties:{url:{type:'string',maxLength:2048},...idempotencyProperties},required:['url'],additionalProperties:false},annotations:{readOnlyHint:false,destructiveHint:false,openWorldHint:true,idempotentHint:false}},
{name:'tv_command_status',description:'Check command receipt and execution summary. Optional wait_ms up to 8000 waits for the existing receipt without re-executing the command. Requested/partial/uncertain outcomes do not establish actual UI effects. Do not automatically replay actions.',inputSchema:{type:'object',properties:{id:{type:'string'},wait_ms:{type:'integer',minimum:0,maximum:8000}},required:['id'],additionalProperties:false},annotations:{readOnlyHint:true,openWorldHint:false}}
];
function authorized(req,key){const auth=req.headers.authorization;return typeof auth==='string'&&auth.startsWith('Bearer ')&&matchCredential(env,key,auth.slice(7));}
function validPathKey(req){return matchCredential(env,'CONTROLLER_TOKEN',req.query.key);}
// The public relay cannot distribute a device credential or signing key.
function body(req,max=49152){const b=typeof req.body==='string'?JSON.parse(req.body):req.body??{};if(!b||typeof b!=='object'||Array.isArray(b)||Buffer.byteLength(JSON.stringify(b))>max)throw Error('invalid request');return b;}
function validUrl(v){if(typeof v!=='string'||v.length>2048||/[\u0000-\u0020\u007f]/.test(v))throw Error('Invalid URL');const u=new URL(v);if(!['https:','http:'].includes(u.protocol)||!u.hostname||u.username||u.password||u.href.length>2048)throw Error('Only HTTP(S) URLs without embedded credentials are permitted.');return u.href;}
function storageReason(e){
 const m=String(e?.message??'');
 const known=['storage conflict; retry','invalid request','Unknown tool','Missing id','file in use','stage operation blocked','stage operation sealed','request key expired or invalid','request conflict','file missing or expired','not ready or expiry too close','missing chunks','recovery capacity','invalid file id'];
 if(known.includes(m))return m;
 const rules=[['quota',/quota|usage limit|limit exceeded|store.*suspend|payment required/i],['rate_limit',/rate.limit|too many requests|throttl/i],['precondition',/precondition|etag|if.match/i],['not_found',/not found|404/i],['access',/unauthorized|forbidden|access denied|403|401/i],['timeout',/timeout|timed out|abort/i],['json',/json|unexpected token|unexpected end/i],['network',/fetch failed|network|socket|connection/i],['service',/503|502|500|unavailable|internal server/i]];
 const reason=rules.find(([,re])=>re.test(m))?.[0]??'other';
 const status=Number(e?.statusCode??e?.status??m.match(/\b(400|401|403|404|409|412|429|500|502|503|504)\b/)?.[1]);
 return reason+(Number.isInteger(status)&&status>=400&&status<=599?':'+status:'');
}
function reportFailure(phase,e){console.error('Bridge failure',phase,String(e?.name??'Error').replace(/[^a-zA-Z0-9_]/g,'').slice(0,60),storageReason(e));}
const online=(s,n)=>s.lastSeen>0&&n-s.lastSeen<25000;
async function commandReceipt(id){
 return transaction((s,n)=>{
  const c=commandOf(s,id);
  if(!c)return {id,state:'unknown'};
  const execution=describeExecution(c.result)??c.execution;
  return {id,state:c.state,...(c.lateReceiptUnverified?{late_receipt_unverified:true}:{}),...(Number.isSafeInteger(c.created)&&Number.isSafeInteger(c.claimedAt)?{timing:{queue_ms:Math.max(0,c.claimedAt-c.created),...(Number.isSafeInteger(c.finished)?{claim_to_ack_ms:Math.max(0,c.finished-c.claimedAt),relay_total_ms:Math.max(0,c.finished-c.created)}:{})}}:{}),...(c.file?{progress:fileProgress(c,n),can_cancel:!!canCancel(c)}:{}),...(c.result?{result:c.result}:{}),...(execution?{execution}:{}),...(c!==s.command&&!c.result?{receipt_payload_retained:false}:{})};
 });
}
function idempotency(name,args,n,s){
 if(args?.request_id===undefined&&args?.request_time_ms===undefined)return {};
 if(!validId(args.request_id)||!Number.isSafeInteger(args.request_time_ms)||args.request_time_ms>n+30000||n-args.request_time_ms>=300000)throw Error('request key expired or invalid');
 const canonical=v=>Array.isArray(v)?v.map(canonical):v&&typeof v==='object'?Object.fromEntries(Object.keys(v).sort().map(k=>[k,canonical(v[k])])):v;
 const {request_id,request_time_ms,wait_ms,...payload}=args;
 const requestHash=createHash('sha256').update(JSON.stringify(canonical({name,payload,request_time_ms}))).digest('hex');
 const previous=[s.command,...s.commandHistory??[]].find(c=>c?.requestId===request_id);
 if(previous)return {duplicate:previous.requestHash===requestHash?{id:previous.id,state:previous.state,deduplicated:true}:{state:'request_conflict'}};
 return {requestId:request_id,requestHash,requestExpires:request_time_ms+300000};
}
async function runTool(name,args){
if(name==='tv_queue_status')return transaction((s,n)=>({schema_revision:1,execution:'single_slot',staging_locks:Object.entries(s.stageLocks??{}).map(([id,v])=>({id:id.slice(id.indexOf(':')+1),kind:id.split(':')[0],started_at:v.started})),staging_cleanup:Object.entries(s.sealedStages??{}).map(([id,v])=>({id:id.slice(id.indexOf(':')+1),kind:id.split(':')[0],state:v.cleanupAfter>n?'awaiting_old_write':'cleanup_pending'})),active:active(s.command)?summary(s.command,n):null,recent:[s.command,...s.commandHistory??[],...s.fileReceipts??[]].filter((c,i,a)=>c&&!active(c)&&a.findIndex(x=>x?.id===c.id)===i).map(c=>summary(c,n))}));
if(name==='tv_queue_control'){
 if(!validId(args?.id)||args.confirmed!==true||!['cancel_queued','resolve_uncertain','seal_staging'].includes(args.op))throw Error('invalid request');
 const result=await transaction((s,n)=>{if(args.op==='seal_staging'){if(args.expected_state!=='stage_locked'||!['file','export'].includes(args.stage_kind)||!Number.isSafeInteger(args.expected_started_at))throw Error('invalid request');const k=args.stage_kind+':'+args.id,l=s.stageLocks?.[k];if(!l||l.started!==args.expected_started_at)return {state:'lock_changed'};s.discarded??={};if(!s.discarded[k]&&Object.keys(s.discarded).length>=512)throw Error('recovery capacity');s.discarded[k]=n+48*3600000;s.sealedStages??={};s.sealedStages[k]={token:l.token,cleanupAfter:s.discarded[k]};delete s.stageLocks[k];return {id:args.id,state:'sealed',outcome:'unknown',reuse_allowed:false,cleanup_pending:true};}const c=commandOf(s,args.id);if(!c)return {id:args.id,state:'unknown'};
  if(args.op==='cancel_queued'&&args.expected_state==='queued'){if(c.state==='cancelled')return summary(c,n);if(c.state!=='queued'||c!==s.command)return {id:c.id,state:c.state,reason:'not_queued'};c.state='cancelled';c.finished=n;remember(s,c,n);return summary(c,n);}
  if(args.op==='resolve_uncertain'&&args.expected_state==='uncertain'&&['abandoned_unknown','observed_effect','observed_no_effect'].includes(args.resolution)){if(c.state!=='uncertain')return {id:c.id,state:c.state,reason:'not_uncertain'};if(c.resolution&&c.resolution!==args.resolution)return {id:c.id,state:c.state,reason:'already_resolved'};c.resolution=args.resolution;remember(s,c,n);return summary(c,n);}
  throw Error('invalid request');});await hint('receipt',args.id);return result;
}

if(name==='tv_status')return transaction((s,n)=>({online:online(s,n),last_seen_seconds:s.lastSeen?Math.floor((n-s.lastSeen)/1000):null,mode:s.mode??'normal',...(active(s.command)?{active_command:summary(s.command,n)}:{}),...(active(s.command)&&s.command.file?{active_transfer:{id:s.command.id,state:s.command.state,can_cancel:!!canCancel(s.command),progress:fileProgress(s.command,n)}}:{})}));
if(name==='tv_capabilities')return transaction((s,n)=>({online:online(s,n),queue_schema_revision:1,idempotency_window_seconds:300,queue_execution:'single_slot',queue_operations:['status','cancel_queued','resolve_uncertain','seal_staging'],protocol:s.protocol??1,mode:s.mode??'normal',actions:(s.protocol??1)>=2?capabilitiesFor(s.protocol??1):[],file_transfer:(s.protocol??1)>=3,max_file_bytes:((s.protocol??1)>=4?512:128)*1024*1024,reverse_transfer:(s.protocol??1)>=5,max_export_bytes:(s.protocol??1)>=5?MAX_EXPORT:0}));
if(name==='tv_file'){
 if(args?.op==='export'){
  if(typeof args.download_id!=='string'||!/^[0-9]{1,19}$/.test(args.download_id)||typeof args.expected_name!=='string'||!args.expected_name.trim()||Buffer.byteLength(args.expected_name)>180)throw Error('invalid export selection');
  return signalQueued(await transaction((s,n)=>{
   const key=idempotency(name,args,n,s);if(key.duplicate)return key.duplicate;
   if(!online(s,n))return {state:'offline'};
   if((s.protocol??1)<5)return {state:'update_required'};
   if(s.mode==='files_only')return {state:'files_only'};
   if(s.mode==='media')return {state:'media_only'};if(s.mode==='local_blocked')return {state:'local_blocked'};
   if(active(s.command))return {state:'busy',id:s.command.id};
   if(ledgerFull(s,n))return {state:'recovery_required'};
   const id=randomUUID();setCommand(s,{id,...key,export:{download_id:args.download_id,expected_name:args.expected_name},state:'queued',created:n,expires:n+30000},n);return {id,state:'queued',expires_in_seconds:30};
  }));
 }
 if(args?.op==='status'&&await transaction((s,n)=>isDiscarded(s,'file:'+args.file_id,n)))return {id:args.file_id,state:'sealed'};
 if(args?.op==='list_received'){const result=await exports.stage({op:'list'});result.files=await transaction((s,n)=>result.files.filter(x=>!isDiscarded(s,'export:'+x.id,n)));return result;}
 if(['read_received','read_received_range','read_received_text'].includes(args?.op)&&await transaction((s,n)=>isDiscarded(s,'export:'+args.file_id,n)))return {state:'sealed'};
 if(args?.op==='read_received')return exports.readExport(args.file_id,args.offset??0,args.length??16384);
 if(args?.op==='read_received_range')return exports.readExport(args.file_id,args.offset??0,args.length??16384,true);
 if(args?.op==='read_received_text')return exports.readExportText(args.file_id);
 if(args?.op==='discard_received'){
  if(await transaction(s=>active(s.command)&&s.command.export&&s.command.id===args.file_id))throw Error('file in use');
  return exports.stage({op:'discard',file_id:args.file_id});
 }
 if(args?.op==='cancel'){
  if(!validId(args.command_id))throw Error('invalid request');
  const result=await transaction((s,n)=>{
   const c=commandOf(s,args.command_id);
   if(!c?.file)return {id:args.command_id,state:'unknown'};
   if(c.state==='cancelled')return {id:c.id,state:'cancelled',restart:'from_zero'};
   if(c!==s.command||!canCancel(c))return {id:c.id,state:c.state,can_cancel:false,reason:'publication_uncertain_or_terminal'};
   c.state='cancelled';c.finished=n;remember(s,c,n);
   return {id:c.id,state:'cancelled',restart:'from_zero',progress:fileProgress(c,n)};
  });
  if(result.state==='cancelled')await hint('receipt',result.id);
  return result;
 }
 if(args?.op==='retry'){
  if(args.request_id!==undefined||args.request_time_ms!==undefined){const old=await transaction((s,n)=>idempotency(name,args,n,s).duplicate);if(old)return old;}
  if(!validId(args.command_id))throw Error('invalid request');
  const previous=await transaction(s=>commandOf(s,args.command_id));
  if(!previous?.file||!['cancelled','expired'].includes(previous.state)||previous.commitStarted||
    (!previous.progressReporting&&(previous.progress??-1)>=previous.file.chunks-1&&previous.claimedAt))
   return {state:'restart_not_safe'};
  const m=await transfers.ready(previous.file.id);
  // A new identity, never a replay or a claimed resume. Installation must be separately requested.
  return signalQueued(await transaction((s,n)=>{
   const key=idempotency(name,args,n,s);if(key.duplicate)return key.duplicate;
   if(!online(s,n))return {state:'offline'};
   if((s.protocol??1)<3)return {state:'update_required'};
   if(s.mode==='media'||s.mode==='local_blocked')return {state:s.mode};
   if(isDiscarded(s,'file:'+m.id,n))return {state:'file_discarded'};
   if(s.stageLocks?.['file:'+m.id])return {state:'stage_busy_or_uncertain'};
   const original=commandOf(s,args.command_id);
   if(!original||publicationBlocked(s,m.id)||original.restartedAs)return {state:'restart_already_requested',id:original?.restartedAs??null};
   if(active(s.command))return {state:'busy',id:s.command.id};
   if(ledgerFull(s,n))return {state:'recovery_required'};
   const id=randomUUID();original.restartedAs=id;remember(s,original,n);setCommand(s,{id,...key,file:{...m,install:false},state:'queued',created:n,expires:n+30000},n);
   return {id,state:'queued',restart:'from_zero',previous_id:previous.id,expires_in_seconds:30};
  }));
 }
 if(args?.op==='send'){
  if(args.request_id!==undefined||args.request_time_ms!==undefined){const old=await transaction((s,n)=>idempotency(name,args,n,s).duplicate);if(old)return old;}
  const m=await transfers.ready(args.file_id),install=args.install===true;
  if(install&&m.kind!=='build')throw Error('only TV Bridge build installer supported');
  return signalQueued(await transaction((s,n)=>{
   const key=idempotency(name,args,n,s);if(key.duplicate)return key.duplicate;
   if(!online(s,n))return {state:'offline'};
   if((s.protocol??1)<3)return {state:'update_required'};
   if(s.mode==='files_only'&&install)return {state:'files_only'};
   if(s.mode==='media')return {state:'media_only'};if(s.mode==='local_blocked')return {state:'local_blocked'};
   if((s.protocol??1)<4&&m.size>128*1024*1024)return {state:'file_too_large_for_device',max_file_bytes:128*1024*1024};
   if(active(s.command))return {state:'busy',id:s.command.id};
   if(ledgerFull(s,n))return {state:'recovery_required'};
   if(isDiscarded(s,'file:'+m.id,n))return {state:'file_discarded'};
   if(s.stageLocks?.['file:'+m.id])return {state:'stage_busy_or_uncertain'};
   if(publicationBlocked(s,m.id))return {state:'publication_uncertain_or_already_published'};
   const id=randomUUID();setCommand(s,{id,...key,file:{...m,install},state:'queued',created:n,expires:n+30000},n);return {id,state:'queued',expires_in_seconds:30};
  }));
 }
 if(args?.op==='discard'){
  const busy=await transaction(s=>active(s.command)&&s.command.file?.id===args.file_id);
  if(busy)throw Error('file in use');
 }
 const staged=await transfers.stage(args??{});if(args?.op==='list')staged.files=await transaction((s,n)=>staged.files.filter(x=>!isDiscarded(s,'file:'+x.id,n)));if(args?.op==='latest'&&staged.file&&await transaction((s,n)=>isDiscarded(s,'file:'+staged.file.id,n)))return {file:null};return staged;
}
if(name==='tv_action'){
 const steps=validateSteps(args?.steps),wait=validateWaitMs(args?.wait_ms??(steps.some(x=>x.action==='tabs.open_state'||x.action==='native.filters'||x.args?.return_state==='yes')?8000:0));
 const queued=await transaction((s,n)=>{
  const key=idempotency(name,args,n,s);if(key.duplicate)return key.duplicate;
   if(!online(s,n))return {state:'offline'};
  if(steps.some(x=>!supportedStep(x,s.protocol??1)))return {state:'update_required'};
  if(active(s.command))return {state:'busy',id:s.command.id};
   if(ledgerFull(s,n))return {state:'recovery_required'};
  if(!canClaimInMode({steps},s.mode))return {state:s.mode==='files_only'?'files_only':s.mode==='local_blocked'?'local_blocked':'media_only'};
  const id=randomUUID();setCommand(s,{id,...key,steps,state:'queued',created:n,expires:n+30000},n);return {id,state:'queued',expires_in_seconds:30};
 });
 await signalQueued(queued);
 return waitReceipt(queued,wait);
}
if(name==='tv_open_url'){const url=validUrl(args?.url);return signalQueued(await transaction((s,n)=>{const key=idempotency(name,args,n,s);if(key.duplicate)return key.duplicate;
   if(!online(s,n))return {state:'offline'};if(s.mode==='files_only')return {state:'files_only'};if(s.mode==='media')return {state:'media_only'};if(s.mode==='local_blocked')return {state:'local_blocked'};if(active(s.command))return {state:'busy',id:s.command.id};
   if(ledgerFull(s,n))return {state:'recovery_required'};const id=randomUUID();setCommand(s,{id,...key,url,state:'queued',created:n,expires:n+30000},n);return {id,state:'queued',expires_in_seconds:30};}));}
if(name==='tv_command_status'){if(typeof args?.id!=='string')throw Error('Missing id');const wait=validateWaitMs(args.wait_ms);return waitReceipt(await commandReceipt(args.id),wait);}
throw Error('Unknown tool');
}
return async function handler(req,res){
const send=(code,data)=>{res.setHeader('Cache-Control','no-store');res.setHeader('X-Content-Type-Options','nosniff');res.status(code);return data===undefined?res.end():res.json(data);};
const route=req.query.route;
try{
if(route==='health'&&req.method==='GET')return send(200,{ok:true,version,queue_schema_revision:1});
if(route==='build-file'){
 if(req.method!=='POST')return send(404,{error:'not found'});
 const args=body(req,3200000);
 // Optional file staging uses scoped tickets only.
 const allowed=verifyBuildTicket(env.BUILD_TICKET_KEY,req.headers.authorization,args.op);
 if(!allowed)return send(404,{error:'not found'});
 try{
  if(args.op==='probe'){
   const bytes=Buffer.from('TV Bridge staging probe'),sha256=createHash('sha256').update(bytes).digest('hex');
   let m;
   try{
    m=await transfers.stage({op:'init',name:'probe.apk',size:bytes.length,sha256},true);
    await transfers.stage({op:'chunk',file_id:m.id,index:0,data:bytes.toString('base64')},true);
    await transfers.stage({op:'finish',file_id:m.id},true);
    const got=await transfers.getChunk(m.id,0);
    if(!got.equals(bytes))throw Error('probe mismatch');
    return send(200,{ok:true,stage:'complete'});
   }finally{if(m)await transfers.discard(m.id);}
  }
  return send(200,await transfers.stage(args,true,req.binaryChunk));
 }catch(e){
  const raw=String(e.message??'');
  const reason=raw==='R2 safety budget exhausted or unavailable'?'r2_budget_exhausted_or_unavailable':['invalid filename','build must be APK','invalid metadata','invalid chunk index','invalid base64','invalid chunk length','file missing or expired','upload already finished','missing chunks','wrong chunk size','probe mismatch','not ready','missing chunk','unsupported transfer operation'].includes(raw)?raw:'storage_error';
  // Only return fixed diagnostic codes; never expose credentials or file contents.
  console.error('Build staging failed:',String(args.op).replace(/[^a-z]/g,'').slice(0,16),reason,e.name);
  return send(['storage_error','r2_budget_exhausted_or_unavailable'].includes(reason)?503:400,{error:reason,operation:String(args.op).replace(/[^a-z]/g,'').slice(0,16)});
 }
}
if(route==='export-upload'){
 if(req.method!=='POST'||!authorized(req,'DEVICE_TOKEN'))return send(401,{error:'unauthorized'});
 const a=body(req,3200000);
 if(!validId(a.id)||!['init','chunk','finish'].includes(a.op))return send(400,{error:'invalid upload'});
 const selection=await transaction((s,n)=>{
  const c=s.command;if(c?.id!==a.id||c.state!=='claimed'||!c.export)return null;
  if(n-s.lastSeen>=15000)s.lastSeen=n;
  return c.export;
 });
 if(!selection)return send(404,{error:'not found'});
 if(a.op==='init'){
  if(a.name!==selection.expected_name)return send(409,{error:'export changed'});
  return send(200,await exports.initExport(a.id,a));
 }
 return send(200,await exports.stage({op:a.op,file_id:a.id,index:a.index,data:a.data}));
}
if(route==='file-progress'){
 if(req.method!=='POST'||!authorized(req,'DEVICE_TOKEN'))return send(401,{error:'unauthorized'});
 const a=body(req);
 if(!validId(a.id)||!Number.isInteger(a.saved_chunks)||a.saved_chunks<0||a.commit!==undefined&&typeof a.commit!=='boolean'||a.retries!==undefined&&(!Number.isInteger(a.retries)||a.retries<0||a.retries>8192))
  return send(400,{error:'invalid progress'});
 const result=await transaction((s,n)=>{
  const c=s.command;if(c?.id!==a.id||c.state!=='claimed'||!c.file||!c.progressReporting)return null;
  if(a.saved_chunks>c.file.chunks||a.saved_chunks<(c.savedChunks??0)||a.saved_chunks>(c.served?.length??0)||Array.from({length:a.saved_chunks},(_,i)=>i).some(i=>!c.served?.includes(i))||
    a.commit===true&&a.saved_chunks!==c.file.chunks)return false;
  if(a.retries!==undefined)c.deviceRetries=Math.max(c.deviceRetries??0,a.retries);
  if(a.saved_chunks>(c.savedChunks??0)){c.savedChunks=a.saved_chunks;c.lastProgressAt=n;c.expires=n+4*60*1000;}
  if(n-s.lastSeen>=15000)s.lastSeen=n;
  if(a.commit===true&&!c.commitStarted){c.commitStarted=true;c.lastProgressAt=n;c.expires=n+4*60*1000;}
  return {ok:true,saved_chunks:c.savedChunks??0,commit_started:c.commitStarted===true};
 });
 return result===null?send(409,{error:'transfer_inactive'}):result===false?send(409,{error:'invalid_progress'}):send(200,result);
}
if(route==='file-chunk'){
 if(req.method!=='GET'||!authorized(req,'DEVICE_TOKEN'))return send(401,{error:'unauthorized'});
 if(!validId(req.query.id)||typeof req.query.index!=='string'||!/^\d{1,4}$/.test(req.query.index))return send(404,{error:'not found'});
 const index=Number(req.query.index);
 const file=await transaction((s,n)=>{
  const c=s.command;if(c?.id!==req.query.id||c.state!=='claimed'||!c.file||index>=c.file.chunks)return null;
  if(n-s.lastSeen>=15000)s.lastSeen=n;
  if(c.requested===undefined&&c.progress===undefined)c.requested=[];
  if(index>(c.progress??-1))c.progress=index;
  if(c.requested){if(!c.requested.includes(index))c.requested.push(index);c.requestAttempts=(c.requestAttempts??0)+1;}
  return c.file;
 });
 if(!file)return send(404,{error:'transfer_inactive'});
 let bytes;
 try{bytes=await transfers.getChunk(file.id,index,true);}catch(e){
  await transaction((s,n)=>{const c=s.command;if(c?.id===req.query.id&&c.state==='claimed')c.lastFailure={code:storageReason(e),at:n,index};});
  return send(503,{error:'chunk_unavailable'});
 }
 const allowed=await transaction((s,n)=>{
  const c=s.command;if(c?.id!==req.query.id||c.state!=='claimed'||!c.file)return false;
  c.served??=[];if(!c.served.includes(index)){c.served.push(index);c.lastProgressAt=n;c.expires=n+4*60*1000;}
  c.lastFailure=null;return true;
 });
 if(!allowed)return send(404,{error:'transfer_inactive'});
 res.setHeader('Cache-Control','no-store');res.setHeader('Content-Type','application/octet-stream');res.setHeader('Content-Length',bytes.length);res.setHeader('X-Content-Type-Options','nosniff');return res.status(200).end(bytes);
}
if(route==='mcp'||route==='mcp-key'){
 const allowed=route==='mcp-key'?validPathKey(req):authorized(req,'CONTROLLER_TOKEN');
 if(!allowed){if(route==='mcp'){res.setHeader('WWW-Authenticate','Bearer');return send(401,{error:'unauthorized'});}return send(404,{error:'not found'});}
 if(req.method!=='POST'){res.setHeader('Allow','POST');return send(405,{error:'POST only'});}
 const p=body(req,3200000);if(p.jsonrpc!=='2.0'||typeof p.method!=='string')return send(400,{error:'Invalid JSON-RPC'});
 const reply=result=>send(200,{jsonrpc:'2.0',id:p.id??null,result});
 if(p.method==='initialize')return reply({protocolVersion:['2025-03-26','2025-06-18','2025-11-25'].includes(p.params?.protocolVersion)?p.params.protocolVersion:'2025-03-26',capabilities:{tools:{}},serverInfo:{name:'TV Bridge',version}});
 if(p.method.startsWith('notifications/')&&p.id===undefined)return send(202);
 if(p.method==='ping')return reply({});
 if(p.method==='tools/list')return reply({tools});
 if(p.method==='tools/call'){try{const result=await runTool(p.params?.name,p.params?.arguments);const shot=['tv_command_status','tv_action'].includes(p.params?.name)?result?.result?.results?.[0]?.screenshot:null;if(shot?.image_base64){const data=shot.image_base64;delete shot.image_base64;return reply({content:[{type:'text',text:JSON.stringify(result)},{type:'image',data,mimeType:'image/jpeg'}]});}return reply({content:[{type:'text',text:JSON.stringify(result)}]});}catch(e){reportFailure('mcp_call',e);return reply({isError:true,content:[{type:'text',text:JSON.stringify({error:storageReason(e),retry_without_verification:false})}]});}}
 return send(200,{jsonrpc:'2.0',id:p.id??null,error:{code:-32601,message:'Method not found'}});
}
if(route==='poll'||route==='ack'){
 if(!authorized(req,'DEVICE_TOKEN'))return send(401,{error:'unauthorized'});
 if(req.method!=='POST')return send(405,{error:'POST only'});
 if(route==='poll'&&body(req).diagnostic===true){
  await transaction((s,n)=>{s.lastDiagnostic=n;return true;});
  return send(200,{diagnostic_ok:true});
 }
 if(route==='poll'){
  const pollBody=body(req),requested=pollBody.protocol,protocol=requested===15&&pollBody.publication_recovery===true&&pollBody.native_filters===true&&pollBody.native_ui===true&&pollBody.native_ui_state===true&&pollBody.smart_zoom===true&&pollBody.semantic_zoom===true&&pollBody.native_ui_workflow===true&&pollBody.described_zoom===true?22:requested===15&&pollBody.publication_recovery===true&&pollBody.native_filters===true&&pollBody.native_ui===true&&pollBody.native_ui_state===true&&pollBody.smart_zoom===true&&pollBody.semantic_zoom===true&&pollBody.native_ui_workflow===true?21:requested===15&&pollBody.publication_recovery===true&&pollBody.native_filters===true&&pollBody.native_ui===true&&pollBody.native_ui_state===true&&pollBody.smart_zoom===true?20:requested===15&&pollBody.publication_recovery===true&&pollBody.native_filters===true&&pollBody.native_ui===true&&pollBody.native_ui_state===true?19:requested===15&&pollBody.publication_recovery===true&&pollBody.native_filters===true&&pollBody.native_ui===true?18:requested===15&&pollBody.publication_recovery===true&&pollBody.native_filters===true?17:requested===16||requested===15&&pollBody.publication_recovery===true?16:requested===15?15:requested===14?14:requested===13?13:requested===12?12:requested===11?11:requested===10?10:requested===9?9:requested===8?8:requested===7?7:requested===6?6:requested===5?5:requested===4?4:requested===3?3:requested===2?2:1;
  if(pollBody.mode!==undefined&&!['normal','media','files_only','local_blocked'].includes(pollBody.mode)||pollBody.mode==='files_only'&&protocol<8||pollBody.mode==='local_blocked'&&protocol<9)return send(400,{error:'invalid mode'});
  const mode=pollBody.mode??'normal';
  let cleanupDue=false;
  const result=await transaction((s,n)=>{
   if(n-(s.lastTransferCleanup??0)>3600000){s.lastTransferCleanup=n;cleanupDue=true;}
   if(n-s.lastSeen>=(protocol>=9?10000:15000)||s.protocol!==protocol||s.mode!==mode){s.lastSeen=n;s.protocol=protocol;s.mode=mode;}
   if(s.command?.state!=='queued')return {command:null};
   const c=s.command;if(!canClaimInMode(c,mode))return {command:null};if(c.steps&&c.steps.some(x=>!supportedStep(x,protocol))||c.file&&protocol<3||c.export&&protocol<5)return {command:null};
   const valid_for_ms=c.expires-n;c.state='claimed';c.claimedAt=n;s.lastSeen=n;
   if(c.file){
    c.progressReporting=pollBody.file_progress===true;c.lastProgressAt=n;
    c.expires=n+4*60*1000;
   }else if(c.export)c.expires=n+20*60*1000;
   else if(c.steps?.length===1&&c.steps[0].action==='downloads.recovery')c.expires=n+120000;
   return {command:{id:c.id,...(c.file?{file:{...c.file,...(c.progressReporting?{progress_reporting:true}:{})}}:c.export?{export:c.export}:c.steps?{steps:c.steps}:{url:c.url}),valid_for_ms}};
  });
  if(cleanupDue)try{await cleanupSealedStages();await transfers.cleanup();await exports.cleanup();}catch(e){console.warn('Transfer cleanup failed',e.name);}
  return send(200,result);
 }
 const a=body(req,500000);
 const ackHash=createHash('sha256').update(JSON.stringify({state:a.state,result:a.result??null})).digest('hex');
 let exported=null;
 if(a.state==='completed'&&a.result?.exported===true){try{exported=await exports.inspectExport(a.id);}catch{return send(409,{error:'export not verified'});}}
 const ack=await transaction((s,n)=>{const c=commandOf(s,a.id),classification=c?.state==='uncertain'&&c.claimedAt&&!c.ackHash?'new':classifyAck(c,a.id,ackHash);
  if(classification==='invalid')return null;
  if(classification==='duplicate')return {duplicate:true};
  let removeFile=null,removeExport=null;
  if(c.export){
   if(!['completed','rejected'].includes(a.state))return null;
   if(a.state==='completed'){
    if(isDiscarded(s,'export:'+c.id,n)||!exported||exported.id!==c.id||exported.name!==c.export.expected_name||a.result?.sha256!==exported.sha256||a.result?.size!==exported.size)return null;
    c.result={exported:true,file:exported};
   }else{c.result={error:'export_failed'};c.exportUnverified=true;}
   c.kind='export';
  }else if(c.file){
   if(!['completed','rejected'].includes(a.state)||!a.result||typeof a.result!=='object'||Array.isArray(a.result))return null;
   if(a.state==='completed'&&c.progressReporting&&!c.commitStarted)return null;
   if(a.state==='completed'&&(a.result.sha256!==c.file.sha256||a.result.size!==c.file.size||a.result.saved!==true))return null;
   if(a.state==='completed'&&c.file.kind==='file')removeFile=c.file.id;
   c.result=a.result;
  }else if(c.steps){
   if(!['completed','rejected'].includes(a.state)||!a.result||typeof a.result!=='object'||Array.isArray(a.result))return false;
   const shot=c.steps.length===1&&['page.screenshot','browser.screenshot'].includes(c.steps[0].action);
   if(Buffer.byteLength(JSON.stringify(a.result))>(shot?400000:40000))return false;
   if(c.steps.length===1){const step=c.steps[0];if(step.action==='downloads.recovery'&&a.state!==(Object.hasOwn(a.result,'error')?'rejected':'completed'))return false;if(!step.args&&c.state==='uncertain'){let validated=false;try{validated=validProtocol15Receipt(step,a.result);}catch{}if(!validated){c.ackHash=ackHash;c.lateReceiptUnverified=true;remember(s,c,n);return {};}}else if(!validProtocol15Receipt(step,a.result))return false;}
   if(shot&&a.result.results?.[0]?.screenshot){const image=a.result.results[0].screenshot;if(image.mime!=='image/jpeg'||typeof image.image_base64!=='string'||image.image_base64.length>349528||!/^[A-Za-z0-9+/]+={0,2}$/.test(image.image_base64)||!image.image_base64.startsWith('/9j/'))return false;}
   c.result=a.result;c.kind='control';c.steps=c.steps.map(x=>({action:x.action}));
  }else if(!['navigation_requested','rejected'].includes(a.state))return false;
  c.state=a.state==='rejected'&&(publicationPossible(c)||c.exportUnverified||a.result?.error==='ui_interrupted'||a.result?.error==='execution_failed')?'uncertain':a.state;c.finished=n;c.ackHash=ackHash;delete c.url;remember(s,c,n);return {removeFile,removeExport};});
 if(ack?.removeExport)try{await exports.discard(ack.removeExport);}catch(e){console.warn('Export cleanup failed',e.name);}
 if(ack?.removeFile)try{await transfers.discard(ack.removeFile);}catch(e){console.warn('Transfer cleanup failed',e.name);}
 if(ack)await hint('receipt',a.id);
 return send(ack?200:409,ack?{ok:true}:{error:'invalid acknowledgement'});
}
return send(404,{error:'not found'});
}catch(e){reportFailure('request_'+String(route).replace(/[^a-z-]/g,'').slice(0,32),e);return send(503,{error:'bridge unavailable'});}
}

}
