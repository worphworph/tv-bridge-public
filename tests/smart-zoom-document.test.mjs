import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFileSync} from 'node:fs';
import {TextEncoder} from 'node:util';
import {webcrypto} from 'node:crypto';
const script=readFileSync(new URL('../android/BridgeDocument.js',import.meta.url),'utf8');
// Recreate measured Shield form geometry at 125%: the form and heading
// are full-width blocks, but their actual content occupies only about 523px.
function setup(){
 let handler,clock=0,viewport={pageLeft:96,pageTop:54,width:768,height:432,scale:1.25};
 const events={},sent=[];
 function rect(l,t,w,h){return {left:l,top:t,right:l+w,bottom:t+h,width:w,height:h};}
 function element(tag,box){
  return {tagName:tag.toUpperCase(),isConnected:true,parentElement:null,clientWidth:box.width,clientHeight:box.height,
   scrollWidth:box.width,scrollHeight:box.height,box,nodeTexts:[],children:[],attrs:{},getAttribute(k){return this.attrs[k]??null;},
   matches(sel){return sel.split(',').some(s=>s===tag||s.startsWith(tag+'[')&&tag==='input');},
   closest(){return null;},getBoundingClientRect(){return this.box;},
   contains(x){return this===x||this.children.some(c=>c.contains(x));},querySelectorAll(){return this.children;}};
 }
 const body=element('body',rect(0,0,960,540)),docel=element('html',rect(0,0,960,540));
 const heading=element('h1',rect(28,28,904,43)),form=element('form',rect(28,92,904,224));
 const label=element('label',rect(28,92,904,52)),label2=element('label',rect(28,156,904,52));
 const input=element('input',rect(179,92,372,52)),input2=element('input',rect(173,156,372,52));
 const check=element('input',rect(32,222,24,24)),button=element('button',rect(28,265,376,51));
 heading.nodeTexts=[{nodeValue:'Form',parentElement:heading,box:rect(28,28,220,43)}];
 form.nodeTexts=[{nodeValue:'Imię testowe',parentElement:label,box:rect(28,100,140,32)},
  {nodeValue:'Kod testowy',parentElement:label2,box:rect(28,164,138,32)},
  {nodeValue:'A label next to check',parentElement:label2,box:rect(64,220,330,26)}];
 body.parentElement=docel;heading.parentElement=body;form.parentElement=body;
 form.previousElementSibling=heading;form.children=[input,input2,check,button];
 for(const el of [...form.children,label,label2])el.parentElement=form;
 const leftTable=element('table',rect(40,330,310,180)),rightTable=element('table',rect(550,120,330,180));
 leftTable.attrs['aria-label']=rightTable.attrs['aria-label']='Results';
 body.children=[heading,form,leftTable,rightTable];leftTable.parentElement=rightTable.parentElement=body;
 function descendants(root){return root.children.flatMap(el=>[el,...descendants(el)]);}
 let entries=[form],modals=[];
 const document={body,documentElement:docel,activeElement:body,readyState:'complete',visibilityState:'visible',title:'Fixture',querySelectorAll(sel){return sel.startsWith("dialog[open]")?modals:sel.startsWith("form,")?entries:[];},
  elementFromPoint(x,y){return [...descendants(body)].reverse().find(el=>el.box.left<=x&&el.box.right>=x&&el.box.top<=y&&el.box.bottom>=y)||body;},
  createTreeWalker(root,kind){let i=-1;const nodes=kind===4?root.nodeTexts:descendants(root);return {nextNode(){return ++i<nodes.length;},get currentNode(){return nodes[i];}};},
  createRange(){let node;return {selectNodeContents(n){node=n;},getClientRects(){return [node.box];}};}};
 const location={href:'https://example.test/form',protocol:'https:'};
 const window={visualViewport:viewport,scrollX:0,scrollY:0,addEventListener(name,fn){events[name]=fn;}};window.top=window;
 vm.runInNewContext(script,{window,location,document,NodeFilter:{SHOW_TEXT:4,SHOW_ELEMENT:1},innerWidth:960,innerHeight:540,HTMLAnchorElement:class{},HTMLTextAreaElement:class{},HTMLInputElement:class{},HTMLSelectElement:class{},TextEncoder,performance:{now:()=>clock},
  getComputedStyle(el){return {display:'block',visibility:'visible',opacity:'1',position:el.position||'static',overflowX:'visible',overflowY:'visible'};},
  crypto:webcrypto,communicatePort:{onMessage:{addListener(fn){handler=fn;}}},send(data){sent.push(JSON.parse(data));}});
 let n=0;
 function call(args={}){const request_id=String(++n);handler({tvBridgeRequest:{action:'zoom_fit_probe',expected_url:location.href,request_id,...args}});return sent.find(x=>x.tvBridgeReply===request_id).result;}
 return {call,viewport,input,form,rightTable,document,heading,events,openModal(){modals=[element("dialog",rect(450,30,300,180))];},duplicate(){entries=[form,element('form',rect(10,20,800,250))];entries[1].children=[input,button];},expire(){clock=7100;}};
}
test('smart fit unions actual text ranges, controls, checkbox and button, not the 904px blank form/heading',()=>{
 const f=setup(),r=f.call({zoom_target:'form'});
 assert.deepEqual(r.rect,[28,28,551,316]);
 assert.equal(r.viewport.w,768);assert.equal(r.viewport.x,96);
 assert.equal(r.region_kind,'form');assert.equal(Object.hasOwn(r,'text'),false);
 assert.match(r.document_id,/^[a-f0-9]{32}$/);assert.match(r.zoom_token,/^[a-f0-9]{32}$/);
 f.viewport.width=560;f.viewport.height=315;f.viewport.pageLeft=10;f.viewport.pageTop=10;
 f.input.box.right=570;
 const next=f.call({zoom_token:r.zoom_token,expected_document_id:r.document_id});
 assert.deepEqual(next.rect,[28,28,570,316]);assert.equal(next.viewport.w,560);
 assert.equal(f.call({zoom_token:r.zoom_token,expected_document_id:'a'.repeat(32)}).error,'page_changed');
 f.form.isConnected=false;
 assert.equal(f.call({zoom_token:r.zoom_token,expected_document_id:r.document_id}).error,'zoom_region_changed');
});
test('no viewport, fixed form and expired identity are rejected without changing anything',()=>{
 const a=setup();a.viewport.width=0;assert.equal(a.call().error,'visual_viewport_unavailable');
 const b=setup();b.form.position='fixed';assert.equal(b.call().error,'zoom_region_unavailable');
 const c=setup(),r=c.call();c.expire();assert.equal(c.call({zoom_token:r.zoom_token}).error,'zoom_region_changed');
 const d=setup(),r2=d.call();d.events.pagehide();assert.equal(d.call({zoom_token:r2.zoom_token}).error,'zoom_region_changed');
 const e=setup();e.duplicate();assert.equal(e.call().error,'zoom_region_ambiguous');
 const f=setup(),r3=f.call();f.openModal();assert.equal(f.call({zoom_token:r3.zoom_token}).error,'zoom_region_changed');
});

