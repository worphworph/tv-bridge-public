import test from 'node:test';
import assert from 'node:assert/strict';
import {WakeHub} from '../cloudflare/wake-hub.mjs';
const id='12345678-abcd-1234-abcd-123456789abc';
const other='22345678-abcd-1234-abcd-123456789abc';
const post=(route,data={})=>new Request('https://internal/'+route,{method:'POST',body:JSON.stringify(data)});
const make=(sockets=[])=>new WakeHub({getWebSockets:()=>sockets},{});
test('queued notifications carry only wake hints and tolerate broken sockets',async()=>{
 const seen=[];const h=make([{send:x=>seen.push(x)},{send(){throw Error('closed')},close(){}}]);
 const result=await h.fetch(post('queued',{id,private:'must not leak'}));
 assert.deepEqual(await result.json(),{ok:true,count:1});assert.deepEqual(seen,['wake']);
});
test('receipt wakes only matching waiters and supports duplicates',async()=>{
 const h=make();const a=h.fetch(post('wait',{id,ms:500}));const b=h.fetch(post('wait',{id:other,ms:40}));
 await h.fetch(post('receipt',{id}));assert.deepEqual(await (await a).json(),{signaled:true});
 assert.deepEqual(await (await b).json(),{signaled:false});
 assert.deepEqual(await (await h.fetch(post('wait',{id,ms:500}))).json(),{signaled:true});
 assert.equal(h.waiterCount,0);
});
test('lost signal times out and does not claim or execute anything',async()=>{
 const h=make();assert.deepEqual(await (await h.fetch(post('wait',{id,ms:15}))).json(),{signaled:false});
 assert.equal(h.waiterCount,0);assert.equal(h.waiters.size,0);
});
test('invalid requests and device-originated application messages are rejected',async()=>{
 const h=make();assert.equal((await h.fetch(post('wait',{id,ms:3001}))).status,400);
 assert.equal((await h.fetch(post('receipt',{id:'invalid'}))).status,400);
 assert.equal((await h.fetch(post('claim',{id}))).status,404);
 let code;h.webSocketMessage({close:c=>code=c},'command');assert.equal(code,1008);
});
test('hibernation or restart can lose only hints, not stored commands',async()=>{
 const first=make();await first.fetch(post('receipt',{id}));
 const next=make();assert.deepEqual(await (await next.fetch(post('wait',{id,ms:5}))).json(),{signaled:false});
});
