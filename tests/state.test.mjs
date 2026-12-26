import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFileSync} from 'node:fs';
import {webcrypto} from 'node:crypto';
import {TextEncoder} from 'node:util';
import {validateSteps,supportedAction,capabilities} from '../cloud/lib/actions.mjs';
const source=readFileSync(new URL('../android/BridgeDocument.js',import.meta.url),'utf8');
const url='https://example.com/';
function fixture({overlay=true,frames=true,shadow=true,edited=false,sensitiveForm=false,editable=false,modalFirst=false,shadowControl=false}={}){
 let listener,clicked=0,blocked=overlay;
 const sent=[];
 const dialog={isConnected:true,closest(){return null;},contains(el){return el.modal===true;},getBoundingClientRect(){return {left:0,right:200,top:60,bottom:90,width:200,height:30};},getAttribute(k){return k==='role'?'dialog':k==='aria-label'?'Privacy choices':null;}};
 class Anchor{
  constructor(name,top=20,modal=false){this.innerText=name;this.tagName='A';this.id='';this.href=url+'login';this.top=top;this.isConnected=true;this.modal=modal;}
  getAttribute(){return null;}
  closest(s){return this.modal&&s.includes("role='dialog'")?dialog:null;}
  matches(s){return s.includes('a[href]')||s.includes('button,a,');}
  getBoundingClientRect(){return {width:100,height:20,left:10,right:110,top:this.top,bottom:this.top+20};}
  contains(e){return this===e;}
  click(){clicked++;}
 }
 const link=new Anchor('Sign in'),consent=new Anchor('Reject optional',70,true);
 const dummy=tag=>({tagName:tag,isConnected:true,closest(){return null;},matches(){return false;},getBoundingClientRect(){return {left:0,right:300,top:100,bottom:200,width:300,height:100};}});
 class Input {constructor(type,value,defaultValue){this.type=type;this.value=value;this.defaultValue=defaultValue;this.tagName='INPUT';}}
 const shadowButton=new Anchor('Shadow action',110);
 const nestedRoot={children:[shadowButton]};
 const shadowHost={...dummy('DIV'),shadowRoot:nestedRoot};
 nestedRoot.host=shadowHost;
 nestedRoot.elementFromPoint=()=>shadowButton;
 shadowButton.getRootNode=()=>nestedRoot;
 const nodes=[link,consent,...(edited?[new Input('text','changed','original')]:[]),...(sensitiveForm?[new Input('password','','')]:[]),...(editable?[{...dummy('DIV'),isContentEditable:true}]:[]),...(frames?[dummy('IFRAME')]:[]),...(shadow?[shadowHost]:[])];
 const location={href:url,protocol:'https:'},window={addEventListener(){}};window.top=window;
 const document={body:{},title:'Example',readyState:'complete',visibilityState:'visible',
  querySelectorAll(){return modalFirst?[dialog]:[];},
  createTreeWalker(root){const items=root===dialog?[consent]:root===document.body?nodes:root===nestedRoot&&shadowControl?[shadowButton]:[];let i=-1;return {nextNode(){return ++i<items.length;},get currentNode(){return items[i];}};},
  elementFromPoint(_x,y){return y>=100&&shadowControl?shadowHost:y<60?(blocked?consent:link):consent;}};
 const context={window,location,document,NodeFilter:{SHOW_TEXT:4,SHOW_ELEMENT:1},performance:{now:()=>0},
  getComputedStyle(){return {display:'block',visibility:'visible',opacity:'1'};},innerWidth:800,innerHeight:600,
  HTMLAnchorElement:Anchor,HTMLTextAreaElement:class{},HTMLInputElement:Input,HTMLSelectElement:class{},
  crypto:webcrypto,TextEncoder,URL,communicatePort:{onMessage:{addListener(fn){listener=fn;}}},send(data){sent.push(JSON.parse(data));}};
 vm.runInNewContext(source,context);
 return {request(args={}){listener({tvBridgeRequest:{request_id:'test'+sent.length,action:'state',expected_url:url,...args}});return sent.at(-1).result;},block(){blocked=true;},clicks:()=>clicked};
}
test('compact state reports overlay, active dialog and frame hints without page text',()=>{
 const f=fixture(),r=f.request();
 assert.deepEqual(r.elements.map(e=>e.label),['Reject optional']);
 assert.equal(r.element_scan.obscured,1);assert.equal(r.screen_hint,'overlay_possible');
 assert.deepEqual(r.dialogs,[{role:'dialog',label:'Privacy choices'}]);
 assert.equal(r.frame_hints.visible_iframes,1);assert.equal(r.frame_hints.visible_open_shadow_hosts,1);
 assert.equal(r.ready,true);assert.equal(Object.hasOwn(r,'text'),false);
});
test('existing controls hides obscured elements and stale click fails before mutation',()=>{
 const f=fixture({overlay:false}),r=f.request({action:'controls',query:'Sign in'});
 assert.equal(r.elements.length,1);f.block();
 assert.equal(f.request({action:'click',snapshot_id:r.snapshot_id,element_id:1}).error,'element_obscured');assert.equal(f.clicks(),0);
 assert.equal(f.request({action:'controls',query:'Sign in'}).elements.length,0);
});
test('state gives visual inspection hint when requested control is obscured',()=>{
 const r=fixture().request({query:'Sign in'});assert.equal(r.elements.length,0);assert.equal(r.screen_hint,'visual_inspection_needed');
});
test('page.state protocol gate and schema',()=>{
 assert.equal(supportedAction('page.state',6),false);assert.equal(supportedAction('page.state',7),true);
 assert.deepEqual(validateSteps([{action:'page.state'}]),[{action:'page.state',args:{}}]);
 assert.throws(()=>validateSteps([{action:'page.state',args:{query:123}}]));
 assert.ok(capabilities.some(x=>x.action==='page.state'));
});

