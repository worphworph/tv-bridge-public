import test from 'node:test';
import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
import {DatabaseSync} from 'node:sqlite';
import {readFileSync} from 'node:fs';
import worker from '../cloudflare/worker.mjs';
import {d1Transaction,r2Storage,r2Budget} from '../cloudflare/storage.mjs';

function database(payload={lastSeen:0,command:null}){
 const sqlDb=new DatabaseSync(':memory:');
 sqlDb.exec(readFileSync(new URL('../cloudflare/schema.sql',import.meta.url),'utf8'));
 let revision=0,text=JSON.stringify(payload),writes=0;
 return {get writes(){return writes;},get state(){return JSON.parse(text);},prepare(sql){
  if(sql.startsWith('UPDATE r2_budget'))return {bind(...args){return {async run(){const r=sqlDb.prepare(sql).run(...args);return {success:true,meta:{changes:Number(r.changes)}};}};}};
  if(sql.startsWith('SELECT'))return {async first(){return {revision,payload:text};}};
  assert.match(sql,/WHERE id = 1 AND revision = \?/);
  return {bind(next,old){return {async run(){
   if(old!==revision)return {success:true,meta:{changes:0}};
   text=next;revision++;writes++;return {success:true,meta:{changes:1}};
  }};}};
 }};
}
function bucket(){
 const data=new Map();
 return {
  async get(key,options){const v=data.get(key);if(!v)return null;
   const range=options?.range;
   return {...v,...(range?{range}:{}),body:new Response(range?v.bytes.subarray(range.offset,range.offset+range.length):v.bytes).body};
  },
  async head(key){return data.get(key)??null;},
  async put(key,value,{onlyIf}){
   const old=data.get(key);
   if(onlyIf.get('If-None-Match')==='*'&&old)return null;
   if(onlyIf.has('If-Match')&&(!old||onlyIf.get('If-Match')!=='"'+old.etag+'"'))return null;
   const bytes=Buffer.from(value),v={key,bytes,size:bytes.length,etag:createHash('sha256').update(bytes).digest('hex')};data.set(key,v);return v;
  },
  async list({prefix,limit=1000,cursor}){
   const all=[...data.values()].filter(v=>v.key.startsWith(prefix)).sort((a,b)=>a.key.localeCompare(b.key));
   const start=Number(cursor??0),objects=all.slice(start,start+limit);
   return {objects,truncated:start+limit<all.length,cursor:String(start+limit)};
  },
  async delete(keys){for(const key of Array.isArray(keys)?keys:[keys])data.delete(key);}
 };
}
function harness(initial){
 const env={BRIDGE_DB:database(initial),BRIDGE_FILES:bucket(),DEVICE_TOKEN:'d'.repeat(40),CONTROLLER_TOKEN:'c'.repeat(40)};
 async function call(path,body,role='device'){
  const headers={};if(role)headers.authorization='Bearer '+(role==='device'?env.DEVICE_TOKEN:env.CONTROLLER_TOKEN);
  const response=await worker.fetch(new Request('https://test.invalid'+path,{method:body===undefined?'GET':'POST',headers,body:body===undefined?undefined:JSON.stringify(body)}),env);
  return {status:response.status,body:await response.json()};
 }
 async function tool(name,args={}){
  const r=await call('/mcp',{jsonrpc:'2.0',id:1,method:'tools/call',params:{name,arguments:args}},'controller');
  assert.equal(r.status,200);assert.notEqual(r.body.result.isError,true);return JSON.parse(r.body.result.content[0].text);
 }
 return {env,call,tool};
}
test('D1 reads unchanged state without writing; concurrent mutations retain both updates',async()=>{
 const db=database({lastSeen:0,command:null,n:0}),tx=d1Transaction(db,{sleep:async()=>{}});
 assert.equal(await tx(s=>s.n),0);assert.equal(db.writes,0);
 await Promise.all([tx(s=>++s.n),tx(s=>++s.n)]);
 assert.equal(db.state.n,2);assert.equal(db.writes,2);
});
test('R2 conditional creation, update, read and deletion',async()=>{
 const r=r2Storage(bucket(),r2Budget(database())),first=await r.put('x','one',{allowOverwrite:false});
 await assert.rejects(r.put('x','two',{allowOverwrite:false}),/precondition/);
 const next=await r.put('x','two',{ifMatch:first.etag,allowOverwrite:true});
 assert.equal(await new Response((await r.get('x')).stream).text(),'two');
 await assert.rejects(r.put('x','three',{ifMatch:first.etag,allowOverwrite:true}),/precondition/);
 assert.equal((await r.head('x')).etag,next.etag);
 assert.equal(await new Response((await r.getRange('x',1,2,3)).stream).text(),'wo');
 assert.equal(await r.getRange('x',0,2,4),null);
 await r.del(['x']);assert.equal(await r.get('x'),null);
});
test('Worker preserves authenticated command, claim, receipt and duplicate ACK semantics',async()=>{
 const {env,call,tool}=harness();
 assert.equal((await call('/device/poll',{protocol:6},null)).status,401);
 assert.equal((await call('/mcp',{jsonrpc:'2.0',id:1,method:'tools/list'},null)).status,401);
 assert.equal((await call('/build/signing',{},'controller')).status,404);
 assert.equal((await call('/device/poll',{protocol:6})).status,200);
 const caps=await tool('tv_capabilities');assert.equal(caps.protocol,6);
 const queued=await tool('tv_action',{steps:[{action:'page.current'}]});assert.equal(queued.state,'queued');
 const claims=await Promise.all([call('/device/poll',{protocol:6}),call('/device/poll',{protocol:6})]);
 assert.equal(claims.filter(r=>r.body.command?.id===queued.id).length,1);
 const ack={id:queued.id,state:'completed',result:{results:[{action:'page.current',state:'completed'}],remaining_steps:0}};
 assert.equal((await call('/device/ack',ack)).status,200);
 assert.equal((await call('/device/ack',ack)).status,200);
 assert.equal((await tool('tv_command_status',{id:queued.id})).state,'completed');
 assert.equal((await call('/device/ack',{...ack,state:'rejected'})).status,409);
 const before=env.BRIDGE_DB.writes;await call('/device/poll',{protocol:6});assert.equal(env.BRIDGE_DB.writes,before);
});
test('Worker stores and retrieves a private staged file through the normal transfer contract',async()=>{
 const {env,call,tool}=harness();await call('/device/poll',{protocol:6});
 const bytes=Buffer.from('test file'),sha256=createHash('sha256').update(bytes).digest('hex');
 const m=await tool('tv_file',{op:'init',name:'test.txt',size:bytes.length,sha256,mime:'text/plain'});
 await tool('tv_file',{op:'chunk',file_id:m.id,index:0,data:bytes.toString('base64')});
 assert.equal((await tool('tv_file',{op:'finish',file_id:m.id})).state,'ready');
 const command=await tool('tv_file',{op:'send',file_id:m.id});
 await call('/device/poll',{protocol:6});
 const url='https://test.invalid/device/file/'+command.id+'/0';
 assert.equal((await worker.fetch(new Request(url),env)).status,401);
 const response=await worker.fetch(new Request(url,{headers:{authorization:'Bearer '+env.DEVICE_TOKEN}}),env);
 assert.equal(response.status,200);assert.deepEqual(Buffer.from(await response.arrayBuffer()),bytes);
 const ack={id:command.id,state:'completed',result:{saved:true,size:bytes.length,sha256}};
 assert.equal((await call('/device/ack',ack)).status,200);
 assert.equal((await tool('tv_command_status',{id:command.id})).state,'completed');
 assert.equal((await tool('tv_file',{op:'list'})).files.length,0);
});

