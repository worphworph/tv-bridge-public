import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFileSync} from 'node:fs';
import {webcrypto} from 'node:crypto';
import {TextEncoder} from 'node:util';
import {validateSteps,supportedAction,describeExecution} from '../cloud/lib/actions.mjs';
const source=readFileSync(new URL('../android/BridgeDocument.js',import.meta.url),'utf8');
const url='https://example.com/';
function fixture({offscreen=false,duplicate=false,obscured=false,replaceOnScroll=false,alreadyVisible=false,limited=false,sensitive=false,asyncResult=false,obscuredResult=false,summary=false,staticResult=false}={}){
 let listener,clicked=0,scrolls=0,clock=0;
 const sent=[],nodes=[];
 class Anchor {
  constructor(name,top=20){this.innerText=name;this.tagName='A';this.id='';this.href='https://example.com/action';this.top=top;this.isConnected=true;}
  getAttribute(k){return sensitive&&this===target&&k==='aria-label'?'password':null;}
  closest(){return null;}
  matches(s){if(this.tagName==='OUTPUT')return s.includes('output,');if(this.tagName==='SUMMARY')return s.includes('summary');return s.includes('a[href]')||s.includes('button,a,');}
  getBoundingClientRect(){return {width:100,height:20,left:10,right:110,top:this.top,bottom:this.top+20};}
  scrollIntoView(){scrolls++;this.top=20;if(replaceOnScroll){this.isConnected=false;nodes[0]=new Anchor(this.innerText);}}
  contains(el){return this===el;}
  click(){clicked++;if(!asyncResult)showResult();}
 }
 const target=new Anchor('More information',offscreen?900:20);
 if(summary)target.tagName='SUMMARY';
 function showResult(){const item=new Anchor('Result ready',70);if(staticResult)item.tagName='OUTPUT';nodes.push(item);}
 nodes.push(target);
 if(duplicate)nodes.push(new Anchor('More information',900));
 if(alreadyVisible)showResult();
 const location={href:url,protocol:'https:'},window={addEventListener(){}};window.top=window;
 const document={body:{},title:'Example',readyState:'complete',visibilityState:'visible',
  createTreeWalker(){let i=-1;return {nextNode(){return ++i<nodes.length;},get currentNode(){return nodes[i];}};},
  elementFromPoint(_x,y){return obscured?{}:y>=70?(obscuredResult?{}:nodes.find(n=>n.innerText==='Result ready')||target):target;}};
 const context={window,location,document,NodeFilter:{SHOW_TEXT:4,SHOW_ELEMENT:1},performance:{now:()=>limited?(clock+=101):0},
  getComputedStyle(){return {display:'block',visibility:'visible',opacity:'1'};},innerWidth:800,innerHeight:600,
  HTMLAnchorElement:Anchor,HTMLTextAreaElement:class{},HTMLInputElement:class{},HTMLSelectElement:class{},
  crypto:webcrypto,TextEncoder,URL,communicatePort:{onMessage:{addListener(fn){listener=fn;}}},send(data){sent.push(JSON.parse(data));}};
 vm.runInNewContext(source,context);
 return {request(args={}){listener({tvBridgeRequest:{request_id:'test'+sent.length,action:'locate',expected_url:url,label:'More information',operation:'locate',...args}});return sent.at(-1).result;},stats:()=>({clicked,scrolls}),showResult(){showResult();},navigate(){location.href='https://example.com/next';}};
}
test('locate scrolls to exact offscreen target and returns usable fresh snapshot',()=>{
 const f=fixture({offscreen:true}),r=f.request();assert.equal(r.located,true);assert.equal(r.scrolled,true);
 assert.equal(r.elements.length,1);assert.equal(r.elements[0].label,'More information');assert.match(r.snapshot_id,/^[a-f0-9]{32}$/);
 assert.deepEqual(f.stats(),{clicked:0,scrolls:1});
});
test('explicit click scrolls once and observes newly visible control',()=>{
 const f=fixture({offscreen:true}),r=f.request({operation:'click',verify_label:'Result ready'});
 assert.equal(r.observed,true);assert.equal(r.observation,'new_visible_control');assert.deepEqual(f.stats(),{clicked:1,scrolls:1});
});
test('duplicate exact labels reject without any click or scroll',()=>{
 const f=fixture({duplicate:true});assert.equal(f.request({operation:'click'}).error,'ambiguous_element');assert.deepEqual(f.stats(),{clicked:0,scrolls:0});
});
test('replaced element after scroll is rejected without click',()=>{
 const f=fixture({offscreen:true,replaceOnScroll:true});assert.equal(f.request({operation:'click'}).error,'element_changed');assert.equal(f.stats().clicked,0);
});
test('obscured element rejects click',()=>{
 const f=fixture({obscured:true});assert.equal(f.request({operation:'click'}).error,'element_obscured');assert.equal(f.stats().clicked,0);
});
test('existing verification control does not count as observed effect',()=>{
 const f=fixture({alreadyVisible:true}),r=f.request({operation:'click',verify_label:'Result ready'});assert.equal(r.observed,false);assert.equal(f.stats().clicked,1);
});
test('wrong URL, partial scan, missing label and sensitive element reject',()=>{
 assert.equal(fixture().request({expected_url:'https://other.example/'}).error,'page_changed');
 assert.equal(fixture({limited:true}).request().error,'search_limited');
 assert.equal(fixture().request({label:'More'}).error,'element_not_found');
 assert.equal(fixture({sensitive:true}).request({label:'password',operation:'click'}).error,'element_not_found');
});
test('protocol 7 schema validates exact label, standalone operation and verification',()=>{
 const step={action:'page.locate',args:{expected_url:url,label:'More information',operation:'click',tag:'a',verify_label:'Result ready'}};
 assert.equal(supportedAction(step.action,6),false);assert.equal(supportedAction(step.action,7),true);assert.equal(validateSteps([step])[0].action,step.action);
 assert.throws(()=>validateSteps([step,{action:'page.current'}]));
 assert.throws(()=>validateSteps([{...step,args:{...step.args,operation:'locate'}}]));
 assert.throws(()=>validateSteps([{...step,args:{...step.args,label:'   '}}]));
 assert.throws(()=>validateSteps([{...step,args:{...step.args,tag:'script'}}]));
 for(const key of ['expected_url','label','operation']){
  const args={...step.args};delete args[key];assert.throws(()=>validateSteps([{...step,args}]),/missing arg/);
 }
 const schema=validateSteps([{action:'page.locate',args:{expected_url:url,label:'More information',operation:'locate'}}]);assert.equal(schema[0].args.operation,'locate');
 assert.equal(describeExecution({results:[{action:step.action,state:'input_requested',document:{observed:false}}],remaining_steps:0}).effect_verified,false);
});

