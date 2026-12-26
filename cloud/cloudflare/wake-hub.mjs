// Ephemeral wake hints only. D1 remains the authoritative command/ACK store.
// No command payload, URL, credential, or receipt is carried by this object.
const ID=/^[a-f0-9-]{36}$/;
const MAX_WAITERS=16,MAX_RECENT=64,RECENT_MS=120000;
export class WakeHub {
 constructor(ctx,env){
  this.ctx=ctx;this.env=env;this.waiters=new Map();this.recent=new Map();this.waiterCount=0;
 }
 prune(now=Date.now()){
  for(const [id,until] of this.recent)if(until<=now)this.recent.delete(id);
  while(this.recent.size>MAX_RECENT)this.recent.delete(this.recent.keys().next().value);
 }
 async fetch(req){
  const path=new URL(req.url).pathname;
  if(path==='/connect'&&req.method==='GET'&&req.headers.get('Upgrade')?.toLowerCase()==='websocket'){
   // Called only through a private binding after Worker device authentication.
   const pair=new WebSocketPair(),client=pair[0],server=pair[1];
   this.ctx.acceptWebSocket(server,['device']);
   for(const socket of this.ctx.getWebSockets('device'))if(socket!==server)try{socket.close(1000,'replaced');}catch{}
   // Initial wake covers a command queued while the client was reconnecting.
   server.send('wake');
   return new Response(null,{status:101,webSocket:client});
  }
  if(path==='/queued'&&req.method==='POST'){
   let count=0;
   for(const socket of this.ctx.getWebSockets('device'))try{socket.send('wake');count++;}catch{try{socket.close(1011,'send failed');}catch{}}
   return Response.json({ok:true,count});
  }
  if((path==='/receipt'||path==='/wait')&&req.method==='POST'){
   const data=await req.json().catch(()=>null),id=data?.id;
   if(typeof id!=='string'||!ID.test(id))return new Response(null,{status:400});
   this.prune();
   if(path==='/receipt'){
    this.recent.set(id,Date.now()+RECENT_MS);this.prune();
    for(const finish of [...(this.waiters.get(id)??[])])finish(true);
    return Response.json({ok:true});
   }
   const ms=data?.ms;
   if(!Number.isInteger(ms)||ms<1||ms>3000)return new Response(null,{status:400});
   if(this.recent.has(id))return Response.json({signaled:true});
   if(this.waiterCount>=MAX_WAITERS)return Response.json({signaled:false});
   const signaled=await new Promise(resolve=>{
    let group=this.waiters.get(id);
    if(!group){group=new Set();this.waiters.set(id,group);}
    this.waiterCount++;
    let timer,done=false;
    const finish=value=>{
     if(done)return;done=true;clearTimeout(timer);group.delete(finish);this.waiterCount--;
     if(!group.size)this.waiters.delete(id);
     resolve(value);
    };
    group.add(finish);timer=setTimeout(()=>finish(false),ms);
   });
   return Response.json({signaled});
  }
  return new Response(null,{status:404});
 }
 // A device cannot inject commands or receipts. No application messages needed.
 webSocketMessage(ws,message){try{ws.close(1008,'unsupported message');}catch{}}
 webSocketClose(ws){try{ws.close(1000,'closed');}catch{}}
 webSocketError(ws){try{ws.close(1011,'socket error');}catch{}}
}
