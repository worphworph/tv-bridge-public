import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFileSync} from 'node:fs';
import {webcrypto} from 'node:crypto';

const source=readFileSync(new URL('../android/BridgeDocument.js',import.meta.url),'utf8');
function sample({metas=[],body='transparent',root='transparent',hidden=false,ready='complete',headers=[],metrics={},url='https://example.invalid/',expected=url}={}){
 let listener;const sent=[];Object.assign(metrics,{canvas:0,hit:0,style:0,rect:0});
 const colorTable={red:[255,0,0,255],transparent:[0,0,0,0],
   'rgba(10, 20, 30, 0.5)':[10,20,30,128],'rgb(12, 34, 56)':[12,34,56,255],
   '#112233':[17,34,51,255],'#030405':[3,4,5,255],'#000000':[0,0,0,255],
   '#010203':[1,2,3,255],'#fafbfc':[250,251,252,255]};
 let current='#000000';
 const ctx={get fillStyle(){return current},set fillStyle(v){if(v in colorTable)current=v},
   clearRect(){},fillRect(){},getImageData(){return {data:colorTable[current]}}};
 const window={innerWidth:1000,innerHeight:600,addEventListener(){},matchMedia(m){return {matches:m==='(prefers-color-scheme: dark)'}}};
 window.top=window;
 const bodyNode={},rootNode={};
 const elements=headers.map(v=>({
   data:v,parentElement:v.translucent?{data:{opacity:'0.5'},parentElement:bodyNode}:bodyNode,
   getBoundingClientRect:()=>{metrics.rect++;return {top:v.top??0,left:v.left??0,right:(v.left??0)+(v.width??1000),height:v.height??65}}
 }));
 bodyNode.parentElement=rootNode;rootNode.parentElement=null;
 const document={readyState:ready,visibilityState:hidden?'hidden':'visible',body:bodyNode,documentElement:rootNode,
   head:{querySelectorAll(s){assert.equal(s,'meta[name="theme-color" i]');return metas.map(m=>({getAttribute:k=>m[k]??null}))}},
   elementsFromPoint(x,y){metrics.hit++;return elements.filter(el=>{const v=el.data;const r={top:v.top??0,left:v.left??0,right:(v.left??0)+(v.width??1000),height:v.height??65};return x>=r.left&&x<=r.right&&y>=r.top&&y<=r.top+r.height}).concat(bodyNode,rootNode)},
   createElement(tag){metrics.canvas++;assert.equal(tag,'canvas');return {getContext:()=>ctx};}};
 vm.runInNewContext(source,{window,document,location:{href:url,protocol:'https:'},crypto:webcrypto,
   getComputedStyle(el){metrics.style++;return {backgroundColor:el===bodyNode?body:el===rootNode?root:el.data.color??'transparent',display:'block',visibility:el.data?.hidden?'hidden':'visible',opacity:el.data?.opacity??'1',backgroundImage:el.data?.gradient?'linear-gradient(red,black)':'none'}},
   communicatePort:{onMessage:{addListener(fn){listener=fn}}},send(s){sent.push(JSON.parse(s))}});
 listener({tvBridgeRequest:{request_id:'theme-test',action:'theme_color',expected_url:expected}});
 return sent.find(x=>x.tvBridgeReply==='theme-test').result;
}
test('real body wins despite a brand meta; matching meta only when no surface',()=>{
 assert.deepEqual(sample({metas:[
   {content:'red',media:'(prefers-color-scheme: light)'},{content:'bogus'},
   {content:'rgba(10, 20, 30, 0.5)'},{content:'#112233',media:'(prefers-color-scheme: dark)'},{content:'red'}
 ],body:'#030405'}),{rgb:0x030405,source:'body',status:'ok'});
 assert.deepEqual(sample({metas:[{content:'bogus'},{content:'#112233',media:'(prefers-color-scheme: dark)'}]}),{rgb:0x112233,source:'meta',status:'ok'});
});
test('fallback favors opaque body, then opaque root; neutral black is valid',()=>{
 assert.deepEqual(sample({metas:[{content:'bogus'}],body:'rgb(12, 34, 56)',root:'#000000'}),{rgb:0x0c2238,source:'body',status:'ok'});
 assert.deepEqual(sample({body:'transparent',root:'#000000'}),{rgb:0,source:'root',status:'ok'});
});
test('transparent colors and hidden pages return no sample; request retains document guard',()=>{
 assert.deepEqual(sample(),{rgb:null,status:'no_color'});
 assert.deepEqual(sample({hidden:true,body:'red'}),{rgb:null,status:'hidden'});
 assert.equal(sample({expected:'https://wrong.invalid/'}).error,'page_changed');
});

