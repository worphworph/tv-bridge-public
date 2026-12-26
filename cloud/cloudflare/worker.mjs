import {vaultImportPage} from '../lib/vault-import-page.mjs';
import {verifyBuildTicket} from '../lib/build-ticket.mjs';
import {validId,MAX_CHUNK} from '../lib/transfers.mjs';
import {validCredential,matchCredential} from '../lib/auth.mjs';
export {WakeHub} from './wake-hub.mjs';
import {createBridgeHandler} from '../lib/bridge-handler.mjs';
import {d1Transaction,r2Storage,r2Budget,r2LiveAccounting,R2PreconditionFailedError} from './storage.mjs';

const routes=new Map([
 ['/health','health'],['/mcp','mcp'],['/device/poll','poll'],['/device/ack','ack'],
 ['/device/file-progress','file-progress'],['/device/export','export-upload'],['/build/file','build-file']
]);
const MAX_BODY=3200000;
function resolve(path){
 if(routes.has(path))return {route:routes.get(path)};
 let m=path.match(/^\/mcp\/([A-Za-z0-9_-]{32,128})$/);
 if(m)return {route:'mcp-key',key:m[1]};
 m=path.match(/^\/device\/file\/([a-f0-9-]{36})\/([0-9]{1,4})$/);
 if(m)return {route:'file-chunk',id:m[1],index:m[2]};
 return null;
}
const headers=run=>new Headers({'Cache-Control':'no-store','X-Content-Type-Options':'nosniff','X-TV-Bridge':'cloudflare-candidate',...(run?{'X-TV-Bridge-Run':run}:{})});
function reply(code,data,run){const h=headers(run);h.set('Content-Type','application/json');return new Response(JSON.stringify(data),{status:code,headers:h});}
async function requestBody(req){
 const length=req.headers.get('content-length');
 if(length!==null&&(!/^\d+$/.test(length)||Number(length)>MAX_BODY))throw Error('body too large');
 if(!req.body)return {};
 const reader=req.body.getReader(),parts=[];let size=0;
 try{
  while(true){
   const {done,value}=await reader.read();if(done)break;
   size+=value.byteLength;if(size>MAX_BODY){await reader.cancel();throw Error('body too large');}
   parts.push(value);
  }
 }finally{reader.releaseLock();}
 if(!size)return {};
 const bytes=new Uint8Array(size);let offset=0;
 for(const part of parts){bytes.set(part,offset);offset+=part.byteLength;}
 return JSON.parse(new TextDecoder('utf-8',{fatal:true}).decode(bytes));
}
export default {
 async fetch(req,env){
  const run=typeof env.STAGING_RUN==='string'&&/^[a-f0-9]{24}$/.test(env.STAGING_RUN)?env.STAGING_RUN:undefined;
  const expectedRun=req.headers.get('X-TV-Bridge-Run');
  if(expectedRun!==null&&expectedRun!==run)return reply(409,{error:'staging version mismatch'},run);
  const production=env.RELAY_PRODUCTION==='yes';
  const pathname=new URL(req.url).pathname;
  if(pathname==='/vault-import'&&req.method==='GET')return vaultImportPage();
  const hub=env.BRIDGE_WAKE?env.BRIDGE_WAKE.get(env.BRIDGE_WAKE.idFromName('paired-device')):null;
  if(pathname==='/device/wake'){
   const auth=req.headers.get('authorization')??'';
   if(!auth.startsWith('Bearer ')||!matchCredential(env,'DEVICE_TOKEN',auth.slice(7)))return reply(401,{error:'unauthorized'},run);
   if(!hub)return reply(404,{error:'not found'},run);
   if(req.method!=='GET'||req.headers.get('Upgrade')?.toLowerCase()!=='websocket')return reply(400,{error:'websocket required'},run);
   // Do not forward credentials or public URLs into the Durable Object.
   return hub.fetch('https://internal/connect',{headers:{Upgrade:'websocket'}});
  }
  const signals=hub?{
   async notify(kind,id){
    const response=await hub.fetch('https://internal/'+(kind==='queued'?'queued':'receipt'),{method:'POST',body:JSON.stringify({id}),signal:AbortSignal.timeout(1000)});
    if(!response.ok)throw Error('wake unavailable');
   },
   async wait(id,ms){
    const response=await hub.fetch('https://internal/wait',{method:'POST',body:JSON.stringify({id,ms}),signal:AbortSignal.timeout(ms+500)});
    if(!response.ok)throw Error('wake unavailable');
    return (await response.json()).signaled===true;
   }
  }:null;
  const query=resolve(pathname);
  if(!query)return reply(404,{error:'not found'},run);
  if(!env.BRIDGE_DB||!env.BRIDGE_FILES||(production&&!env.BRIDGE_BUDGET)||!validCredential(env,'DEVICE_TOKEN')||!validCredential(env,'CONTROLLER_TOKEN'))return reply(503,{error:'bridge not configured'},run);
  let body,binaryChunk;
  if(query.route==='build-file'&&req.method==='POST'&&req.headers.get('content-type')==='application/octet-stream'){
   if(!verifyBuildTicket(env.BUILD_TICKET_KEY,req.headers.get('authorization')??'','chunk'))return reply(404,{error:'not found'},run);
   const file_id=req.headers.get('X-TV-Bridge-File'),rawIndex=req.headers.get('X-TV-Bridge-Index'),rawLength=req.headers.get('content-length');
   if(!validId(file_id)||!/^\d{1,4}$/.test(rawIndex??'')||!/^\d{1,7}$/.test(rawLength??'')||Number(rawLength)<1||Number(rawLength)>MAX_CHUNK)return reply(400,{error:'invalid request'},run);
   try{binaryChunk=Buffer.from(await req.arrayBuffer());if(binaryChunk.length!==Number(rawLength))throw Error('invalid length');}catch{return reply(400,{error:'invalid chunk length'},run);}
   body={op:'chunk',file_id,index:Number(rawIndex)};
  }else{
   try{body=req.method==='POST'?await requestBody(req):{};}catch{return reply(400,{error:'invalid request'},run);}
  }
  const h=headers(run);let status=200,response;
  const res={
   setHeader(name,value){h.set(name,String(value));return this;},
   status(code){status=code;return this;},
   json(data){h.set('Content-Type','application/json');response=new Response(JSON.stringify(data),{status,headers:h});return response;},
   end(data){response=new Response(data??null,{status,headers:h});return response;}
  };
  try{
   const budgetDb=env.BRIDGE_BUDGET??env.BRIDGE_DB;
   const handler=createBridgeHandler({storage:r2Storage(env.BRIDGE_FILES,r2Budget(budgetDb),r2LiveAccounting(budgetDb,production?'tv-bridge-private-files':'tv-bridge-candidate-files')),transaction:d1Transaction(env.BRIDGE_DB),env,BlobPreconditionFailedError:R2PreconditionFailedError,signals,version:production?'0.16.0':'0.16.0-candidate'});
   await handler({method:req.method,headers:{authorization:req.headers.get('authorization')??''},query,body,binaryChunk},res);
   return response??reply(503,{error:'bridge unavailable'},run);
  }catch{return reply(503,{error:'bridge unavailable'},run);}
 }
};
