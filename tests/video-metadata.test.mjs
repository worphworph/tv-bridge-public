import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
const src=fs.readFileSync(new URL('../android/BridgeVideoMetadata.js',import.meta.url),'utf8');
const factory=vm.runInNewContext(src+'\nbridgeCreateMetadataProbe',{URL,TextDecoder,AbortController,setTimeout,clearTimeout,Uint8Array,DataView,Map});
const make=()=>factory(()=>{},()=>false);
test('HLS only advertises exact master resolution and ended duration',()=>{
    const p=make();
    const master=p.parseHls('#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1,RESOLUTION=640x360\nlow.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=2,RESOLUTION=1920x1080\nhi.m3u8','https://example.test/master.m3u8');
    assert.equal(master.width,1920);assert.equal(master.height,1080);assert.equal(master.advertised,true);assert.equal(master.duration,null);
    const media=p.parseHls('#EXTM3U\n#EXTINF:3.5,\na.ts\n#EXTINF:4,\nb.ts\n#EXT-X-ENDLIST','https://example.test/hi.m3u8');
    assert.equal(media.duration,7.5);assert.equal(media.width,null);
    assert.equal(p.parseHls('#EXTM3U\n#EXTINF:3,\na.ts','https://example.test/live.m3u8').duration,null);
    assert.equal(p.parseHls('#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI="key"\n#EXTINF:3,\na.ts\n#EXT-X-ENDLIST','https://example.test/encrypted.m3u8'),null);
});
function box(type,...parts){
    const body=Buffer.concat(parts);const h=Buffer.alloc(8);h.writeUInt32BE(body.length+8);h.write(type,4);return Buffer.concat([h,body]);
}
test('MP4 extracts geometry and movie duration from moov metadata, without media samples',()=>{
    const m=Buffer.alloc(20);m.writeUInt32BE(1000,12);m.writeUInt32BE(123400,16);
    const t=Buffer.alloc(84);t.writeUInt32BE(1280*65536,76);t.writeUInt32BE(720*65536,80);
    const h=Buffer.alloc(12);h.write('vide',8);
    const bytes=box('moov',box('mvhd',m),box('trak',box('tkhd',t),box('mdia',box('hdlr',h))));
    const p=make();const b=p.box(new DataView(bytes.buffer,bytes.byteOffset,bytes.length),0,bytes.length);
    const val=p.parseMoov(bytes,b);assert.equal(val.width,1280);assert.equal(val.height,720);assert.equal(val.duration,123.4);
    const encrypted=box('moov',box('pssh',Buffer.alloc(8)),box('mvhd',m),box('trak',box('tkhd',t),box('mdia',box('hdlr',h))));
    assert.equal(p.parseMoov(encrypted,p.box(new DataView(encrypted.buffer,encrypted.byteOffset,encrypted.length),0,encrypted.length)),null);
});
function video(){
    const w={location:{href:'https://example.test/page',protocol:'https:'}};
    return {videoWidth:0,videoHeight:0,duration:NaN,isConnected:true,ownerDocument:{visibilityState:'visible',defaultView:w},mediaKeys:null};
}
const sleep=()=>new Promise(r=>setTimeout(r,20));
test('range refusal never reads body, no autoplay or element mutation',async()=>{
    let reads=0,cancels=0,requests=0;const reports=[];
    const v=video(), url='https://example.test/file.mp4';
    const p=factory((u,r)=>reports.push([u,r]),()=>false,{fetch:async(u,o)=>{
        requests++;assert.equal(u,url);assert.equal(o.mode,'cors');assert.equal(o.redirect,'error');assert.equal(o.headers.Range,'bytes=0-262143');
        return {status:200,headers:{get:()=>null},body:{getReader:()=>({read:async()=>{reads++;return {done:true}},cancel:async()=>{cancels++}})}};
    }});
    p.beginScan();p.observe(v,url,'video/mp4',true);p.finishScan();await sleep();
    assert.equal(requests,1);assert.equal(reads,0);assert.equal(cancels,1);
    assert.equal(reports.at(-1)[1].status,'range_refused');
    assert.equal(v.videoWidth,0);assert.equal(v.videoHeight,0);
});
test('late result from replaced source is ignored and probes are bounded',async()=>{
    let finish;const reports=[];const v=video(),url='https://example.test/video.m3u8';
    const p=factory((u,r)=>reports.push([u,r]),()=>false,{fetch:async()=>new Promise(r=>{finish=r})});
    p.beginScan();p.observe(v,url,'application/vnd.apple.mpegurl',true);p.finishScan();
    p.beginScan();p.finishScan();
    assert.equal(reports.at(-1)[1],null);
    finish({status:200,headers:{get:()=>null},body:{getReader:()=>({read:async()=>({done:true}),cancel:async()=>{}})}});
    await sleep();
    assert.equal(reports.at(-1)[1],null);
});

