import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFileSync} from 'node:fs';
import {webcrypto} from 'node:crypto';
import {TextEncoder} from 'node:util';
import {validateSteps,supportedAction,supportedStep} from '../cloud/lib/actions.mjs';
const source=readFileSync(new URL('../android/BridgeDocument.js',import.meta.url),'utf8');
const origin='https://example.com',url=origin+'/configure';
function fixture({duplicate=false,foreign=false,obscured=false,field='API key',method='post',group=false}={}){
 let listener;const sent=[];
 class Input{
  constructor(name=field,top=20){this.type='password';this.tagName='INPUT';this.id='apikey';this.isConnected=true;this._value='';this.name=name;this.top=top;}
  get value(){return this._value;}set value(v){this._value=v;}
  getAttribute(k){return k==='aria-label'?this.name:k==='name'?'api_key':null;}
  hasAttribute(){return false;}closest(){return null;}matches(){return false;}contains(x){return x===this;}
  getBoundingClientRect(){return {left:10,right:110,top:this.top,bottom:this.top+20,width:100,height:20};}
  dispatchEvent(){}
 }
 const key=new Input(group?'TMDB API key':field),nodes=[key];
 if(group)nodes.push(new Input('Trakt API key',80));
 if(duplicate)nodes.push(new Input());
 const form={action:foreign?'https://other.example/':url,method,elements:nodes};
 for(const n of nodes)n.form=form;
 const location={origin,href:url,protocol:'https:'},window={addEventListener(){}};window.top=window;
 let hit=0;
 const document={body:{},title:'Keys',readyState:'complete',visibilityState:'visible',querySelectorAll(){return [];},createTreeWalker(){let i=-1;return {nextNode(){return ++i<nodes.length;},get currentNode(){return nodes[i];}};},elementFromPoint(_x,y){return obscured?{}:group?nodes.find(n=>y>=n.top&&y<n.top+20):nodes[Math.min(hit++,nodes.length-1)];}};
 vm.runInNewContext(source,{window,location,document,NodeFilter:{SHOW_ELEMENT:1,SHOW_TEXT:4},performance:{now:()=>0},getComputedStyle:()=>({display:'block',visibility:'visible',opacity:'1'}),innerWidth:800,innerHeight:600,HTMLInputElement:Input,HTMLTextAreaElement:class{},HTMLSelectElement:class{},HTMLAnchorElement:class{},Event:class{},crypto:webcrypto,TextEncoder,URL,communicatePort:{onMessage:{addListener(fn){listener=fn;}}},send(data){sent.push(JSON.parse(data));}});
 return {key,nodes,form,req(action,args={}){hit=0;listener({tvBridgeRequest:{request_id:'r',action,origin,expected_url:url,field,...args}});return sent.at(-1).result;}};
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

test('protected fields are discovered without values and two different keys fill in one one-use group',()=>{
 const f=fixture({group:true}),fields=['TMDB API key','Trakt API key'];
 const state=f.req('state',{vault:'yes'});
 assert.deepEqual(state.protected_fields.fields.map(x=>x.field),fields);
 assert.ok(state.protected_fields.fields.every(x=>x.kind==='api_key'&&x.empty));
 const p=f.req('prepare_api_keys',{fields});
 assert.equal(p.count,2);
 const items=[{field:fields[0],secret:'synthetic-one'},{field:fields[1],secret:'synthetic-two'}];
 const r=f.req('local_api_keys',{key_id:p.key_id,items});
 assert.deepEqual(r,{filled:true,filled_count:2});
 assert.deepEqual(f.nodes.map(x=>x.value),['synthetic-one','synthetic-two']);
 const after=f.req('state',{vault:'yes'});
 assert.ok(!JSON.stringify(after).includes('synthetic-one')&&!JSON.stringify(after).includes('synthetic-two'));
 assert.equal(f.req('local_api_keys',{key_id:p.key_id,items}).error,'api_key_unavailable');
});
test('group does not write first field if second is changed before dispatch',()=>{
 const f=fixture({group:true}),fields=['TMDB API key','Trakt API key'];
 const p=f.req('prepare_api_keys',{fields});
 f.nodes[1].value='already set';
 const r=f.req('local_api_keys',{key_id:p.key_id,items:fields.map(field=>({field,secret:'synthetic'}))});
 assert.equal(r.error,'api_key_unavailable');assert.equal(f.key.value,'');
});
test('group references and metadata require protocol 19, not raw secrets',()=>{
 const items=['TMDB API key','Trakt API key'].map((field,i)=>({field,entry_id:String(i).repeat(32),revision:1}));
 const step={action:'vault.request_api_key',args:{expected_url:url,items}};
 assert.equal(validateSteps([step]).length,1);
 assert.equal(supportedStep(step,18),false);assert.equal(supportedStep(step,19),true);
 assert.throws(()=>validateSteps([{...step,args:{...step.args,items:[items[0],items[0]]}}]));
 assert.throws(()=>validateSteps([{...step,args:{...step.args,items:[{...items[0],secret:'synthetic'}]}}]));
 assert.throws(()=>validateSteps([{...step,args:{...step.args,entry_id:items[0].entry_id}}]));
 assert.equal(supportedStep({action:'page.state',args:{vault:'yes'}},18),false);
});