test('refresh guard detects edited forms and unknown embedded editor without exposing values',()=>{
 const clean=fixture({frames:false,shadow:false}),r=clean.request({action:'reload_guard'});
 assert.equal(r.allowed,true);assert.match(r.document_id,/^[a-f0-9]{32}$/);
 assert.equal(clean.request({action:'ready'}).document_id,r.document_id);
 assert.notEqual(fixture({frames:false,shadow:false}).request({action:'ready'}).document_id,r.document_id);
 for(const [options,reason] of [[{edited:true},'edited_form'],[{sensitiveForm:true},'sensitive_form_present'],[{editable:true},'editable_content_present'],[{frames:true},'embedded_editor_unknown'],[{shadow:true},'embedded_editor_unknown']]){
  const result=fixture({frames:false,shadow:false,...options}).request({action:'reload_guard'});
  assert.deepEqual(result,{allowed:false,reason});
 }
});
test('guarded refresh is standalone URL-bound and time-limited',()=>{
 const args={expected_url:url,timeout_ms:4000,query:'Sign in'};
 assert.equal(validateSteps([{action:'page.reload_state',args}])[0].args.timeout_ms,4000);
 assert.throws(()=>validateSteps([{action:'page.reload_state',args:{timeout_ms:4000}}]));
 assert.throws(()=>validateSteps([{action:'page.reload_state',args:{...args,timeout_ms:5001}}]));
 assert.throws(()=>validateSteps([{action:'page.reload_state',args},{action:'page.current'}]));
 assert.equal(supportedAction('page.reload_state',6),false);assert.equal(supportedAction('page.reload_state',7),true);
});

test('state prioritizes a uniquely visible hit-tested modal without scanning the background',()=>{
 const r=fixture({modalFirst:true}).request();
 assert.equal(r.element_scan.scope,'active_dialog');assert.equal(r.element_scan.scanned,1);
 assert.equal(r.screen_hint,'active_dialog');assert.deepEqual(r.elements.map(e=>e.label),['Reject optional']);
 assert.deepEqual(r.dialogs,[{role:'dialog',label:'Privacy choices'}]);
});

test('open shadow root is traversed once and its control can be located',()=>{
 const f=fixture({shadowControl:true,overlay:false});
 const r=f.request({query:'Shadow action'});
 assert.deepEqual(r.elements.map(e=>e.label),['Shadow action']);
 assert.equal(r.frame_hints.visible_open_shadow_hosts,1);
 const result=f.request({action:'locate',label:'Shadow action',operation:'click',scope:'document'});
 assert.equal(result.state,'input_requested');assert.equal(f.clicks(),1);
});