test('R2 budget enforces concurrent reservations, UTC month reset and persistent byte bound',async()=>{
 const db=database();let now=Date.UTC(2026,11,16);
 const reserve=r2Budget(db,{now:()=>now,maxA:2,maxB:3,maxBytes:10});
 const results=await Promise.allSettled([reserve(1,0,6),reserve(1,0,6)]);
 assert.equal(results.filter(r=>r.status==='fulfilled').length,1);
 await reserve(1,0,4);await assert.rejects(reserve(1,0,0),/budget/);
 await reserve(0,3,0);await assert.rejects(reserve(0,1,0),/budget/);
 now=Date.UTC(2027,0,1);await reserve(1,1,0);
 await assert.rejects(reserve(1,0,1),/budget/);
 now=Date.UTC(2026,11,31);await assert.rejects(reserve(0,1,0),/budget/);
});
test('R2 budget refusal happens before invoking storage',async()=>{
 let calls=0;
 const store=r2Storage({async put(){calls++;},async get(){calls++;},async head(){calls++;},async list(){calls++;},async delete(){calls++;}},async()=>{throw Error('budget');});
 await assert.rejects(store.put('x','a'),/budget/);
 await assert.rejects(store.get('x'),/budget/);
 await assert.rejects(store.head('x'),/budget/);
 await assert.rejects(store.list({prefix:'x',limit:10}),/budget/);
 assert.equal(calls,0);
 await store.del(['x']);assert.equal(calls,1);
});

test('staging revision mismatch is rejected before command claim or state access',async()=>{
 const {env,tool}=harness();env.STAGING_RUN='a'.repeat(24);
 const poll=run=>worker.fetch(new Request('https://test.invalid/device/poll',{method:'POST',headers:{authorization:'Bearer '+env.DEVICE_TOKEN,'X-TV-Bridge-Run':run},body:JSON.stringify({protocol:6})}),env);
 assert.equal((await poll(env.STAGING_RUN)).status,200);
 const q=await tool('tv_action',{steps:[{action:'page.current'}]});
 const before=env.BRIDGE_DB.writes;
 const stale=await poll('b'.repeat(24));
 assert.equal(stale.status,409);assert.equal(stale.headers.get('X-TV-Bridge-Run'),env.STAGING_RUN);
 assert.equal(env.BRIDGE_DB.writes,before);
 const actual=await poll(env.STAGING_RUN);
 assert.equal(actual.headers.get('X-TV-Bridge-Run'),env.STAGING_RUN);
 assert.equal((await actual.json()).command.id,q.id);
});

test('hash-only migrated credentials preserve existing device and controller auth without accepting the digest',async()=>{
 const {env}=harness();
 const device=env.DEVICE_TOKEN,controller=env.CONTROLLER_TOKEN;
 env.DEVICE_TOKEN_SHA256=createHash('sha256').update(device).digest('hex');
 env.CONTROLLER_TOKEN_SHA256=createHash('sha256').update(controller).digest('hex');
 delete env.DEVICE_TOKEN;delete env.CONTROLLER_TOKEN;
 const call=(path,token,body)=>worker.fetch(new Request('https://test.invalid'+path,{method:'POST',headers:token?{authorization:'Bearer '+token}:{},body:JSON.stringify(body)}),env);
 assert.equal((await call('/device/poll',device,{diagnostic:true})).status,200);
 assert.equal((await call('/device/poll',env.DEVICE_TOKEN_SHA256,{diagnostic:true})).status,401);
 const list={jsonrpc:'2.0',id:1,method:'tools/list'};
 assert.equal((await call('/mcp',controller,list)).status,200);
 assert.equal((await call('/mcp',env.CONTROLLER_TOKEN_SHA256,list)).status,401);
 assert.equal((await call('/mcp/'+controller,null,list)).status,200);
 assert.equal((await call('/mcp/'+env.CONTROLLER_TOKEN_SHA256,null,list)).status,404);
 assert.equal((await call('/mcp',device,list)).status,401);
 env.DEVICE_TOKEN=device;
 assert.equal((await call('/device/poll',device,{diagnostic:true})).status,503);
});

test('production refuses missing shared budget and reports the stable version',async()=>{
 const {env}=harness();env.RELAY_PRODUCTION='yes';
 const req=()=>new Request('https://test.invalid/health');
 assert.equal((await worker.fetch(req(),env)).status,503);
 env.BRIDGE_BUDGET=database();
 const res=await worker.fetch(req(),env);
 assert.equal(res.status,200);assert.equal((await res.json()).version,'0.16.0');
});

