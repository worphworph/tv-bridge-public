import {describeExecution} from './actions.mjs';
// Privacy-preserving relay ledger. Physical dispatch remains single-slot.
export const active=c=>!!c&&['queued','claimed'].includes(c.state);
export const publicationPossible=c=>!!c?.file&&!!c.claimedAt&&(c.commitStarted===true||(!c.progressReporting&&(c.progress??-1)>=c.file.chunks-1));
export const commandOf=(s,id)=>s.command?.id===id?s.command:(s.commandHistory??[]).find(c=>c.id===id)??(s.fileReceipts??[]).find(c=>c.id===id);
const kind=c=>c.kind??(c.file?'file':c.export?'export':c.steps?'control':'navigation');
export const summary=(c,n)=>({id:c.id,kind:kind(c),state:c.state,created_at:c.created??null,claimed_at:c.claimedAt??null,finished_at:c.finished??null,lease_remaining_ms:active(c)?Math.max(0,c.expires-n):null,publication_possible:publicationPossible(c),...(c.lateReceiptUnverified?{late_receipt_unverified:true}:{}),...(c.resolution?{resolution:c.resolution}:{}),...(c.file?{file_id:c.file.id}:{}),...(c.restartedAs?{restarted_as:c.restartedAs}:{})});
export function remember(s,c,n){
 if(!c)return;
 // Retain only action names needed for validating late ACKs; no commands, URLs or response bodies.
 const safeResult=c.state==='completed'&&c.file&&c.result?.saved===true?Object.fromEntries(['saved','size','sha256','download_id','installer_ready'].filter(k=>Object.hasOwn(c.result,k)).map(k=>[k,c.result[k]])):c.state==='completed'&&c.export&&c.result?.exported===true?{exported:true,file:c.result.file}:undefined;
 const row={id:c.id,kind:kind(c),state:c.state,created:c.created,finished:c.finished??n,claimedAt:c.claimedAt,expires:c.expires,
  ackHash:c.ackHash,requestId:c.requestId,requestHash:c.requestHash,requestExpires:c.requestExpires,resolution:c.resolution,lateReceiptUnverified:c.lateReceiptUnverified,file:c.file?{id:c.file.id,size:c.file.size,sha256:c.file.sha256,chunks:c.file.chunks,expires:c.file.expires,kind:c.file.kind}:undefined,export:c.export?{expected_name:c.export.expected_name}:undefined,
  steps:c.steps?.map(x=>({action:x.action})),progress:c.progress,requestedCount:c.requested?.length??c.requestedCount,servedCount:c.served?.length??c.servedCount,savedChunks:c.savedChunks,requestAttempts:c.requestAttempts,deviceRetries:c.deviceRetries,
  result:safeResult,execution:describeExecution(c.result)??c.execution,lastProgressAt:c.lastProgressAt,lastFailure:c.lastFailure,commitStarted:c.commitStarted,progressReporting:c.progressReporting,restartedAs:c.restartedAs};
 const all=[row,...(s.commandHistory??[]).filter(x=>x.id!==c.id)];
 // Uncertain entries and file publication proofs cannot be silently evicted while staging is live.
 const keep=x=>x.state==='uncertain'&&!x.resolution||x.file&&(publicationPossible(x)||x.state==='completed')&&x.file.expires>n||x.requestId&&x.requestExpires>n;
 const critical=all.filter(keep),rest=all.filter(x=>!keep(x));
 s.commandHistory=[...critical,...rest.slice(0,Math.max(0,128-critical.length))];
}
export function advance(s,n){
 const c=s.command;
 if(active(c)&&n>=c.expires){
  c.state=c.state==='claimed'&&(!c.file||publicationPossible(c))?'uncertain':'expired';c.finished=n;
  remember(s,c,n);delete c.url;
  if(c.steps)c.steps=c.steps.map(x=>({action:x.action}));
 }
 if(s.discarded)for(const key of Object.keys(s.discarded))if(s.discarded[key]<=n&&!s.sealedStages?.[key])delete s.discarded[key];
 if(s.command&&!active(s.command)&&n-(s.command.finished??s.command.created)>120000){remember(s,s.command,n);s.command=null;}
}
export function setCommand(s,c,n){if(s.command)remember(s,s.command,n);s.command=c;}
export function ledgerFull(s,n){return (s.commandHistory??[]).filter(c=>c.state==='uncertain'&&!c.resolution||c.file&&(publicationPossible(c)||c.state==='completed')&&c.file.expires>n||c.requestId&&c.requestExpires>n).length>=128;}
export function publicationBlocked(s,id){return [s.command,...s.commandHistory??[],...s.fileReceipts??[]].some(c=>c?.file?.id===id&&(c.state==='uncertain'||c.state==='completed'||publicationPossible(c)));}
