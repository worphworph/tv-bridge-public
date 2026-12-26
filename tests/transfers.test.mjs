import test from 'node:test';
import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
import {metadata,decodeChunk,transferStore,MIN_CHUNK,MAX_FILE,MAX_EXPORT,EXPORT_CHUNK,MAX_READ} from '../cloud/lib/transfers.mjs';
const digest=b=>createHash('sha256').update(b).digest('hex');
test('metadata and chunk boundaries',()=>{
 const b=Buffer.from('hello'),a={name:'napisy.srt',size:b.length,sha256:digest(b)};
 const m=metadata(a);assert.deepEqual(decodeChunk(m,0,b.toString('base64')),b);
 assert.throws(()=>metadata({...a,name:'../secret'}));assert.throws(()=>metadata({...a,size:MAX_FILE+1}));
 assert.throws(()=>decodeChunk(m,1,b.toString('base64')));assert.throws(()=>decodeChunk(m,0,'AAAA'));
 assert.throws(()=>metadata(a,true));assert.equal(metadata({...a,name:'file.pdf'}).kind,'file');
});
test('private staging, missing chunks, retries and cleanup',async()=>{
 const mem=new Map();let serial=0;
 const store=transferStore({
  get:async p=>{const x=mem.get(p);return x?{stream:new Response(x.data).body,blob:{etag:x.etag}}:null;},
  put:async(p,data,o)=>{if(mem.has(p)&&!o.allowOverwrite)throw Error('exists');if(o.ifMatch&&mem.get(p)?.etag!==o.ifMatch)throw Error('conflict');mem.set(p,{data:Buffer.from(data),etag:String(++serial)});},
  list:async({prefix})=>({blobs:[...mem].filter(([p])=>p.startsWith(prefix)).map(([pathname,x])=>({pathname,size:x.data.length})),hasMore:false}),
  del:async paths=>paths.forEach(p=>mem.delete(p))
 });
 const a=Buffer.alloc(MIN_CHUNK,9),b=Buffer.from('end'),all=Buffer.concat([a,b]);
 const m=await store.stage({op:'init',name:'test.bin',size:all.length,sha256:digest(all)});
 await assert.rejects(store.ready(m.id));await assert.rejects(store.stage({op:'finish',file_id:m.id}));
 await store.stage({op:'chunk',file_id:m.id,index:0,data:a.toString('base64')});
 await store.stage({op:'chunk',file_id:m.id,index:0,data:a.toString('base64')});
 await assert.rejects(store.stage({op:'chunk',file_id:m.id,index:0,data:Buffer.alloc(a.length,8).toString('base64')}));
 await store.stage({op:'chunk',file_id:m.id,index:1,data:b.toString('base64')});
 assert.equal((await store.stage({op:'finish',file_id:m.id})).state,'ready');
 assert.deepEqual(await store.getChunk(m.id,1),b);assert.equal((await store.ready(m.id)).sha256,digest(all));
 await store.discard(m.id);await assert.rejects(store.ready(m.id));assert.equal(mem.size,0);
});

test('512 MiB protocol 4 metadata permits large APK and bounds chunk count',()=>{
 const hash='a'.repeat(64);
 const large=metadata({name:'test.apk',size:203350633,sha256:hash,chunk_size:2*1024*1024},true);
 assert.equal(large.chunks,97);
 const max=metadata({name:'large.bin',size:MAX_FILE,sha256:hash,chunk_size:MIN_CHUNK});
 assert.equal(max.chunks,2048);
 assert.throws(()=>metadata({name:'large.bin',size:MAX_FILE+1,sha256:hash}));
});