test('Worker exposes and queues protocol 13 interactive HTML without breaking protocol 12',async()=>{
 const {call,tool}=harness();
 const html='<!doctype html><style>body{background:linear-gradient(red,blue)}</style><script>document.body.dataset.ok="yes"</script><p>'+('ą'.repeat(40000))+'</p>';
 const step={action:'page.open_html',args:{title:'Interactive test',html,format:'interactive'}};
 await call('/device/poll',{protocol:12});
 const old=await tool('tv_capabilities');
 assert.equal(old.protocol,12);
 const oldSchema=old.actions.find(x=>x.action==='page.open_html').args.properties;
 assert.equal(oldSchema.html.maxLength,8192);assert.equal(oldSchema.format,undefined);
 assert.equal((await tool('tv_action',{steps:[step],wait_ms:0})).state,'update_required');
 await call('/device/poll',{protocol:13});
 const current=await tool('tv_capabilities');
 assert.equal(current.protocol,13);
 const schema=current.actions.find(x=>x.action==='page.open_html').args.properties;
 assert.equal(schema.html.maxLength,262144);assert(schema.format.enum.includes('interactive'));
 const queued=await tool('tv_action',{steps:[step],wait_ms:0});
 assert.equal(queued.state,'queued');
 const poll=await call('/device/poll',{protocol:13});
 assert.equal(poll.body.command.id,queued.id);
 assert.deepEqual(poll.body.command.steps,[step]);
 const ack={id:queued.id,state:'completed',result:{results:[{action:'page.open_html',state:'completed'}],remaining_steps:0}};
 assert.equal((await call('/device/ack',ack)).status,200);
 assert.equal((await tool('tv_command_status',{id:queued.id})).state,'completed');
});

test('production build route accepts only scoped tickets and stages synthetic APK bytes privately',async()=>{
 const {env,tool}=harness();
 const {deriveBuildKey,issueBuildTicket}=await import('../lib/build-ticket.mjs');
 env.BUILD_TICKET_KEY=deriveBuildKey(env.CONTROLLER_TOKEN);
 const probe=issueBuildTicket(env.BUILD_TICKET_KEY,'probe').ticket;
 const build=issueBuildTicket(env.BUILD_TICKET_KEY,'build').ticket;
 const call=(path,token,body)=>worker.fetch(new Request('https://test.invalid'+path,{method:'POST',headers:{authorization:'Bearer '+token},body:JSON.stringify(body)}),env);
 assert.equal((await call('/build/file',env.CONTROLLER_TOKEN,{op:'probe'})).status,404);
 assert.equal((await call('/build/file',probe,{op:'init'})).status,404);
 const checked=await call('/build/file',probe,{op:'probe'});
 assert.equal(checked.status,200);assert.equal((await checked.json()).ok,true);
 const data=Buffer.from('synthetic test data'),sha256=createHash('sha256').update(data).digest('hex');
 const staged=await call('/build/file',build,{op:'init',name:'test.apk',size:data.length,sha256});
 assert.equal(staged.status,200);const m=await staged.json();
 assert.equal((await call('/build/file',build,{op:'chunk',file_id:m.id,index:0,data:data.toString('base64')})).status,200);
 const finished=await call('/build/file',build,{op:'finish',file_id:m.id});
 assert.equal(finished.status,200);assert.equal((await finished.json()).state,'ready');
 assert.equal((await call('/build/file',build,{op:'discard',file_id:m.id})).status,404);
 assert.equal((await call('/mcp',build,{jsonrpc:'2.0',id:1,method:'tools/list'})).status,401);
 await tool('tv_file',{op:'discard',file_id:m.id});
 assert.equal(env.BRIDGE_DB.state.command,null);
});

test('build resume selects most complete exact APK, never a different digest or ordinary file',async()=>{
 const {env}=harness();
 const {deriveBuildKey,issueBuildTicket}=await import('../lib/build-ticket.mjs');
 env.BUILD_TICKET_KEY=deriveBuildKey(env.CONTROLLER_TOKEN);
 const ticket=issueBuildTicket(env.BUILD_TICKET_KEY,'build').ticket;
 const call=async body=>{const r=await worker.fetch(new Request('https://test.invalid/build/file',{method:'POST',headers:{authorization:'Bearer '+ticket},body:JSON.stringify(body)}),env);assert.equal(r.status,200);return r.json();};
 const a=Buffer.alloc(262144,19),b=Buffer.alloc(3,20),sha256=createHash('sha256').update(a).update(b).digest('hex');
 const meta={op:'init',name:'resume.apk',size:a.length+b.length,chunk_size:a.length,sha256};
 const x=await call(meta),y=await call(meta);
 await call({op:'chunk',file_id:x.id,index:0,data:a.toString('base64')});
 const resumed=await call({...meta,resume:true});
 assert.equal(resumed.id,x.id);assert.deepEqual(resumed.received_indices,[0]);
 const other=await call({...meta,sha256:'a'.repeat(64),resume:true});assert.notEqual(other.id,x.id);assert.notEqual(other.id,y.id);
 await call({op:'chunk',file_id:x.id,index:1,data:b.toString('base64')});
 assert.equal((await call({op:'finish',file_id:x.id})).state,'ready');
 const ready=await call({...meta,resume:true});assert.equal(ready.id,x.id);assert.deepEqual(ready.received_indices,[0,1]);
});

test('Worker negotiates background tabs at protocol 14 without accidentally focusing older clients',async()=>{
 const {call,tool}=harness();
 const foreground={action:'tabs.open',args:{url:'https://example.org/'}};
 const background={action:'tabs.open',args:{url:'https://example.net/',background:true}};
 await call('/device/poll',{protocol:13});
 assert.equal((await tool('tv_capabilities')).actions.find(x=>x.action==='tabs.open').args.properties.background,undefined);
 assert.equal((await tool('tv_action',{steps:[background,foreground],wait_ms:0})).state,'update_required');
 await call('/device/poll',{protocol:14});
 const caps=await tool('tv_capabilities');
 assert.equal(caps.protocol,14);
 assert.equal(caps.actions.find(x=>x.action==='tabs.open').args.properties.background.type,'boolean');
 const steps=[background,foreground];
 const queued=await tool('tv_action',{steps,wait_ms:0});
 assert.equal(queued.state,'queued');
 const poll=await call('/device/poll',{protocol:14});
 assert.deepEqual(poll.body.command.steps,steps);
 const ack={id:queued.id,state:'completed',result:{results:[{action:'tabs.open',state:'completed',page:{id:'1',selected:false,lazy:true}},{action:'tabs.open',state:'navigation_requested'}],remaining_steps:0}};
 assert.equal((await call('/device/ack',ack)).status,200);
 assert.equal((await tool('tv_command_status',{id:queued.id})).state,'completed');
});

