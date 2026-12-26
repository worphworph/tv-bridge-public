import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFileSync} from 'node:fs';
import {webcrypto} from 'node:crypto';
import {validateSteps,supportedAction} from '../cloud/lib/actions.mjs';
const source=readFileSync(new URL('../android/BridgeDocument.js',import.meta.url),'utf8');
const origin='https://example.com',url=origin+'/configure';
function fixture({duplicate=false,foreign=false,obscured=false,field='API key',method='post'}={}){
 let listener;const sent=[];
 class Input{
  constructor(){this.type='password';this.tagName='INPUT';this.id='apikey';this.isConnected=true;this._value='';}
  get value(){return this._value;}set value(v){this._value=v;}
  getAttribute(k){return k==='aria-label'?field:k==='name'?'api_key':null;}
  hasAttribute(){return false;}closest(){return null;}matches(){return false;}contains(x){return x===this;}
  getBoundingClientRect(){return {left:10,right:110,top:20,bottom:40,width:100,height:20};}
  dispatchEvent(){}
 }
 const key=new Input(),nodes=[key];
 if(duplicate)nodes.push(new Input());
 const form={action:foreign?'https://other.example/':url,method,elements:nodes};
 for(const n of nodes)n.form=form;
 const location={origin,href:url,protocol:'https:'},window={addEventListener(){}};window.top=window;
 let hit=0;
 const document={body:{},readyState:'complete',visibilityState:'visible',createTreeWalker(){let i=-1;return {nextNode(){return ++i<nodes.length;},get currentNode(){return nodes[i];}};},elementFromPoint(){return obscured?{}:nodes[Math.min(hit++,nodes.length-1)];}};
 vm.runInNewContext(source,{window,location,document,NodeFilter:{SHOW_ELEMENT:1,SHOW_TEXT:4},performance:{now:()=>0},getComputedStyle:()=>({display:'block',visibility:'visible',opacity:'1'}),innerWidth:800,innerHeight:600,HTMLInputElement:Input,HTMLTextAreaElement:class{},HTMLSelectElement:class{},HTMLAnchorElement:class{},Event:class{},crypto:webcrypto,URL,communicatePort:{onMessage:{addListener(fn){listener=fn;}}},send(data){sent.push(JSON.parse(data));}});
 return {key,form,req(action,args={}){hit=0;listener({tvBridgeRequest:{request_id:'r',action,origin,expected_url:url,field,...args}});return sent.at(-1).result;}};
}
test('API key path is single-use and returns no key',()=>{
 const f=fixture(),p=f.req('prepare_api_key');assert.match(p.key_id,/^[a-f0-9]{32}$/);
 assert.deepEqual(f.req('local_api_key',{key_id:p.key_id,secret:'synthetic'}),{filled:true});
 assert.equal(f.key.value,'synthetic');assert.equal(f.req('local_api_key',{key_id:p.key_id,secret:'synthetic'}).error,'api_key_unavailable');
});
test('cross-origin, GET, ambiguity and obscured target rejected',()=>{
 for(const options of [{foreign:true},{method:'get'},{duplicate:true},{obscured:true}]){const f=fixture(options);assert.ok(f.req('prepare_api_key').error);assert.equal(f.key.value,'');}
 const f=fixture(),p=f.req('prepare_api_key');f.form.action='https://other.example/';assert.ok(f.req('local_api_key',{key_id:p.key_id,secret:'synthetic'}).error);
});
test('relay can request protected handoff but cannot supply secret',()=>{
 const step={action:'vault.request_api_key',args:{expected_url:url,field:'API key',entry_id:'a'.repeat(32),revision:1}};
 assert.equal(validateSteps([step]).length,1);assert.equal(supportedAction(step.action,7),false);
 assert.throws(()=>validateSteps([{...step,args:{...step.args,secret:'synthetic'}}]));
 assert.throws(()=>validateSteps([{...step,args:{...step.args,expected_url:url+'?key=x'}}]));
 assert.throws(()=>validateSteps([{action:'page.local_api_key',args:step.args}]));
});
