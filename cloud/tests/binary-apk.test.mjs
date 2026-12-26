import test from 'node:test';
import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
import {DatabaseSync} from 'node:sqlite';
import {readFileSync} from 'node:fs';
import worker from '../cloudflare/worker.mjs';
import {issueBuildTicket} from '../lib/build-ticket.mjs';

function fixture(){
 const objects=new Map();let seq=0;
 const bucket={
  async get(k){const x=objects.get(k);return x?{body:new Response(x.data).body,etag:x.etag}:null;},
  async head(k){const x=objects.get(k);return x?{etag:x.etag,size:x.data.length}:null;},
  async put(k,data,{onlyIf}){const old=objects.get(k);if(onlyIf.get('if-none-match')==='*'&&old)return null;if(onlyIf.has('if-match')&&onlyIf.get('if-match')!=='"'+old?.etag+'"')return null;const x={data:Buffer.from(data),etag:String(++seq)};objects.set(k,x);return {etag:x.etag,key:k};},
  async list({prefix}){return {objects:[...objects].filter(([k])=>k.startsWith(prefix)).map(([key,v])=>({key,size:v.data.length})),truncated:false};},
  async delete(keys){for(const k of keys)objects.delete(k);}
 };
 // The production path now takes a D1 CAS lease before staging writes. Use an
 // actual sqlite-backed D1 adapter so the fixture exercises the fence, not a
 // reservation-only stub which cannot SELECT or compare revisions.
 const sql=new DatabaseSync(':memory:');
 sql.exec(readFileSync(new URL('../cloudflare/schema.sql',import.meta.url),'utf8'));
 const db={prepare(query){const statement=sql.prepare(query);const bound=(args=[])=>({
  first:async()=>statement.get(...args)??null,
  run:async()=>{const r=statement.run(...args);return {success:true,meta:{changes:Number(r.changes)}};},
  all:async()=>({success:true,results:statement.all(...args)})
 });return {...bound(),bind(...args){return bound(args);}};}};
 const key='a'.repeat(64),env={BRIDGE_DB:db,BRIDGE_FILES:bucket,BRIDGE_BUDGET:db,DEVICE_TOKEN:'d'.repeat(40),CONTROLLER_TOKEN:'c'.repeat(40),BUILD_TICKET_KEY:key,RELAY_PRODUCTION:'yes'};
 const token=scope=>'Bearer '+issueBuildTicket(key,scope).ticket;
 async function json(payload,scope='build'){return worker.fetch(new Request('https://test.example/build/file',{method:'POST',headers:{authorization:token(scope),'content-type':'application/json'},body:JSON.stringify(payload)}),env);}
 async function binary(id,index,bytes,scope='build',length=bytes.length){return worker.fetch(new Request('https://test.example/build/file',{method:'POST',headers:{authorization:token(scope),'content-type':'application/octet-stream','content-length':String(length),'X-TV-Bridge-File':id,'X-TV-Bridge-Index':String(index)},body:bytes}),env);}
 return {json,binary,objects,state:()=>JSON.parse(sql.prepare('SELECT payload FROM bridge_state WHERE id=1').get().payload)};
}
test('binary APK chunks preserve bytes, resume, legacy JSON compatibility and scoped authorization',async()=>{
 const {json,binary,objects,state}=fixture();
 const bytes=Buffer.alloc(2*1024*1024,0xab),tail=Buffer.from([0,1,2,255]),file=Buffer.concat([bytes,tail]);
 const args={op:'init',name:'test.apk',size:file.length,sha256:createHash('sha256').update(file).digest('hex'),chunk_size:bytes.length,resume:true};
 let r=await json(args);assert.equal(r.status,200);const m=await r.json();
 assert.equal((await binary(m.id,0,bytes,'probe')).status,404);
 assert.equal((await binary(m.id,0,bytes.subarray(0,10))).status,400);
 assert.equal((await binary(m.id,0,bytes,'build',100)).status,400);
 assert.equal((await binary(m.id,0,bytes)).status,200);
 assert.equal((await binary(m.id,0,bytes)).status,200);
 assert.equal((await binary(m.id,0,Buffer.alloc(bytes.length,0x77))).status,503);
 r=await json(args);assert.equal(r.status,200);assert.deepEqual((await r.json()).received_indices,[0]);
 assert.equal((await json({op:'chunk',file_id:m.id,index:1,data:tail.toString('base64')})).status,200);
 r=await json({op:'finish',file_id:m.id});assert.equal(r.status,200);assert.equal((await r.json()).state,'ready');
 assert.deepEqual(objects.get('transfer-data/'+m.id+'/0').data,bytes);
 assert.deepEqual(objects.get('transfer-data/'+m.id+'/1').data,tail);
 assert.deepEqual(state().stageLocks,{},'all staging locks released after rejected and successful chunks');
});
