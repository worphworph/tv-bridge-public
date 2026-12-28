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
   matches(sel){return sel.split(',').some(s=>s===tag||s.startsWith(tag+'[')&&tag==='input'||
       s==="[role='figure']"&&this.attrs.role==='figure'||s==="[role='caption']"&&this.attrs.role==='caption'||
       s==='.thumbinner'&&this.attrs.class==='thumbinner'||s==='.thumbcaption'&&this.attrs.class==='thumbcaption');},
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
 let pictures=[];
 function addPicture(caption,alt,top,legacy=false){
   const group=element(legacy?'div':'figure',rect(420,top,340,250));
   if(legacy)group.attrs.class='thumbinner';
   const link=element('a',rect(430,top+10,320,210));
   const img=element('img',rect(430,top+10,320,210));
   img.attrs.alt=alt;img.complete=true;img.naturalWidth=640;
   const cap=element(legacy?'div':'figcaption',rect(420,top+220,340,30));
   if(legacy)cap.attrs.class='thumbcaption';
   cap.textContent=caption;
   const nestedLink=element('a',rect(420,top+220,100,30));cap.children=[nestedLink];nestedLink.parentElement=cap;
   group.children=[link,cap];link.children=[img];
   img.parentElement=link;link.parentElement=cap.parentElement=group;group.parentElement=body;
   group.querySelectorAll=sel=>descendants(group).filter(el=>el.matches(sel));
   body.children.push(group);pictures.push(img);
   return {group,link,img,cap};
 }
 let entries=[form],modals=[];
 const document={body,documentElement:docel,activeElement:body,readyState:'complete',visibilityState:'visible',title:'Fixture',querySelectorAll(sel){return sel.startsWith("dialog[open]")?modals:sel.startsWith("form,")?entries:sel==="img"?pictures:descendants(body).filter(el=>el.matches(sel));},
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
 function addBlock(tag,label,box,role){
  const el=element(tag,box);el.textContent=label;el.attrs['aria-label']=label;
  if(role)el.attrs.role=role;
  el.nodeTexts=[{nodeValue:label,parentElement:el,box:rect(box.left+2,box.top+2,Math.min(100,box.width-4),Math.min(20,box.height-4))}];
  el.parentElement=body;body.children.push(el);return el;
 }
 return {call,viewport,input,form,rightTable,document,heading,events,addPicture,pictures,window,rect,addBlock,openModal(){modals=[element("dialog",rect(450,30,300,180))];},duplicate(){entries=[form,element('form',rect(10,20,800,250))];entries[1].children=[input,button];},expire(){clock=7100;}};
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

test('described offscreen caption resolves actual linked image on a long article, not its caption or link',()=>{
 const f=setup(),d=f.document.documentElement;
 d.scrollHeight=f.document.body.scrollHeight=12000;
 // A bounded long article with many unrelated images and figure captions.
 for(let i=0;i<120;i++)f.addPicture('Unrelated caption '+i,'Unrelated alt '+i,600+i*65);
 const target=f.addPicture('Callanish Stones, erected in the late Neolithic','Standing stones',10200);
 const state=f.call({action:'state'});
 const args={zoom_target:'described',role:'image',expected_document_id:state.document_id,query:'Callanish Stones, erected in the late Neolithic'};
 const hit=f.call(args);
 assert.equal(hit.region_kind,'image');
 assert.deepEqual(hit.rect,[430,10210,750,10420]);
 assert.equal(hit.image_ready,false);
 assert.equal(Object.hasOwn(hit,'query'),false);
 const token={zoom_token:hit.zoom_token,expected_document_id:hit.document_id};
 // Native scroll moves the selected node into view. Geometry changes but
 // the exact image identity survives; lazy content still must load.
 f.viewport.pageTop=10050;f.window.scrollY=10050;
 target.img.box=f.rect(430,160,320,210);target.cap.box=f.rect(420,370,340,30);
 target.img.complete=false;
 assert.equal(f.call(token).image_ready,false);
 target.img.complete=true;
 assert.equal(f.call(token).image_ready,true);
 target.cap.textContent='Different photograph';
 assert.equal(f.call(token).error,'zoom_region_changed');
});
test('alt, legacy caption, ambiguity, stale document, scan bound, fixed and multi-image figure',()=>{
 const f=setup();f.document.documentElement.scrollHeight=f.document.body.scrollHeight=5000;
 const a=f.addPicture('Historical site','Exact alt',700,true);
 const state=f.call({action:'state'}),args={zoom_target:'described',role:'image',expected_document_id:state.document_id};
 assert.equal(f.call({...args,query:'exact ALT'}).region_kind,'image');
 assert.equal(f.call({...args,query:'Historical site'}).region_kind,'image');
 assert.equal(f.call({...args,expected_document_id:'a'.repeat(32),query:'Historical site'}).error,'page_changed');
 assert.equal(f.call({...args,query:'site'}).error,'element_not_found');
 a.group.position='fixed';
 assert.equal(f.call({...args,query:'Historical site'}).error,'zoom_region_unavailable');
 a.group.position='static';
 const b=f.addPicture('Historical site','Other alt',1100);
 assert.equal(f.call({...args,query:'Historical site'}).error,'zoom_region_ambiguous');
 b.cap.textContent='Other site';
 // A shared caption with two substantial images cannot be disambiguated.
 a.group.children.push(b.img);b.img.parentElement=a.group;
 assert.equal(f.call({...args,query:'Historical site'}).error,'zoom_region_ambiguous');
 assert.equal(f.call({...args,query:'Exact alt'}).region_kind,'image');
 for(let i=0;i<512;i++)f.pictures.push(b.img);
 assert.equal(f.call({...args,query:'Exact alt'}).error,'zoom_search_limited');
});

test('one described resolver handles common semantic roles, exact labels and spatial qualifiers',()=>{
 const f=setup();
 const cases=[['header','header'],['footer','footer'],['article','article'],['section','section'],['aside','aside'],
 ['nav','nav'],['main','main'],['heading','h2'],['paragraph','p'],['table','table'],
 ['group','fieldset'],['control','button'],['block','div']];
 let offset=0;
 for(const [role,tag] of cases){
  const label='Unique '+role,box=f.rect(140+offset,220,180,48);
  const el=f.addBlock(tag,label,box);
  const state=f.call({action:'state'}),r=f.call({zoom_target:'described',role,query:label,expected_document_id:state.document_id});
  assert.equal(r.region_kind,'described',role+JSON.stringify(r));
  assert.equal(r.semantic_kind,role);
  assert.equal(Object.hasOwn(r,'query'),false);
  el.isConnected=false;offset++;
 }
 const l=f.addBlock('table','Matching result',f.rect(120,260,220,70));
 const r=f.addBlock('table','Matching result',f.rect(630,260,220,70));
 const state=f.call({action:'state'}),args={zoom_target:'described',role:'table',expected_document_id:state.document_id};
 assert.equal(f.call({...args,query:'Matching result'}).error,'zoom_region_ambiguous');
 // Only the current visible right-side table matches the qualifier.
 assert.deepEqual(f.call({...args,query:'Matching result',position:'right'}).rect,[630,260,850,330]);
 l.isConnected=r.isConnected=false;
 assert.equal(f.call({...args,query:'Matching result',position:'top'}).error,'element_not_found');
});
test('visible sticky navigation is accepted with anchored geometry, offscreen anchored panel is rejected',()=>{
 const f=setup();
 f.viewport.pageLeft=0;f.viewport.pageTop=0;f.viewport.width=960;f.viewport.height=540;f.viewport.scale=1;
 const nav=f.addBlock('nav','Appearance',f.rect(650,24,196,434));
 nav.position='sticky';
 const state=f.call({action:'state'}),args={zoom_target:'described',role:'nav',query:'Appearance',expected_document_id:state.document_id};
 const r=f.call(args);
 assert.equal(r.anchored,true);assert.deepEqual(r.rect,[650,24,846,458]);
 const reg=state.layout.nodes.find(x=>x.kind==='nav'&&x.label==='Appearance');
 assert.ok(reg);
 const exact=f.call({zoom_target:'region',expected_document_id:state.document_id,snapshot_id:state.snapshot_id,region_id:reg.id});
 assert.equal(exact.anchored,true);
 nav.box=f.rect(900,24,196,434);
 assert.equal(f.call(args).error,'zoom_region_unavailable');
});

test('URL-guarded first described probe binds actual document without prior state snapshot',()=>{
 const f=setup();f.document.documentElement.scrollHeight=f.document.body.scrollHeight=5000;
 f.addPicture('Exact caption','Different alt',3000);
 const r=f.call({zoom_target:'described',role:'image',query:'Exact caption'});
 assert.equal(r.region_kind,'image');
 assert.match(r.document_id,/^[a-f0-9]{32}$/);
 assert.equal(f.call({zoom_token:r.zoom_token,expected_document_id:'a'.repeat(32)}).error,'page_changed');
 assert.equal(f.call({zoom_token:r.zoom_token,expected_document_id:r.document_id}).region_kind,'image');
});

test('unique partial words resolve James VI in long Scotland-style caption; exact still outranks partial',()=>{
 const f=setup();f.document.documentElement.scrollHeight=f.document.body.scrollHeight=16000;
 for(let i=0;i<180;i++)f.addPicture('Unrelated historic landmark '+i,'Landmark '+i,500+i*60);
 const king=f.addPicture('James VI, King of Scotland, succeeded to the English and Irish thrones in 1603.','Portrait of a king',12000);
 const args={zoom_target:'described',role:'image'};
 for(const query of ['King of Scotland','James VI','JAMES, VI','king OF SCOTLAND']){
  const r=f.call({...args,query});
  assert.equal(r.region_kind,'image',query+JSON.stringify(r));
  assert.deepEqual(r.rect,[430,12010,750,12220]);
 }
 assert.equal(f.call({...args,query:'King of Scots'}).error,'element_not_found');
 assert.equal(f.call({...args,query:'king'}).error,'element_not_found');
 assert.equal(f.call({...args,query:'James V'}).error,'element_not_found');
 // A live semantic label mutation invalidates the previous selected object even
 // if it would still match the shorter phrase.
 const first=f.call({...args,query:'James VI'});
 king.cap.textContent='James VI, a different caption for this picture';
 assert.equal(f.call({zoom_token:first.zoom_token,expected_document_id:first.document_id}).error,'zoom_region_changed');
 f.addPicture('A different photograph','James VI',13000);
 const exact=f.call({...args,query:'James VI'});
 assert.deepEqual(exact.rect,[430,13010,750,13220]);
});
test('normalizes Polish diacritics/punctuation; ambiguous informative matches return bounded redacted options',()=>{
 const f=setup();f.document.documentElement.scrollHeight=f.document.body.scrollHeight=10000;
 const args={zoom_target:'described',role:'image'};
 const a=f.addPicture('Pomnik Łodzi, widok o zachodzie słońca.','Monument',2000);
 assert.equal(f.call({...args,query:'POMNIK LODZI'}).region_kind,'image');
 for(let i=0;i<7;i++)f.addPicture('Pomnik Łodzi, wariant '+i+' https://private.example/token?key=secret user@example.test +44 1234 567890','Another image '+i,2500+i*400);
 const r=f.call({...args,query:'pomnik lodzi'});
 assert.equal(r.error,'zoom_region_ambiguous');assert.equal(r.candidate_count,8);
 assert.equal(r.candidates.length,5);assert.equal(r.zoom_token,undefined);
 assert.ok(r.candidates.every(c=>c.role==='image'&&c.match==='phrase'&&c.rect.length===4&&typeof c.visible==='boolean'));
 assert.ok(r.candidates.some(c=>c.label.includes('[link]')&&c.label.includes('[email]')));
 assert.ok(r.candidates.every(c=>!c.label.includes('private.example')&&!c.label.includes('user@example.test')&&!c.label.includes('567890')));
 a.cap.textContent='Pomnik Łodzi';
 const exact=f.call({...args,query:'pomnik lodzi'});
 assert.equal(exact.region_kind,'image');assert.deepEqual(exact.rect,[430,2010,750,2220]);
});
test('roles filter ambiguous phrases and allow exact labels on other common targets',()=>{
 const f=setup();
 f.addBlock('nav','James VI in the navigation',f.rect(100,200,220,80));
 f.addBlock('aside','James VI in the side panel',f.rect(600,200,220,80));
 assert.equal(f.call({zoom_target:'described',query:'James VI'}).error,'zoom_region_ambiguous');
 const r=f.call({zoom_target:'described',query:'James VI',role:'aside'});
 assert.equal(r.semantic_kind,'aside');assert.deepEqual(r.rect,[600,200,820,280]);
});