test('Worker negotiates protocol15 source read and confirmation requests without enabling old/mode-blocked clients',async()=>{
 const {call,tool}=harness();
 const revision='a'.repeat(64);
 const step={action:'generated.read',args:{target:'home',expected_revision:revision,offset:0,length:16}};
 await call('/device/poll',{protocol:14,mode:'normal'});
 assert.ok(!(await tool('tv_capabilities')).actions.some(x=>x.action===step.action));
 assert.equal((await tool('tv_action',{steps:[step],wait_ms:0})).state,'update_required');
 await call('/device/poll',{protocol:15,mode:'local_blocked'});
 const allowed=await tool('tv_capabilities');assert.equal(allowed.protocol,15);assert.ok(allowed.actions.some(x=>x.action===step.action));
 assert.equal((await tool('tv_action',{steps:[step],wait_ms:0})).state,'local_blocked');
 await call('/device/poll',{protocol:15,mode:'normal'});
 const queued=await tool('tv_action',{steps:[step],wait_ms:0});assert.equal(queued.state,'queued');
 assert.equal((await call('/device/poll',{protocol:14,mode:'normal'})).body.command,null);
 assert.equal((await call('/device/poll',{protocol:15,mode:'files_only'})).body.command,null);
 const poll=await call('/device/poll',{protocol:15,mode:'normal'});assert.equal(poll.body.command.id,queued.id);
 assert.deepEqual(poll.body.command.steps,[step]);
 const generated={target:'home',revision,source_sha256:'b'.repeat(64),size:1,title:'Home',offset:0,length:1,chunk_base64:'YQ==',next_offset:null};
 const result={results:[{action:step.action,state:'completed',generated}],remaining_steps:0};
 const ack={id:queued.id,state:'completed',result};
 assert.equal((await call('/device/ack',{...ack,result:{...result,results:[{...result.results[0],generated:{...generated,revision:'c'.repeat(64)}}]}})).status,409);
 assert.equal((await call('/device/ack',ack)).status,200);
 assert.equal((await tool('tv_command_status',{id:queued.id})).result.results[0].generated.chunk_base64,'YQ==');
 const patch={action:'appearance.patch',args:{expected_revision:revision,changes:[{role:'MENU',argb:'#FF111111'}]}};
 const change=await tool('tv_action',{steps:[patch],wait_ms:0});assert.equal(change.state,'queued');await call('/device/poll',{protocol:15});
 const receipt={id:change.id,state:'completed',result:{results:[{action:patch.action,state:'confirmation_required',appearance:{state:'confirmation_required',expected_revision:revision,change_count:1,restart_required_on_apply:true}}],remaining_steps:0}};
 assert.equal((await call('/device/ack',receipt)).status,200);
 const status=await tool('tv_command_status',{id:change.id});
 assert.equal(status.execution.outcome,'requested');assert.equal(status.execution.native_completed,false);
});

test('protocol15 native BridgeSession generated.info ACK includes timing, rejects malformed timing and preserves rejected receipts',async()=>{
 const {call,tool}=harness();await call('/device/poll',{protocol:15,mode:'normal'});
 const step={action:'generated.info',args:{target:'home'}};
 const queue=async()=>{const q=await tool('tv_action',{steps:[step],wait_ms:0});assert.equal(q.state,'queued');const poll=await call('/device/poll',{protocol:15,mode:'normal'});assert.equal(poll.body.command.id,q.id);return q.id;};
 const id=await queue();
 const generated={target:'home',revision:'a'.repeat(64),source_sha256:'b'.repeat(64),size:12,title:'Home'};
 const result={results:[{action:step.action,state:'completed',generated}],remaining_steps:0,stop_reason:'finished',timing:{native_execution_ms:5}};
 const ack={id,state:'completed',result};
 for(const timing of [{native_execution_ms:5,secret:'no'},{native_execution_ms:-1},{native_execution_ms:1.5},{native_execution_ms:'5'},{native_execution_ms:300001},{}]){
  assert.equal((await call('/device/ack',{...ack,result:{...result,timing}})).status,409);
  assert.equal((await tool('tv_command_status',{id})).state,'claimed');
 }
 assert.equal((await call('/device/ack',ack)).status,200);
 assert.equal((await call('/device/ack',ack)).status,200);
 const confirmed=await tool('tv_command_status',{id});
 assert.equal(confirmed.state,'completed');assert.deepEqual(confirmed.result.timing,{native_execution_ms:5});assert.deepEqual(confirmed.result.results[0].generated,generated);
 const rejectedId=await queue(),rejected={id:rejectedId,state:'rejected',result:{error:'browser_unavailable',timing:{native_execution_ms:0}}};
 assert.equal((await call('/device/ack',rejected)).status,200);
 assert.equal((await tool('tv_command_status',{id:rejectedId})).state,'rejected');
 const rowRejectedId=await queue(),rowRejected={id:rowRejectedId,state:'completed',result:{results:[{action:step.action,state:'rejected',error:'action_failed_or_unavailable'}],remaining_steps:0,stop_reason:'rejected',timing:{native_execution_ms:4}}};
 assert.equal((await call('/device/ack',rowRejected)).status,200);
 assert.equal((await tool('tv_command_status',{id:rowRejectedId})).execution.outcome,'rejected');
});

