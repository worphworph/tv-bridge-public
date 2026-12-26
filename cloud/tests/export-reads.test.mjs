import {test} from 'node:test';
import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
import {transferStore,EXPORT_CHUNK} from '../lib/transfers.mjs';
const hash=b=>createHash('sha256').update(b).digest('hex');
const id='aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee';
function fixture(ranged=false){
 const mem=new Map(),reads=[],ranges=[];let serial=0;
 const store=transferStore({
  get:async p=>{reads.push(p);const x=mem.get(p);return x?{stream:new Response(x.data).body,blob:{etag:x.etag}}:null;},
  ...(ranged?{getRange:async(p,offset,length,size)=>{ranges.push({p,offset,length,size});const x=mem.get(p);return x&&x.data.length===size?{stream:new Response(x.data.subarray(offset,offset+length)).body,blob:{etag:x.etag}}:null;}}:{}),
  put:async(p,data,o)=>{if(mem.has(p)&&!o.allowOverwrite)throw Error('exists');if(o.ifMatch&&mem.get(p)?.etag!==o.ifMatch)throw Error('conflict');mem.set(p,{data:Buffer.from(data),etag:String(++serial)});},
  list:async({prefix})=>({blobs:[...mem].filter(([p])=>p.startsWith(prefix)).map(([pathname,x])=>({pathname,size:x.data.length})),hasMore:false}),
  del:async paths=>paths.forEach(p=>mem.delete(p))
 },true);
 async function stage(name,bytes){
  await store.initExport(id,{name,size:bytes.length,sha256:hash(bytes),mime:'text/plain'});
  for(let offset=0,i=0;offset<bytes.length;offset+=EXPORT_CHUNK,i++)await store.stage({op:'chunk',file_id:id,index:i,data:bytes.subarray(offset,offset+EXPORT_CHUNK).toString('base64')});
  await store.stage({op:'finish',file_id:id});reads.length=0;
 }
 return {store,stage,reads,ranges,mem};
}
test('cross-chunk read uses one manifest and two data reads',async()=>{
 const f=fixture(),bytes=Buffer.concat([Buffer.alloc(EXPORT_CHUNK,11),Buffer.from('end')]);
 await f.stage('binary.bin',bytes);
 const r=await f.store.readExport(id,EXPORT_CHUNK-2,5);
 assert.deepEqual(Buffer.from(r.data,'base64'),bytes.subarray(EXPORT_CHUNK-2));
 assert.equal(r.next_offset,null);assert.equal(r.sha256,hash(bytes));
 assert.equal(f.reads.length,3);assert.equal(f.reads.filter(p=>p.includes('manifests')).length,1);
 f.reads.length=0;f.mem.delete('export-data/'+id+'/1');
 await assert.rejects(f.store.readExport(id,EXPORT_CHUNK-2,5),/missing chunk/);
});
test('UTF-8 text uses one manifest and one data read, checks full checksum',async()=>{
 const f=fixture(),bytes=Buffer.from('Zażółć gęślą jaźń.','utf8');
 await f.stage('article.txt',bytes);
 assert.equal((await f.store.readExportText(id)).text,bytes.toString('utf8'));
 assert.equal(f.reads.length,2);assert.equal(f.reads.filter(p=>p.includes('manifests')).length,1);
 f.mem.get('export-data/'+id+'/0').data=Buffer.alloc(bytes.length,65);
 await assert.rejects(f.store.readExportText(id),/checksum mismatch/);
});
test('empty export and EOF avoid chunk reads; each new request checks expiry',async()=>{
 const f=fixture();await f.stage('empty.txt',Buffer.alloc(0));
 assert.equal((await f.store.readExportText(id)).text,'');assert.equal(f.reads.length,1);
 f.reads.length=0;const r=await f.store.readExport(id,0,1);assert.equal(r.bytes,0);assert.equal(r.next_offset,null);assert.equal(f.reads.length,1);
 const key='export-manifests/'+id+'.json',m=JSON.parse(f.mem.get(key).data);m.expires=Date.now()-1;f.mem.get(key).data=Buffer.from(JSON.stringify(m));
 await assert.rejects(f.store.readExportText(id),/expired/);
});

test('bounded R2 ranges do not retrieve full chunks and extended reads are explicit',async()=>{
 const f=fixture(true),bytes=Buffer.concat([Buffer.alloc(EXPORT_CHUNK,11),Buffer.alloc(300000,22)]);
 await f.stage('binary.bin',bytes);
 const r=await f.store.readExport(id,EXPORT_CHUNK-100,262144,true);
 assert.deepEqual(Buffer.from(r.data,'base64'),bytes.subarray(EXPORT_CHUNK-100,EXPORT_CHUNK-100+262144));
 assert.equal(f.reads.length,1);assert.deepEqual(f.ranges.map(x=>x.length),[100,262044]);
 await assert.rejects(f.store.readExport(id,0,262144),/invalid read range/);
 await assert.rejects(f.store.readExport(id,0,262145,true),/invalid read range/);
});