test('exact live region identity distinguishes two same-labelled tables by returned visual layout',()=>{
 const f=setup(),state=f.call({action:'state'});
 const tables=state.layout.nodes.filter(n=>n.kind==='table');
 assert.equal(tables.length,2);
 assert.equal(tables[0].label,tables[1].label);
 const right=tables.reduce((a,b)=>a.rect[0]>b.rect[0]?a:b);
 const args={zoom_target:'region',snapshot_id:state.snapshot_id,region_id:right.id,expected_document_id:state.document_id};
 assert.equal(f.call({...args,snapshot_id:'0'.repeat(32)}).error,'snapshot_expired');
 assert.equal(f.call({...args,region_id:48}).error,'element_not_found');
 const r=f.call(args);
 assert.equal(r.region_kind,'region');
 assert.deepEqual(r.rect,[550,120,880,300]);
 f.rightTable.box.left=540;
 assert.equal(f.call(args).error,'zoom_region_changed');
 f.rightTable.box.left=550;
 const current=f.call(args);
 f.rightTable.isConnected=false;
 assert.equal(f.call({zoom_token:current.zoom_token,expected_document_id:current.document_id}).error,'zoom_region_changed');
});

test('exact actionable element uses its original guarded identity and a newer snapshot invalidates old IDs',()=>{
 const f=setup(),state=f.call({action:'state'});
 const e=state.elements.find(e=>e.tag==='button');
 assert.ok(e);
 const args={zoom_target:'element',snapshot_id:state.snapshot_id,element_id:e.id,expected_document_id:state.document_id};
 assert.equal(f.call(args).region_kind,'element');
 f.call({action:'state'});
 assert.equal(f.call(args).error,'snapshot_expired');
});