test('controller cancels exact partial legacy transfer; late chunk and ACK denied; explicit restart new identity',async()=>{
 const {env,call,tool}=harness();await call('/device/poll',{protocol:15});
 const bytes=Buffer.alloc(300000,7),sha256=createHash('sha256').update(bytes).digest('hex');
 const m=await tool('tv_file',{op:'init',name:'test.bin',size:bytes.length,sha256});
 for(let i=0;i<m.chunks;i++)await tool('tv_file',{op:'chunk',file_id:m.id,index:i,data:bytes.subarray(i*m.chunk_size,(i+1)*m.chunk_size).toString('base64')});
 await tool('tv_file',{op:'finish',file_id:m.id});
 const q=await tool('tv_file',{op:'send',file_id:m.id});await call('/device/poll',{protocol:15});
 const fetchChunk=i=>worker.fetch(new Request('https://test.invalid/device/file/'+q.id+'/'+i,{headers:{authorization:'Bearer '+env.DEVICE_TOKEN}}),env);
 assert.equal((await fetchChunk(0)).status,200);
 assert.equal((await tool('tv_command_status',{id:q.id})).progress.chunks_saved,null);
 assert.equal((await tool('tv_file',{op:'cancel',command_id:q.id})).state,'cancelled');
 assert.equal((await tool('tv_file',{op:'cancel',command_id:q.id})).state,'cancelled');
 assert.equal((await fetchChunk(1)).status,404);
 assert.equal((await call('/device/ack',{id:q.id,state:'completed',result:{saved:true,size:bytes.length,sha256}})).status,409);
 const again=await tool('tv_file',{op:'retry',command_id:q.id});
 assert.equal(again.restart,'from_zero');assert.notEqual(again.id,q.id);
 assert.equal((await tool('tv_command_status',{id:q.id})).state,'cancelled');
 assert.equal((await tool('tv_file',{op:'cancel',command_id:again.id})).state,'cancelled');
 assert.equal((await tool('tv_file',{op:'list'})).files.length,1);
});
test('progress opt-in authenticates and fences publication before cancel',async()=>{
 const {env,call,tool}=harness();await call('/device/poll',{protocol:15});
 const bytes=Buffer.from('test'),sha256=createHash('sha256').update(bytes).digest('hex');
 const m=await tool('tv_file',{op:'init',name:'x.bin',size:bytes.length,sha256});
 await tool('tv_file',{op:'chunk',file_id:m.id,index:0,data:bytes.toString('base64')});
 await tool('tv_file',{op:'finish',file_id:m.id});
 const q=await tool('tv_file',{op:'send',file_id:m.id});
 const poll=await call('/device/poll',{protocol:15,file_progress:true});
 assert.equal(poll.body.command.file.progress_reporting,true);
 assert.equal((await call('/device/file-progress',{id:q.id,saved_chunks:1},'controller')).status,401);
 assert.equal((await call('/device/file-progress',{id:q.id,saved_chunks:1})).status,409);
 const resp=await worker.fetch(new Request('https://test.invalid/device/file/'+q.id+'/0',{headers:{authorization:'Bearer '+env.DEVICE_TOKEN}}),env);
 assert.equal(resp.status,200);
 assert.equal((await call('/device/file-progress',{id:q.id,saved_chunks:1,retries:2})).status,200);
 const receipt=await tool('tv_command_status',{id:q.id});
 assert.equal(receipt.progress.chunks_saved,1);assert.equal(receipt.progress.chunks_served,1);
 assert.equal(receipt.can_cancel,true);
 assert.equal((await call('/device/file-progress',{id:q.id,saved_chunks:1,commit:true})).status,200);
 assert.equal((await tool('tv_file',{op:'cancel',command_id:q.id})).can_cancel,false);
 assert.equal((await call('/device/ack',{id:q.id,state:'completed',result:{saved:true,size:bytes.length,sha256}})).status,200);
 assert.equal((await tool('tv_command_status',{id:q.id})).state,'completed');
});

test('redacted status exposes control claim; expiry is uncertain and late exact ACK survives subsequent enqueue',async t=>{
 let now=Date.now();t.mock.method(Date,'now',()=>now);
 const {call,tool}=harness();await call('/device/poll',{protocol:15});
 const q=await tool('tv_open_url',{url:'https://example.invalid/private-path'});
 const status=await tool('tv_status');assert.equal(status.active_command.id,q.id);assert.ok(!JSON.stringify(status).includes('private-path'));
 await call('/device/poll',{protocol:15});now+=31000;await call('/device/poll',{protocol:15});
 assert.equal((await tool('tv_command_status',{id:q.id})).state,'uncertain');
 const next=await tool('tv_action',{steps:[{action:'page.current'}]});assert.equal(next.state,'queued');
 const ack={id:q.id,state:'navigation_requested'};assert.equal((await call('/device/ack',ack)).status,200);
 assert.equal((await call('/device/ack',ack)).status,200);
 assert.equal((await call('/device/ack',{...ack,state:'rejected'})).status,409);
 assert.equal((await tool('tv_command_status',{id:q.id})).state,'navigation_requested');
 assert.equal((await tool('tv_status')).active_command.id,next.id);
});
test('exact recovery cancellation, uncertainty resolution and idempotency key never replay',async t=>{
 let now=Date.now();t.mock.method(Date,'now',()=>now);const {call,tool}=harness();await call('/device/poll',{protocol:15});
 const args={steps:[{action:'page.current'}],request_id:'00000000-0000-0000-0000-000000000001',request_time_ms:now};
 const q=await tool('tv_action',args);assert.equal((await tool('tv_action',args)).id,q.id);
 assert.equal((await tool('tv_action',{...args,steps:[{action:'tabs.list'}]})).state,'request_conflict');
 assert.equal((await tool('tv_queue_control',{op:'cancel_queued',id:q.id,expected_state:'queued',confirmed:true})).state,'cancelled');
 assert.equal((await tool('tv_action',args)).state,'cancelled');
 const claimed=await tool('tv_action',{steps:[{action:'page.current'}]});await call('/device/poll',{protocol:15});
 assert.equal((await tool('tv_queue_control',{op:'cancel_queued',id:claimed.id,expected_state:'queued',confirmed:true})).reason,'not_queued');
 now+=31000;await call('/device/poll',{protocol:15});
 const resolved=await tool('tv_queue_control',{op:'resolve_uncertain',id:claimed.id,expected_state:'uncertain',resolution:'abandoned_unknown',confirmed:true});
 assert.equal(resolved.state,'uncertain');assert.equal(resolved.resolution,'abandoned_unknown');assert.equal((await tool('tv_queue_status')).active,null);
});
test('post-fence rejected receipt is publication uncertain and same immutable staging ID cannot resend',async()=>{
 const {env,call,tool}=harness();await call('/device/poll',{protocol:15});
 const bytes=Buffer.from('publication fence'),sha256=createHash('sha256').update(bytes).digest('hex');
 const m=await tool('tv_file',{op:'init',name:'fence.bin',size:bytes.length,sha256});await tool('tv_file',{op:'chunk',file_id:m.id,index:0,data:bytes.toString('base64')});await tool('tv_file',{op:'finish',file_id:m.id});
 const q=await tool('tv_file',{op:'send',file_id:m.id});await call('/device/poll',{protocol:15,file_progress:true});
 assert.equal((await worker.fetch(new Request('https://test.invalid/device/file/'+q.id+'/0',{headers:{authorization:'Bearer '+env.DEVICE_TOKEN}}),env)).status,200);
 await call('/device/file-progress',{id:q.id,saved_chunks:1,commit:true});
 assert.equal((await call('/device/ack',{id:q.id,state:'rejected',result:{error:'download_failed'}})).status,200);
 assert.equal((await tool('tv_command_status',{id:q.id})).state,'uncertain');
 assert.equal((await tool('tv_file',{op:'send',file_id:m.id})).state,'publication_uncertain_or_already_published');
 assert.equal((await tool('tv_file',{op:'retry',command_id:q.id})).state,'restart_not_safe');
});
test('discard wins before R2 deletion without allowing concurrent send of same immutable ID',async()=>{
 const {env,call,tool}=harness();await call('/device/poll',{protocol:15});const bytes=Buffer.from('race'),sha256=createHash('sha256').update(bytes).digest('hex');
 const m=await tool('tv_file',{op:'init',name:'race.bin',size:bytes.length,sha256});await tool('tv_file',{op:'chunk',file_id:m.id,index:0,data:bytes.toString('base64')});await tool('tv_file',{op:'finish',file_id:m.id});
 const original=env.BRIDGE_FILES.list.bind(env.BRIDGE_FILES);let unblock,entered;const hold=new Promise(r=>unblock=r),started=new Promise(r=>entered=r);
 env.BRIDGE_FILES.list=async options=>{if(options.prefix==='transfer-data/'+m.id+'/'){entered();await hold;}return original(options);};
 const discard=tool('tv_file',{op:'discard',file_id:m.id});await started;
 assert.equal((await tool('tv_file',{op:'send',file_id:m.id})).state,'file_discarded');unblock();assert.equal((await discard).discarded,true);
});
test('ordinary resumable staging status identifies exact missing chunks, repeat init and finish idempotent',async()=>{
 const {tool}=harness();const content=Buffer.alloc(300000,2),sha256=createHash('sha256').update(content).digest('hex');
 const args={op:'init',name:'resume.bin',size:content.length,sha256,request_id:'00000000-0000-0000-0000-000000000002',request_time_ms:Date.now()};
 const m=await tool('tv_file',args);assert.equal((await tool('tv_file',args)).id,m.id);
 await tool('tv_file',{op:'chunk',file_id:m.id,index:0,data:content.subarray(0,m.chunk_size).toString('base64')});
 assert.deepEqual((await tool('tv_file',{op:'status',file_id:m.id})).missing_indices,[1]);
 await tool('tv_file',{op:'chunk',file_id:m.id,index:1,data:content.subarray(m.chunk_size).toString('base64')});
 assert.equal((await tool('tv_file',{op:'finish',file_id:m.id})).state,'ready');assert.equal((await tool('tv_file',{op:'finish',file_id:m.id})).state,'ready');
 assert.deepEqual((await tool('tv_file',{op:'status',file_id:m.id})).missing_indices,[]);
});

