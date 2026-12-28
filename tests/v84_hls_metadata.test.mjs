import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
const source=fs.readFileSync(new URL('../android/BridgeVideoMetadata.js',import.meta.url),'utf8');
const context=vm.createContext({URL,AbortController,TextDecoder,Uint8Array,DataView,Map,Set,setTimeout,clearTimeout,console});
vm.runInContext(source,context);
// ffmpeg-style VOD playlists, relative variants and segment paths; only manifests are requested.
const master='#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-STREAM-INF:BANDWIDTH=400000,RESOLUTION=640x360\nlow/index.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=1600000,RESOLUTION=1280x720\nhigh/index.m3u8\n';
const vod='#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:0\n#EXTINF:2.000000,\nsegment000.ts\n#EXTINF:2.000000,\nsegment001.ts\n#EXTINF:1.500000,\nsegment002.ts\n#EXT-X-ENDLIST\n';
const root='https://fixture.example/path/master.m3u8';
const high='https://fixture.example/path/high/index.m3u8';
const low='https://fixture.example/path/low/index.m3u8';
const probe=()=>context.bridgeCreateMetadataProbe(()=>{},()=>false,{});
test('HLS master dimensions and exact relative variant; VOD/live duration differs',()=>{
 const a=probe().parseHls(master,root);
 assert.equal(a.width,1280);assert.equal(a.height,720);assert.equal(a.variant,high);assert.equal(a.advertised,true);
 assert.equal(probe().parseHls(vod,high).duration,5.5);
 assert.equal(probe().parseHls(vod.replace('#EXT-X-ENDLIST',''),high).duration,null);
 assert.equal(probe().parseHls(vod.replace('#EXTINF:2.000000,','#EXT-X-KEY:METHOD=AES-128,URI="key"\n#EXTINF:2.000000,'),high),null);
});
async function run(captured,redirect=false){
 const calls=[];let resolve;
 const finished=new Promise(r=>resolve=r);
 const p=context.bridgeCreateMetadataProbe((url,result)=>{
  if(result && !['started','skip_queued'].includes(result.status))resolve(result);
 },()=>false,{fetch:async(url,options)=>{
  calls.push({url,redirect:options.redirect,headers:options.headers});
  assert.equal(options.redirect,'error');
  if(redirect)throw TypeError('redirect rejected by fetch');
  const content=url===root?master:url===high?vod:null;
  assert.ok(content,'never requests uncaptured variant or segment');
  return new Response(content,{status:200,headers:{'Content-Type':'application/vnd.apple.mpegurl'}});
 }},url=>captured.includes(url),()=>true);
 p.beginScan('https://fixture.example/page');
 p.observe({isConnected:true,mediaKeys:null,videoWidth:0,videoHeight:0,duration:NaN,ownerDocument:{visibilityState:'visible',defaultView:{location:new URL('https://fixture.example/page')}}},root,'application/vnd.apple.mpegurl',true);
 p.finishScan();
 const value=await finished;p.clear();return {calls,value};
}
test('HLS captured variant gives VOD duration; no media segments fetched',async()=>{
 const {calls,value}=await run([high,low]);
 assert.deepEqual(calls.map(c=>c.url),[root,high]);
 assert.equal(value.status,'complete');assert.equal(value.width,1280);assert.equal(value.height,720);assert.equal(value.duration,5.5);
 assert.equal(value.requests,2);assert.ok(calls.every(c=>!('Range' in c.headers)));
});
test('HLS unknown variant is never fetched, resolution remains advertised',async()=>{
 const {calls,value}=await run([]);
 assert.deepEqual(calls.map(c=>c.url),[root]);assert.equal(value.status,'complete');assert.equal(value.duration,null);assert.equal(value.width,1280);
});
test('HLS redirects deliberately refused by page-principal probe; no follow or segment fetch',async()=>{
 const {calls,value}=await run([high],true);
 assert.deepEqual(calls.map(c=>c.url),[root]);assert.equal(value.status,'denied');assert.equal(value.width,null);
});
