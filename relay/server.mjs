import http from 'node:http';
import { randomUUID, timingSafeEqual } from 'node:crypto';
import { pathToFileURL } from 'node:url';

export function createBridge({controllerToken,deviceToken,now=Date.now}={}) {
  if (![controllerToken,deviceToken].every(t=>typeof t==='string'&&/^[A-Za-z0-9_-]{32,128}$/.test(t))||controllerToken===deviceToken) throw Error('Set distinct random controller and device tokens (32–128 URL-safe characters).');
  const commands=new Map(); let lastSeen=null;
  const ttl=30_000;
  const tools=[
    {name:'tv_status',description:'Check whether the paired browser is actively polling. Does not read browsing data.',inputSchema:{type:'object',properties:{},additionalProperties:false}},
    {name:'tv_open_url',description:'Open a user-requested HTTP(S) page on the paired TV. Returns queued status, not page load confirmation.',inputSchema:{type:'object',properties:{url:{type:'string',maxLength:2048}},required:['url'],additionalProperties:false}},
    {name:'tv_command_status',description:'Check whether a queued TV navigation was requested, rejected or expired.',inputSchema:{type:'object',properties:{id:{type:'string'}},required:['id'],additionalProperties:false}}
  ];
  const alive=()=>lastSeen!==null&&now()-lastSeen<10_000;
  function prune(){for(const [id,c] of commands){if(['queued','claimed'].includes(c.state)&&now()>=c.expires){c.state='expired';delete c.url;}if(now()-c.created>120_000)commands.delete(id);}}
  function auth(req,token){const a=Buffer.from(req.headers.authorization??'');const b=Buffer.from('Bearer '+token);return a.length===b.length&&timingSafeEqual(a,b);}
  function validUrl(value){if(typeof value!=='string'||value.length>2048||/[\u0000-\u0020\u007f]/.test(value))throw Error('Invalid URL');const u=new URL(value);if(!['https:','http:'].includes(u.protocol)||!u.hostname||u.username||u.password)throw Error('Only HTTP(S) URLs without embedded credentials are allowed');return u.href;}
  function call(name,args={}){prune();if(name==='tv_status')return {online:alive()};if(name==='tv_open_url'){const url=validUrl(args.url);if(!alive())return {state:'offline',message:'Open the TV browser and enable the bridge.'};if([...commands.values()].some(c=>['queued','claimed'].includes(c.state)))return {state:'busy'};if(commands.size>=128)return {state:'busy'};const id=randomUUID();commands.set(id,{id,url,state:'queued',created:now(),expires:now()+ttl});return {id,state:'queued',expires_in_seconds:30};}if(name==='tv_command_status'){const c=commands.get(args.id);return {id:args.id,state:c?.state??'unknown'};}throw Error('Unknown tool');}
  async function body(req){let size=0;const chunks=[];for await(const chunk of req){size+=chunk.length;if(size>16384)throw Error('Request too large');chunks.push(chunk);}return JSON.parse(Buffer.concat(chunks).toString('utf8')||'{}');}
  return http.createServer(async(req,res)=>{const send=(code,obj)=>{res.writeHead(code,{'Content-Type':'application/json','Cache-Control':'no-store','X-Content-Type-Options':'nosniff'});res.end(obj===undefined?'':JSON.stringify(obj));};try{
    prune();const path=new URL(req.url,'http://localhost').pathname;
    if(path==='/health'&&req.method==='GET')return send(200,{ok:true});
    if(path==='/mcp'){if(!auth(req,controllerToken))return send(401,{error:'unauthorized'});if(req.method!=='POST')return send(405,{error:'POST only'});const p=await body(req);if(!p||p.jsonrpc!=='2.0'||typeof p.method!=='string')return send(400,{error:'Invalid JSON-RPC'});if(p.method.startsWith('notifications/')&&p.id===undefined)return send(202);const reply=(result)=>send(200,{jsonrpc:'2.0',id:p.id??null,result});if(p.method==='initialize')return reply({protocolVersion:['2025-03-26','2025-06-18','2025-11-25'].includes(p.params?.protocolVersion)?p.params.protocolVersion:'2025-03-26',capabilities:{tools:{}},serverInfo:{name:'TV Bridge',version:'0.1.0'}});if(p.method==='ping')return reply({});if(p.method==='tools/list')return reply({tools});if(p.method==='tools/call'){try{const result=call(p.params?.name,p.params?.arguments);return reply({content:[{type:'text',text:JSON.stringify(result)}]});}catch(e){return reply({isError:true,content:[{type:'text',text:e.message}]});}}return send(200,{jsonrpc:'2.0',id:p.id??null,error:{code:-32601,message:'Method not found'}});}
    if(path.startsWith('/device/')){if(!auth(req,deviceToken))return send(401,{error:'unauthorized'});if(req.method!=='POST')return send(405,{error:'POST only'});if(path==='/device/poll'){lastSeen=now();const c=[...commands.values()].find(c=>c.state==='queued');if(!c)return send(200,{command:null});c.state='claimed';return send(200,{command:{id:c.id,url:c.url,valid_for_ms:c.expires-now()}});}if(path==='/device/ack'){const a=await body(req);const c=commands.get(a.id);if(!c||c.state!=='claimed'||!['navigation_requested','rejected'].includes(a.state))return send(409,{error:'invalid acknowledgement'});c.state=a.state;delete c.url;return send(200,{ok:true});}}
    return send(404,{error:'not found'});
  }catch(e){return send(400,{error:'invalid request'});}});
}
if(process.argv[1]&&import.meta.url===pathToFileURL(process.argv[1]).href){const s=createBridge({controllerToken:process.env.CONTROLLER_TOKEN,deviceToken:process.env.DEVICE_TOKEN});s.listen(Number(process.env.PORT??8787),process.env.HOST??'127.0.0.1',()=>console.log('TV Bridge listening; use a trusted HTTPS reverse proxy.'));}