test('completed file remains deduplicated and verifiable after staging deletion and newer command',async()=>{
 const {env,call,tool}=harness();await call('/device/poll',{protocol:15});const bytes=Buffer.from('dedupe file'),sha256=createHash('sha256').update(bytes).digest('hex');
 const m=await tool('tv_file',{op:'init',name:'dedup.bin',size:bytes.length,sha256});await tool('tv_file',{op:'chunk',file_id:m.id,index:0,data:bytes.toString('base64')});await tool('tv_file',{op:'finish',file_id:m.id});
 const args={op:'send',file_id:m.id,request_id:'00000000-0000-0000-0000-000000000003',request_time_ms:Date.now()};
 const q=await tool('tv_file',args);await call('/device/poll',{protocol:15});await worker.fetch(new Request('https://test.invalid/device/file/'+q.id+'/0',{headers:{authorization:'Bearer '+env.DEVICE_TOKEN}}),env);
 const ack={id:q.id,state:'completed',result:{saved:true,size:bytes.length,sha256,download_id:'10'}};assert.equal((await call('/device/ack',ack)).status,200);
 await tool('tv_action',{steps:[{action:'page.current'}]});assert.equal((await tool('tv_file',args)).id,q.id);assert.equal((await call('/device/ack',ack)).status,200);
 const r=await tool('tv_command_status',{id:q.id});assert.equal(r.state,'completed');assert.equal(r.result.sha256,sha256);assert.equal(r.result.download_id,'10');
});
test('sealed stage lock refuses further transfer or publication under the same identity',async()=>{
 const {env,tool}=harness();const data=Buffer.from('seal'),sha256=createHash('sha256').update(data).digest('hex');
 const m=await tool('tv_file',{op:'init',name:'seal.bin',size:data.length,sha256});
 const original=env.BRIDGE_FILES.put.bind(env.BRIDGE_FILES);let unblock,entered;const hold=new Promise(r=>unblock=r),started=new Promise(r=>entered=r);
 env.BRIDGE_FILES.put=async(key,...args)=>{if(key==='transfer-data/'+m.id+'/0'){entered();await hold;}return original(key,...args);};
 const write=tool('tv_file',{op:'chunk',file_id:m.id,index:0,data:data.toString('base64')}).catch(e=>e);await started;
 const lock=(await tool('tv_queue_status')).staging_locks[0];assert.equal(lock.id,m.id);
 assert.equal((await tool('tv_queue_control',{op:'seal_staging',id:m.id,stage_kind:'file',expected_started_at:lock.started_at,expected_state:'stage_locked',confirmed:true})).state,'sealed');
 assert.equal((await tool('tv_file',{op:'discard',file_id:m.id})).discarded,false);
 assert.equal((await tool('tv_queue_status')).staging_cleanup[0].state,'awaiting_old_write');
 unblock();assert.ok(await write instanceof Error);assert.equal((await tool('tv_file',{op:'status',file_id:m.id})).state,'sealed');
 assert.equal((await env.BRIDGE_FILES.list({prefix:'transfer-data/'+m.id+'/'})).objects.length,0);
 assert.equal(await env.BRIDGE_FILES.head('transfer-manifests/'+m.id+'.json'),null);
 assert.deepEqual((await tool('tv_queue_status')).staging_cleanup,[]);
 assert.equal((await tool('tv_file',{op:'discard',file_id:m.id})).discarded,true);
});

test('publication journal capability is opt-in and old protocol 15 refuses it; exact proof receipt checked',async()=>{
 const {tool,call}=harness();await call('/device/poll',{protocol:15});const a={action:'downloads.recovery',args:{command_id:'00000000-0000-0000-0000-000000000004',mode:'inspect'}};
 assert.equal((await tool('tv_action',{steps:[a]})).state,'update_required');assert.ok(!(await tool('tv_capabilities')).actions.some(x=>x.action===a.action));
 await call('/device/poll',{protocol:15,publication_recovery:true});assert.equal((await tool('tv_capabilities')).protocol,16);
 const q=await tool('tv_action',{steps:[a]});assert.equal(q.state,'queued');await call('/device/poll',{protocol:15,publication_recovery:true});
 const recovery={command_id:a.args.command_id,status:'verified_registered',journal_stage:'prepared',size:1,sha256:'a'.repeat(64),file_verified:true,download_id:'42'};
 const ack={id:q.id,state:'completed',result:{results:[{action:a.action,state:'completed',recovery}],remaining_steps:0,stop_reason:'finished'}};
 assert.equal((await call('/device/ack',{...ack,result:{...ack.result,results:[{action:a.action,state:'completed',recovery:{...recovery,command_id:'wrong'}}]}})).status,409);
 assert.equal((await call('/device/ack',ack)).status,200);
});

