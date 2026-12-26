import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import vm from 'node:vm';
const source=readFileSync(new URL('../android/BridgeVideoPreview.js',import.meta.url),'utf8');
function env() {
 const ctx=vm.createContext({URL});
 vm.runInContext(source,ctx);
 let calls=0;
 const make=(extra={})=>({
  currentSrc:'https://example.test/video.mp4',readyState:2,videoWidth:1920,videoHeight:1080,currentTime:0,
  ownerDocument:{createElement(){calls++;return {width:0,height:0,getContext(){return {drawImage(){},getImageData(){return {data:new Uint8ClampedArray(256).fill(200)}}}},toDataURL(){return 'data:image/jpeg;base64,YQ=='}}}},
  ...extra
 });
 return {ctx,make,calls:()=>calls};
}
test('preview uses already decoded frame once, without starting playback or fetching',()=>{
 const {ctx,make,calls}=env();
 const v=make();
 assert.equal(ctx.bridgeVideoPreview(v),'data:image/jpeg;base64,YQ==');
 assert.equal(ctx.bridgeVideoPreview(v),'data:image/jpeg;base64,YQ==');
 assert.equal(calls(),1);
});
test('protected, blob and not-yet-decoded media do not attempt capture',()=>{
 const {ctx,make,calls}=env();
 for(const v of [make({mediaKeys:{}}),make({currentSrc:'blob:foo'}),make({readyState:1}),make({videoWidth:0})])
  assert.equal(ctx.bridgeVideoPreview(v),null);
 assert.equal(calls(),0);
});
test('preview capture is bounded and tainted canvas never retries',()=>{
 const {ctx,make,calls}=env();
 let attempts=0;
 const v=make({ownerDocument:{createElement(){attempts++;return {getContext(){return {drawImage(){throw Object.assign(Error('tainted'),{name:'SecurityError'})}}}}}}});
 assert.equal(ctx.bridgeVideoPreview(v),null);
 assert.equal(ctx.bridgeVideoPreview(v),null);
 assert.equal(attempts,1);
 for(let i=0;i<15;i++)ctx.bridgeVideoPreview(make());
 assert.equal(calls(),11);
});

test('black frame may be retried once when playback advances',()=>{
 const {ctx,make}=env();
 let black=true,draws=0;
 const v=make({ownerDocument:{createElement(){return {width:0,height:0,getContext(){return {
 drawImage(){draws++},getImageData(){return {data:new Uint8ClampedArray(256).fill(black?0:200)}}
 }},toDataURL(){return 'data:image/jpeg;base64,YQ=='}}}}});
 assert.equal(ctx.bridgeVideoPreview(v),null);
 assert.equal(ctx.bridgeVideoPreview(v),null);
 assert.equal(draws,1);
 v.currentTime=1;black=false;
 assert.equal(ctx.bridgeVideoPreview(v),'data:image/jpeg;base64,YQ==');
 assert.equal(ctx.bridgeVideoPreview(v),'data:image/jpeg;base64,YQ==');
 assert.equal(draws,2);
});
test('already decoded matching poster can be used before video metadata',()=>{
 const {ctx,make}=env();
 const image={complete:true,naturalWidth:320,naturalHeight:180,src:'https://example.test/poster.jpg'};
 const v=make({poster:image.src,readyState:0,videoWidth:0,videoHeight:0});
 v.ownerDocument.images=[image];
 assert.equal(ctx.bridgeVideoPreview(v),'data:image/jpeg;base64,YQ==');
});

