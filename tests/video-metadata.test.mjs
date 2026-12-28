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