test('sealed late storage success with lost acknowledgement and cleanup failure is retained for exact retry',async()=>{
 const {env,tool}=harness(),data=Buffer.from('late write and lost ack'),sha256=createHash('sha256').update(data).digest('hex');
 const m=await tool('tv_file',{op:'init',name:'seal.bin',size:data.length,sha256});
 const original=env.BRIDGE_FILES.put.bind(env.BRIDGE_FILES),remove=env.BRIDGE_FILES.delete.bind(env.BRIDGE_FILES);
 let unblock,entered;const hold=new Promise(r=>unblock=r),started=new Promise(r=>entered=r);
 env.BRIDGE_FILES.put=async(key,...args)=>{if(key==='transfer-data/'+m.id+'/0'){entered();await hold;await original(key,...args);throw Error('simulated lost R2 response');}return original(key,...args);};
 const write=tool('tv_file',{op:'chunk',file_id:m.id,index:0,data:data.toString('base64')}).catch(e=>e);await started;
 const lock=(await tool('tv_queue_status')).staging_locks[0];await tool('tv_queue_control',{op:'seal_staging',id:m.id,stage_kind:'file',expected_started_at:lock.started_at,expected_state:'stage_locked',confirmed:true});
 env.BRIDGE_FILES.delete=async()=>{throw Error('simulated delete failure');};
 unblock();assert.ok(await write instanceof Error);
 assert.equal((await tool('tv_queue_status')).staging_cleanup[0].state,'cleanup_pending');
 assert.equal((await tool('tv_file',{op:'status',file_id:m.id})).state,'sealed');
 env.BRIDGE_FILES.delete=remove;
 assert.equal((await tool('tv_file',{op:'discard',file_id:m.id})).discarded,true);
 assert.equal((await env.BRIDGE_FILES.list({prefix:'transfer-data/'+m.id+'/'})).objects.length,0);
 assert.deepEqual((await tool('tv_queue_status')).staging_cleanup,[]);
});

test('protocol 16 typed recovery rejects contradictory proof, invalid timings and outer state before accepting native outcomes',async()=>{
 const {tool,call}=harness();await call('/device/poll',{protocol:15,publication_recovery:true});
 const command_id='00000000-0000-0000-0000-000000000005';
 const action='downloads.recovery',args={command_id,mode:'inspect'};
 const q=await tool('tv_action',{steps:[{action,args}]});await call('/device/poll',{protocol:15,publication_recovery:true});
 const good={command_id,status:'journal_missing'},proof={journal_stage:'prepared',file_verified:true,size:1,sha256:'a'.repeat(64)};
 const ack=(r,extra={},state='completed')=>({id:q.id,state,result:{results:[{action,state:'completed',recovery:r}],remaining_steps:0,stop_reason:'finished',...extra}});
 for(const r of [
  {...good,file_verified:true,size:'bad',sha256:'not-a-hash',download_id:'secret-placeholder'},
  {...good,journal_stage:'prepared'},
  {...good,status:'still_pending'},
  {...good,status:'still_pending',...proof},
  {...good,status:'verified_missing_record',...proof,download_id:'2'},
  {...good,status:'record_conflict',...proof,journal_forgotten:true},
  {...good,status:'verified_registered',...proof,download_id:'2',journal_forgotten:true},
  {...good,status:'verified_registered',...proof,download_id:'wrong'},
 ])assert.equal((await call('/device/ack',ack(r))).status,409);
 for(const extra of [{timing:{native_execution_ms:-1}},{timing:{native_execution_ms:1,secret:'x'}},{stop_reason:'other'},{error:'execution_failed'}])
  assert.equal((await call('/device/ack',ack(good,extra))).status,409);
 assert.equal((await call('/device/ack',ack(good,{},'rejected'))).status,409);
 assert.equal((await call('/device/ack',ack(good,{timing:{native_execution_ms:42}}))).status,200);
});

test('protocol 16 native recovery failure and every typed proof stage are compatible',async()=>{
 const {tool,call}=harness();await call('/device/poll',{protocol:16});
 const command_id='00000000-0000-0000-0000-000000000006',action='downloads.recovery';
 const proof={command_id,journal_stage:'prepared',file_verified:true,size:1,sha256:'a'.repeat(64)};
 for(const r of [
  ...['ownership_unverified','still_pending','size_mismatch','file_unavailable','digest_mismatch'].map(status=>({command_id,journal_stage:'prepared',status})),
  {...proof,status:'verified_missing_record'},{...proof,status:'record_conflict'},{...proof,status:'verified_registered',download_id:'2',journal_forgotten:true}
 ]){
  const q=await tool('tv_action',{steps:[{action,args:{command_id,mode:r.journal_forgotten?'forget_verified':'inspect'}}]});
  await call('/device/poll',{protocol:16});
  assert.equal((await call('/device/ack',{id:q.id,state:'completed',result:{results:[{action,state:'completed',recovery:r}],remaining_steps:0,stop_reason:'finished',timing:{native_execution_ms:1}}})).status,200);
 }
 const q=await tool('tv_action',{steps:[{action,args:{command_id,mode:'inspect'}}]});await call('/device/poll',{protocol:16});
 assert.equal((await call('/device/ack',{id:q.id,state:'rejected',result:{error:'profile_unavailable',timing:{native_execution_ms:1}}})).status,200);
});

test('expired abandoned seal cleanup discovers orphan bytes without any manifest',async()=>{
 const id='00000000-0000-0000-0000-000000000007',key='file:'+id,now=Date.now();
 const {env,tool,call}=harness({lastSeen:0,command:null,discarded:{[key]:now-1000},sealedStages:{[key]:{token:'old-owner',cleanupAfter:now-1000}}});
 await env.BRIDGE_FILES.put('transfer-data/'+id+'/0',Buffer.from('orphan'),{onlyIf:new Headers()});
 assert.equal((await tool('tv_file',{op:'status',file_id:id})).state,'sealed');
 assert.equal((await call('/device/poll',{protocol:16})).status,200);
 assert.equal((await env.BRIDGE_FILES.list({prefix:'transfer-data/'+id+'/'})).objects.length,0);
 assert.deepEqual((await tool('tv_queue_status')).staging_cleanup,[]);
 assert.equal((await tool('tv_file',{op:'status',file_id:id})).state,'sealed');
});