test('bounded observation verifies delayed accessible result exactly once without repeating click',()=>{
 const f=fixture({asyncResult:true}),r=f.request({operation:'click',verify_label:'Result ready',observe_ms:1200});
 assert.equal(r.observed,false);assert.match(r.observation_id,/^[a-f0-9]{32}$/);
 const probe=()=>f.request({action:'probe_observation',observation_id:r.observation_id});
 assert.equal(probe().status,'pending');f.showResult();
 assert.equal(probe().observed,true);assert.equal(probe().status,'expired');assert.equal(f.stats().clicked,1);
});
test('obscured verification label never proves an effect',()=>{
 const f=fixture({obscuredResult:true}),r=f.request({operation:'click',verify_label:'Result ready',observe_ms:1200});
 assert.equal(r.observed,false);
 assert.equal(f.request({action:'probe_observation',observation_id:r.observation_id}).observed,false);
});
test('observation handle cannot cross document URL or preexisting verification state',()=>{
 const f=fixture({asyncResult:true}),r=f.request({operation:'click',verify_label:'Result ready',observe_ms:1200});
 f.navigate();assert.equal(f.request({action:'probe_observation',expected_url:'https://example.com/next',observation_id:r.observation_id}).status,'expired');
 const pre=fixture({alreadyVisible:true}).request({operation:'click',verify_label:'Result ready',observe_ms:1200});
 assert.equal(pre.observation_id,undefined);assert.equal(pre.observed,false);
});
test('observation interval is bounded and only valid for explicit click',()=>{
 const args={expected_url:url,label:'More information',operation:'click',observe_ms:1200};
 assert.equal(validateSteps([{action:'page.locate',args}])[0].args.observe_ms,1200);
 for(const bad of [{...args,observe_ms:6001},{...args,observe_ms:0},{...args,operation:'locate'}])
  assert.throws(()=>validateSteps([{action:'page.locate',args:bad}]));
 assert.equal(describeExecution({results:[{action:'page.locate',state:'input_requested',observation:{kind:'new_tab_observed',verified:false}}],remaining_steps:0}).effect_verified,false);
});

test('explicit viewport scope ignores offscreen duplicates but never scrolls',()=>{
 const f=fixture({duplicate:true}),r=f.request({operation:'click',scope:'viewport',verify_label:'Result ready'});
 assert.equal(r.observed,true);assert.deepEqual(f.stats(),{clicked:1,scrolls:0});
 const off=fixture({offscreen:true});assert.equal(off.request({scope:'viewport',operation:'click'}).error,'element_not_found');assert.equal(off.stats().clicked,0);
 const stale=fixture();assert.equal(stale.request({expected_document_id:'wrong',operation:'click'}).error,'page_changed');assert.equal(stale.stats().clicked,0);
});

test('details summary has a usable name and visible output verifies an effect',()=>{
 const f=fixture({summary:true,staticResult:true}),r=f.request({tag:'summary',operation:'click',verify_label:'Result ready'});
 assert.equal(r.observed,true);assert.equal(r.observation,'new_visible_text');assert.equal(f.stats().clicked,1);
 const existing=fixture({staticResult:true,alreadyVisible:true});
 assert.equal(existing.request({operation:'click',verify_label:'Result ready'}).observed,false);
});
test('delayed status output is verified without replaying the click',()=>{
 const f=fixture({staticResult:true,asyncResult:true}),r=f.request({operation:'click',verify_label:'Result ready',observe_ms:1200});
 assert.equal(r.observed,false);assert.match(r.observation_id,/^[a-f0-9]{32}$/);
 f.showResult();
 const p=f.request({action:'probe_observation',observation_id:r.observation_id});
 assert.equal(p.observed,true);assert.equal(p.status,'new_visible_text');assert.equal(f.stats().clicked,1);
});