test('reverse export is direction-isolated, checksum verified, range bounded and expiring',async()=>{
 const mem=new Map();let serial=0;
 const storage={
  get:async p=>{const x=mem.get(p);return x?{stream:new Response(x.data).body,blob:{etag:x.etag}}:null;},
  put:async(p,data,o)=>{assert.equal(o.access,'private');if(mem.has(p)&&!o.allowOverwrite)throw Error('exists');if(o.ifMatch&&mem.get(p)?.etag!==o.ifMatch)throw Error('conflict');mem.set(p,{data:Buffer.from(data),etag:String(++serial)});},
  list:async({prefix})=>({blobs:[...mem].filter(([p])=>p.startsWith(prefix)).map(([pathname,x])=>({pathname,size:x.data.length})),hasMore:false}),
  del:async paths=>paths.forEach(p=>mem.delete(p))
 };
 const forward=transferStore(storage),reverse=transferStore(storage,true);
 const id='aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee',bad='bbbbbbbb-bbbb-cccc-dddd-eeeeeeeeeeee';
 const first=Buffer.alloc(EXPORT_CHUNK,11),tail=Buffer.from('end'),bytes=Buffer.concat([first,tail]);
 const meta={name:'test.bin',size:bytes.length,sha256:digest(bytes)};
 await assert.rejects(reverse.initExport(id,{...meta,size:MAX_EXPORT+1}));
 await reverse.initExport(id,meta);assert.equal((await reverse.initExport(id,meta)).id,id);
 await assert.rejects(reverse.initExport(id,{...meta,name:'other.bin'}));
 await assert.rejects(forward.getChunk(id,0));await assert.rejects(reverse.readExport(id,0,MAX_READ));
 await reverse.stage({op:'chunk',file_id:id,index:0,data:first.toString('base64')});
 await assert.rejects(reverse.stage({op:'finish',file_id:id}));
 await reverse.stage({op:'chunk',file_id:id,index:1,data:tail.toString('base64')});
 await reverse.stage({op:'finish',file_id:id});assert.equal((await reverse.inspectExport(id)).sha256,meta.sha256);
 const range=await reverse.readExport(id,EXPORT_CHUNK-2,5);
 assert.deepEqual(Buffer.from(range.data,'base64'),bytes.subarray(EXPORT_CHUNK-2));assert.equal(range.next_offset,null);
 await assert.rejects(reverse.readExport(id,0,MAX_READ+1));
 assert.equal((await forward.stage({op:'list'})).files.length,0);
 assert.equal((await reverse.stage({op:'list'})).files.length,1);
 await reverse.initExport(bad,{name:'bad.bin',size:3,sha256:digest(Buffer.from('abc'))});
 await reverse.stage({op:'chunk',file_id:bad,index:0,data:Buffer.from('xyz').toString('base64')});
 await assert.rejects(reverse.stage({op:'finish',file_id:bad}),/checksum mismatch/);
 await assert.rejects(reverse.inspectExport(bad));
 const key='export-manifests/'+id+'.json',m=JSON.parse(mem.get(key).data);m.expires=Date.now()-1;mem.get(key).data=Buffer.from(JSON.stringify(m));
 await reverse.cleanup();await assert.rejects(reverse.inspectExport(id));assert.equal(mem.has(key),false);
 await reverse.discard(bad);assert.equal(mem.size,0);
 const subtitle=Buffer.from('1\n00:00:01,000 --> 00:00:02,000\nZażółć gęślą jaźń.\n','utf8');
 await reverse.initExport(id,{name:'test.srt',size:subtitle.length,sha256:digest(subtitle)});
 await reverse.stage({op:'chunk',file_id:id,index:0,data:subtitle.toString('base64')});
 await reverse.stage({op:'finish',file_id:id});
 assert.equal((await reverse.readExportText(id)).text,subtitle.toString('utf8'));
 await reverse.discard(id);
 const binary=Buffer.from([0,1,2]);
 await reverse.initExport(id,{name:'bad.txt',size:binary.length,sha256:digest(binary)});
 await reverse.stage({op:'chunk',file_id:id,index:0,data:binary.toString('base64')});await reverse.stage({op:'finish',file_id:id});
 await assert.rejects(reverse.readExportText(id),/not text/);await reverse.discard(id);
});

test('manifest finish recovers authoritative ETag without blind overwrite',async()=>{
 const mem=new Map();let serial=0,conflicts=0;
 const storage={
 get:async p=>{const x=mem.get(p);return x?{stream:new Response(x.data).body,blob:{etag:'representation-'+x.etag}}:null;},
 head:async p=>({etag:mem.get(p)?.etag}),
 put:async(p,data,o)=>{if(mem.has(p)&&!o.allowOverwrite)throw Error('exists');if(o.ifMatch&&mem.get(p)?.etag!==o.ifMatch){conflicts++;throw Error('ETag conflict');}mem.set(p,{data:Buffer.from(data),etag:String(++serial)});},
 list:async({prefix})=>({blobs:[...mem].filter(([p])=>p.startsWith(prefix)).map(([pathname,x])=>({pathname,size:x.data.length})),hasMore:false}),
 del:async paths=>paths.forEach(p=>mem.delete(p))};
 const store=transferStore(storage,true),id='aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee',bytes=Buffer.from('abc');
 await store.initExport(id,{name:'test.txt',size:3,sha256:digest(bytes)});
 await store.stage({op:'chunk',file_id:id,index:0,data:bytes.toString('base64')});
 assert.equal((await store.stage({op:'finish',file_id:id})).state,'ready');assert.equal(conflicts,1);
 assert.equal((await store.readExportText(id)).text,'abc');
});