test('native filters is negotiated only by new Android, guarded, claimed once and ACK is truthful',async()=>{
 const {call,tool}=harness();
 const action='native.filters', list_id='custom-'+'b'.repeat(32);
 const step={action,args:{mode:'upsert',expected_generation:5,list_id,url:'https://example.org/list.txt',enabled:false}};
 await call('/device/poll',{protocol:15,publication_recovery:true});
 assert.equal((await tool('tv_capabilities')).protocol,16);
 assert.equal((await tool('tv_action',{steps:[step],wait_ms:0})).state,'update_required');
 await call('/device/poll',{protocol:15,publication_recovery:true,native_filters:true,mode:'local_blocked'});
 assert.equal((await tool('tv_capabilities')).protocol,17);
 assert.equal((await tool('tv_action',{steps:[step],wait_ms:0})).state,'local_blocked');
 await call('/device/poll',{protocol:15,publication_recovery:true,native_filters:true,mode:'normal'});
 const q=await tool('tv_action',{steps:[step],wait_ms:0});
 assert.equal(q.state,'queued');
 const old=await call('/device/poll',{protocol:15,publication_recovery:true});
 assert.equal(old.body.command,null);
 const claims=await Promise.all([1,2].map(()=>call('/device/poll',{protocol:15,publication_recovery:true,native_filters:true})));
 assert.equal(claims.filter(x=>x.body.command?.id===q.id).length,1);
 const result={results:[{action,state:'list_update_requested',operation_id:'12345678-1234-1234-1234-123456789abc',list_id,readback:action}],remaining_steps:0,stop_reason:'finished',timing:{native_execution_ms:6}};
 const ack={id:q.id,state:'completed',result};
 const bad=structuredClone(ack);bad.result.results[0].state='completed';
 assert.equal((await call('/device/ack',bad)).status,409);
 assert.equal((await call('/device/ack',ack)).status,200);
 assert.equal((await call('/device/ack',ack)).status,200);
 const receipt=await tool('tv_command_status',{id:q.id});
 assert.equal(receipt.execution.outcome,'requested');
 assert.equal(receipt.execution.effect_verified,false);
});

test('protocol 20 smart fit capability requires the new device flag, old 19 cannot claim it',async()=>{
 const {tool,call}=harness();
 const old={protocol:15,publication_recovery:true,native_filters:true,native_ui:true,native_ui_state:true};
 const step={action:'page.zoom_fit',args:{expected_url:'https://example.test/form',target:'form'}};
 await call('/device/poll',old);
 const caps19=await tool('tv_capabilities');
 assert.equal(caps19.protocol,19);assert.ok(!caps19.actions.some(x=>x.action===step.action));
 assert.equal((await tool('tv_action',{steps:[step],wait_ms:0})).state,'update_required');
 const modern={...old,smart_zoom:true};
 await call('/device/poll',modern);
 const caps20=await tool('tv_capabilities');
 assert.equal(caps20.protocol,20);assert.ok(caps20.actions.some(x=>x.action===step.action));
 const q=await tool('tv_action',{steps:[step],wait_ms:0});assert.equal(q.state,'queued');
 assert.equal((await call('/device/poll',old)).body.command,null);
 const claimed=(await call('/device/poll',modern)).body.command;
 assert.equal(claimed.id,q.id);assert.deepEqual(claimed.steps,[step]);
});

test('protocol 21 semantic zoom is separately negotiated and V70 cannot claim an exact target',async()=>{
 const {tool,call}=harness();
 const old={protocol:15,publication_recovery:true,native_filters:true,native_ui:true,native_ui_state:true,smart_zoom:true};
 const modern={...old,semantic_zoom:true,native_ui_workflow:true};
 for(const flag of ['semantic_zoom','native_ui_workflow']){await call('/device/poll',{...modern,[flag]:false});assert.equal((await tool('tv_capabilities')).protocol,20);}
 const step={action:'page.zoom_fit',args:{target:'region',document_handle:'a'.repeat(32),snapshot_id:'b'.repeat(32),region_id:2}};
 await call('/device/poll',old);
 const cap20=await tool('tv_capabilities');
 assert.equal(cap20.protocol,20);
 assert.deepEqual(cap20.actions.find(x=>x.action===step.action).args.properties.target.enum,['auto','form','main']);
 assert.equal((await tool('tv_action',{steps:[step],wait_ms:0})).state,'update_required');
 await call('/device/poll',modern);
 const cap21=await tool('tv_capabilities');
 assert.equal(cap21.protocol,21);
 assert.ok(cap21.actions.find(x=>x.action===step.action).args.properties.target.enum.includes('region'));
 const q=await tool('tv_action',{steps:[step],wait_ms:0});
 assert.equal(q.state,'queued');
 assert.equal((await call('/device/poll',old)).body.command,null);
 const claimed=(await call('/device/poll',modern)).body.command;
 assert.equal(claimed.id,q.id);assert.deepEqual(claimed.steps,[step]);
});

test('protocol 22 image zoom negotiates separately and earlier client cannot claim it',async()=>{
 const {tool,call}=harness();
 const old={protocol:15,publication_recovery:true,native_filters:true,native_ui:true,native_ui_state:true,smart_zoom:true,semantic_zoom:true,native_ui_workflow:true};
 const modern={...old,described_zoom:true};
 const step={action:'page.zoom_fit',args:{target:'described',role:'image',document_handle:'a'.repeat(32),query:'Callanish Stones, erected in the late Neolithic'}};
 await call('/device/poll',old);
 assert.equal((await tool('tv_capabilities')).protocol,21);
 assert.equal((await tool('tv_action',{steps:[step],wait_ms:0})).state,'update_required');
 await call('/device/poll',modern);
 const caps=await tool('tv_capabilities');assert.equal(caps.protocol,22);
 assert.ok(caps.actions.find(x=>x.action===step.action).args.properties.target.enum.includes('described'));
 const q=await tool('tv_action',{steps:[step],wait_ms:0});
 assert.equal(q.state,'queued');
 assert.equal((await call('/device/poll',old)).body.command,null);
 const claimed=(await call('/device/poll',modern)).body.command;
 assert.equal(claimed.id,q.id);assert.deepEqual(claimed.steps,[step]);
});