test('MSE is attributed only to a uniquely associated video.js manifest',()=>{
 const {ctx,make,calls}=env();
 const v=make({currentSrc:'blob:https://example.test/a'});
 const player=(url,belongs=true)=>({el:()=>({contains:()=>belongs,querySelectorAll:()=>[v]}),currentSource:()=>({src:url,type:'application/x-mpegURL'})});
 const players={a:player('https://example.test/a.m3u8'),b:player('https://example.test/b.m3u8',false)};
 v.ownerDocument.baseURI='https://example.test/';
 v.ownerDocument.defaultView={videojs:{getPlayers:()=>players}};
 assert.equal(ctx.bridgeVideoSource(v),'https://example.test/a.m3u8');
 assert.equal(ctx.bridgeVideoPreview(v),'data:image/jpeg;base64,YQ==');
 assert.equal(calls(),1);
 players.b=player('https://example.test/b.m3u8');
 assert.equal(ctx.bridgeVideoSource(v),null);
 assert.equal(ctx.bridgeVideoPreview(v),null);
 delete players.b;
 players.a=player('https://example.test/c.m3u8');
 assert.equal(ctx.bridgeVideoPreview(v),'data:image/jpeg;base64,YQ==');
 assert.equal(calls(),2);
 v.mediaKeys={};
 assert.equal(ctx.bridgeVideoPreview(v),null);
});
test('timeupdate retry is bounded by elapsed media time and capture budget',()=>{
 const {ctx,make}=env();
 const v=make({ownerDocument:{createElement(){return {getContext(){return {drawImage(){},getImageData(){return {data:new Uint8ClampedArray(256)}}}}}}}});
 assert.equal(ctx.bridgePreviewRetryDue(v),false);
 ctx.bridgeVideoPreview(v);
 assert.equal(ctx.bridgePreviewRetryDue(v),false);
 v.currentTime=.6;
 assert.equal(ctx.bridgePreviewRetryDue(v),true);
 ctx.bridgeVideoPreview(v);
 assert.equal(ctx.bridgePreviewRetryDue(v),false);
});

test('drawer judges all video formats by the same evidence, including WebM',()=>{
 const {ctx,make}=env();
 for(const url of ['film.mp4','film.webm','film.WEBM?token=x#t=4','movie.m4v','stream','movie.m3u8','movie.mpd']){
  const v=extra=>make({currentSrc:'https://example.test/'+url,...extra});
  assert.equal(ctx.bridgeDrawerEvidence(v({duration:3600})),true,url+' long film');
  assert.equal(ctx.bridgeDrawerEvidence(v({duration:3600,loop:true,autoplay:true,muted:true})),true,url+' long muted custom player');
  assert.equal(ctx.bridgeDrawerEvidence(v({duration:4,loop:true,autoplay:true,muted:true,controls:false})),false,url+' decorative loop');
  assert.equal(ctx.bridgeDrawerEvidence(v({duration:8,loop:true,muted:true,controls:false})),false,url+' hover loop');
  assert.equal(ctx.bridgeDrawerEvidence(v({duration:8,autoplay:true,muted:true,videoWidth:1920,videoHeight:1080})),false,url+' high resolution preview');
  assert.equal(ctx.bridgeDrawerEvidence(v({duration:4,loop:true,autoplay:true,muted:true,controls:true})),true,url+' controlled short clip');
  assert.equal(ctx.bridgeDrawerEvidence(v({duration:4,controls:false,muted:false})),true,url+' ordinary short clip');
  assert.equal(ctx.bridgeDrawerEvidence(v({duration:8,autoplay:true,videoWidth:140,videoHeight:100})),false,url+' tiny animation');
  assert.equal(ctx.bridgeDrawerEvidence(v({duration:Infinity,autoplay:true,muted:true})),true,url+' live stream');
  assert.equal(ctx.bridgeDrawerEvidence(v({duration:NaN})),null,url+' unknown duration');
  assert.equal(ctx.bridgeDrawerEvidence(v({duration:NaN,controls:true})),true,url+' controlled video before duration');
  assert.equal(ctx.bridgeDrawerEvidence(v({videoWidth:0,videoHeight:0})),null,url+' unknown dimensions');
  assert.equal(ctx.bridgeDrawerEvidence(v({duration:5,videoWidth:1,videoHeight:1})),false,url+' pixel');
 }
 assert.equal(ctx.bridgeDrawerEvidence(make({duration:3600,currentSrc:'https://example.test/stream',querySelectorAll:()=>[{src:'https://example.test/stream',type:'video/webm; codecs=vp9'}]})),true);
 assert.equal(ctx.bridgeDrawerEvidence(make({duration:30,currentSrc:'https://example.test/video.mp4',querySelectorAll:()=>[{src:'https://example.test/alternate.webm',type:'video/webm'}]})),true);
});
test('decorative video classification can change when actual metadata or controls change',()=>{
 const {ctx,make}=env();
 const v=make({duration:NaN,controls:false,autoplay:true,muted:true,loop:true});
 assert.equal(ctx.bridgeDrawerEvidence(v),null);
 v.duration=6;
 assert.equal(ctx.bridgeDrawerEvidence(v),false);
 v.controls=true;
 assert.equal(ctx.bridgeDrawerEvidence(v),true);
 v.controls=false;v.duration=3600;
 assert.equal(ctx.bridgeDrawerEvidence(v),true);
});