test('visible top-frame deferred FILE is probed even with more than four unrelated frames',async()=>{
    const v=video(), w=v.ownerDocument.defaultView, url='https://example.test/deferred.mp4', reports=[];
    w.top=w; w.frames=Array.from({length:8},()=>({}));w.length=w.frames.length;
    let calls=0;w.fetch=async()=>{calls++;return {status:200,headers:{get:()=>null},
      body:{getReader:()=>({read:async()=>({done:true}),cancel:async()=>{}})}}};
    const p=factory((u,r)=>reports.push([u,r]),()=>false);
    p.beginScan('https://example.test/page');p.observe(v,url,'video/mp4',true);p.finishScan();await sleep();
    assert.equal(calls,1);assert.equal(reports[0][1].status,'started');assert.equal(reports.at(-1)[1].status,'range_refused');
});
test('allowed frame slots are bounded and skip reason is explicit without a network attempt',()=>{
    const v=video(),w=v.ownerDocument.defaultView,top={frames:Array.from({length:5},()=>({})),length:5};
    top.frames[4]=w;w.top=top;let calls=0;w.fetch=async()=>{calls++;throw Error('must not fetch')};
    const reports=[];const p=factory((u,r)=>reports.push(r),()=>false);
    p.beginScan();p.observe(v,'https://example.test/file.mp4','video/mp4',true);p.finishScan();
    assert.equal(calls,0);assert.equal(reports.at(-1).id,0);assert.equal(reports.at(-1).status,'skip_frame_budget');
});
test('queued candidate starts when first settles without another DOM scan; no duplicate attempts',async()=>{
    const reports=[],pending=[],a=video(),b=video(),c=video();
    const urls=['https://example.test/a.mp4','https://example.test/b.mp4','https://example.test/c.mp4'];
    const p=factory((u,r)=>reports.push([u,r]),()=>false,{fetch:async()=>new Promise(resolve=>pending.push(resolve))});
    const refused=()=>({status:200,headers:{get:()=>null},body:{getReader:()=>({read:async()=>({done:true}),cancel:async()=>{}})}});
    p.beginScan('https://example.test/page');[a,b,c].forEach((v,i)=>p.observe(v,urls[i],'video/mp4',true));p.finishScan();
    assert.equal(pending.length,1);assert.equal(reports.find(x=>x[0]===urls[1])[1].status,'skip_queued');
    pending[0](refused());await sleep();assert.equal(pending.length,2);
    pending[1](refused());await sleep();assert.equal(pending.length,2);
    assert.equal(reports.filter(x=>x[0]===urls[2]).at(-1)[1].status,'skip_budget');
    p.beginScan('https://example.test/page');[a,b,c].forEach((v,i)=>p.observe(v,urls[i],'video/mp4',true));p.finishScan();
    assert.equal(pending.length,2);
    p.beginScan('https://example.test/next');p.observe(c,urls[2],'video/mp4',true);p.finishScan();
    assert.equal(pending.length,3);pending[2](refused());await sleep();
});
test('unknown metadata not actually associated or DRM is never fetched; skip reasons distinguish both',()=>{
    const reports=[],v=video(),drm=video();drm.mediaKeys={};let calls=0;
    const p=factory((u,r)=>reports.push(r),()=>false,{fetch:async()=>{calls++;throw Error('must not fetch')}});
    p.beginScan();p.observe(v,'https://example.test/alt.mp4','video/mp4',false);
    p.observe(drm,'https://example.test/drm.mp4','video/mp4',true);p.finishScan();
    assert.equal(calls,0);assert.deepEqual(reports.map(r=>r.status),['skip_not_actual','skip_drm']);
});
test('queued exact source is revalidated before any request',async()=>{
    let active=true,resolveFirst,requests=0;const a=video(),b=video(),reports=[];
    const p=factory((u,r)=>reports.push(r),()=>false,{fetch:async()=>{requests++;return new Promise(resolve=>{resolveFirst=resolve})}},null,(v)=>v!==b||active);
    p.beginScan();p.observe(a,'https://example.test/1.mp4','video/mp4',true);p.observe(b,'https://example.test/2.mp4','video/mp4',true);
    p.finishScan();active=false;resolveFirst({status:200,headers:{get:()=>null},body:{getReader:()=>({read:async()=>({done:true}),cancel:async()=>{}})}});
    await sleep();assert.equal(requests,1);assert.equal(reports.at(-1).status,'skip_inactive');
});