test('actual body wins over header, then a visible header wins over brand meta',()=>{
 const headers=[{color:'#112233'}];
 assert.deepEqual(sample({headers,body:'red'}),{rgb:0xff0000,source:'body',status:'ok'});
 assert.deepEqual(sample({headers,metas:[{content:'red'}]}),{rgb:0x112233,source:'header',status:'ok'});
});
test('reject narrow/full-screen/offscreen/hidden/translucent/gradient headers',()=>{
 for(const header of [
  {color:'red',width:250},{color:'red',height:600},{color:'red',top:300},{color:'red',hidden:true},
  {color:'red',opacity:'0.5'},{color:'red',translucent:true},{color:'red',gradient:true},
  {color:'rgba(10, 20, 30, 0.5)'}
 ]) assert.deepEqual(sample({headers:[header],body:'#112233'}),{rgb:0x112233,source:'body',status:'ok'});
});
test('readiness statuses are distinct; output does not contain source text',()=>{
 assert.deepEqual(sample({ready:'loading',headers:[{color:'red'}]}),{rgb:null,status:'not_ready'});
 assert.deepEqual(sample({headers:[{color:'#000000'}]}),{rgb:0,source:'header',status:'ok'});
});

test('canonical meta fallback bypasses canvas; a solid body is cheap and defeats branding',()=>{
 for(const [content,rgb] of [['#abc',0xaabbcc],['#ABCDEF',0xabcdef],['#123f',0x112233],['#123456ff',0x123456],['rgb(12, 34, 56)',0x0c2238],['rgba(12,34,56,1)',0x0c2238]]){
  const metrics={};
  assert.deepEqual(sample({metas:[{content}],metrics}),{rgb,source:'meta',status:'ok'});
  assert.equal(metrics.canvas,0); assert.ok(metrics.hit<=3); assert.equal(metrics.style,2);
 }
});
test('fallback canonical CSS does not allocate canvas and hit-test budget is bounded',()=>{
 let metrics={};
 assert.deepEqual(sample({body:'rgb(12, 34, 56)',metrics}),{rgb:0x0c2238,source:'body',status:'ok'});
 assert.equal(metrics.canvas,0);assert.equal(metrics.hit,0);assert.equal(metrics.style,1);
 metrics={};
 assert.deepEqual(sample({headers:[{color:'#112233'}],metrics}),{rgb:0x112233,source:'header',status:'ok'});
 assert.equal(metrics.canvas,0);assert.equal(metrics.hit,2);assert.ok(metrics.style<=5);
 metrics={};
 sample({headers:Array.from({length:100},()=>({color:'red',width:10,left:495})),metrics});
 assert.ok(metrics.hit<=5);assert.ok(metrics.rect<=30);assert.equal(metrics.canvas,0);
});
test('complex CSS uses a single lazy canvas, while alpha hex is rejected',()=>{
 const metrics={};
 assert.deepEqual(sample({metas:[{content:'#1234'},{content:'#12345680'},{content:'red'}],metrics}),{rgb:0xff0000,source:'meta',status:'ok'});
 assert.equal(metrics.canvas,1);assert.ok(metrics.hit<=3);
});

test('approved Home and Wykop surfaces remain actual neutral/dark RGB without reading brand art',()=>{
 const metrics={}; assert.deepEqual(sample({body:'#1B141F',metas:[{content:'red'}],metrics}),{rgb:0x1b141f,source:'body',status:'ok'});
 assert.deepEqual(metrics,{canvas:0,hit:0,style:1,rect:0});
 assert.deepEqual(sample({body:'#121214',headers:[{color:'#3C3C3C'}],metas:[{content:'#E5AE00'}]}),{rgb:0x121214,source:'body',status:'ok'});
});