test('visible controlled deferred player is detected without requesting playback or metadata',()=>{
 const {ctx,make,calls}=env();
 const win={innerWidth:1280,innerHeight:720,getComputedStyle:()=>({display:'block',visibility:'visible',opacity:'1'})};
 const v=make({videoWidth:0,videoHeight:0,duration:NaN,readyState:0,controls:true,
  isConnected:true,loop:false,autoplay:false,muted:false,preload:'none',
  getBoundingClientRect:()=>({left:100,top:100,right:770,bottom:479})});
 v.ownerDocument.defaultView=win;
 v.load=()=>{throw Error('unexpected load')};v.play=()=>{throw Error('unexpected play')};
 assert.equal(ctx.bridgeDrawerEvidence(v),true);
 assert.equal(ctx.bridgeVideoPreview(v),null);
 assert.equal(calls(),0);
 v.videoWidth=1280;v.videoHeight=720;v.duration=120;v.readyState=1;
 assert.equal(ctx.bridgeDrawerEvidence(v),true);
});
test('deferred player promotion remains narrow; preview, hidden and unsourced media are not promoted',()=>{
 const {ctx,make}=env();
 const win={innerWidth:1280,innerHeight:720,getComputedStyle:()=>({display:'block',visibility:'visible',opacity:'1'})};
 const base={videoWidth:0,videoHeight:0,duration:NaN,readyState:0,controls:true,isConnected:true,
  getBoundingClientRect:()=>({left:100,top:100,right:770,bottom:479}),ownerDocument:{defaultView:win}};
 const cases=[
  {controls:false},{loop:true},{autoplay:true},{muted:true},{defaultMuted:true},
  {isConnected:false},{error:{}},{readyState:1},{currentSrc:''},{currentSrc:'blob:fake'},
  {getBoundingClientRect:()=>({left:10,top:10,right:30,bottom:30})},
  {getBoundingClientRect:()=>({left:1500,top:100,right:2100,bottom:500})},
  {ownerDocument:{defaultView:{...win,getComputedStyle:()=>({display:'none',visibility:'visible',opacity:'1'})}}},
  {ownerDocument:{defaultView:{...win,getComputedStyle:()=>({display:'block',visibility:'hidden',opacity:'1'})}}},
  {ownerDocument:{defaultView:{...win,getComputedStyle:()=>({display:'block',visibility:'visible',opacity:'0'})}}},
 ];
 for(const extra of cases)assert.equal(ctx.bridgeDrawerEvidence(make({...base,...extra})),null,JSON.stringify(extra));
 assert.equal(ctx.bridgeDrawerEvidence(make({videoWidth:352,videoHeight:220,duration:7.916667,
  controls:false,loop:true,autoplay:true,muted:true})),false);
});
