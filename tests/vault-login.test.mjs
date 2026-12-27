import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFileSync} from 'node:fs';
import {webcrypto} from 'node:crypto';
import {validateSteps,supportedAction} from '../cloud/lib/actions.mjs';
const source=readFileSync(new URL('../android/BridgeDocument.js',import.meta.url),'utf8');
const origin='https://example.com',url=origin+'/login';
function fixture({crossOrigin=false,method='post',extra=false,newPassword=false,obscured=false,override=false}={}){
 let listener,submits=0;
 const sent=[],nodes=[];
 class Input{
  constructor(type,top,attrs={}){this.type=type;this.top=top;this.attrs=attrs;this.tagName='INPUT';this.id='';this.isConnected=true;this._value='';}
  get value(){return this._value;}set value(v){this._value=v;}
  getAttribute(k){return this.attrs[k]??null;}hasAttribute(k){return k in this.attrs;}
  closest(){return null;}matches(){return false;}contains(el){return el===this;}
  getBoundingClientRect(){return {width:100,height:20,left:10,right:110,top:this.top,bottom:this.top+20};}
  dispatchEvent(){}click(){submits++;}
 }
 const user=new Input('email',20,{autocomplete:'username'}),pass=new Input('password',60,{autocomplete:newPassword?'new-password':'current-password'});
 const form={action:crossOrigin?'https://other.example/login':url,method,elements:[user,pass]};
 user.form=pass.form=form;nodes.push(user,pass);
 if(extra){const p=new Input('password',90,newPassword?{autocomplete:'new-password'}:{});p.form=form;nodes.push(p);form.elements.push(p);}
 if(override)form.elements.push(new Input('submit',100,{formaction:'https://other.example/login'}));
 const location={href:url,origin,protocol:'https:'},window={addEventListener(){}};window.top=window;
 const document={body:{},readyState:'complete',visibilityState:'visible',
  createTreeWalker(){let i=-1;return {nextNode(){return ++i<nodes.length;},get currentNode(){return nodes[i];}};},
  elementFromPoint(x,y){return obscured?{}:nodes.find(e=>y>=e.top&&y<e.top+20);}};
 vm.runInNewContext(source,{window,location,document,NodeFilter:{SHOW_ELEMENT:1,SHOW_TEXT:4},performance:{now:()=>0},
  getComputedStyle:()=>({display:'block',visibility:'visible',opacity:'1'}),innerWidth:800,innerHeight:600,
  HTMLInputElement:Input,HTMLTextAreaElement:class{},HTMLSelectElement:class{},HTMLAnchorElement:class{},Event:class{},
  crypto:webcrypto,URL,communicatePort:{onMessage:{addListener(fn){listener=fn;}}},send(data){sent.push(JSON.parse(data));}});
 return {req(action,args={}){listener({tvBridgeRequest:{request_id:'r'+sent.length,action,expected_url:location.href,origin,...args}});return sent.at(-1).result;},user,pass,form,nodes,submits:()=>submits,navigate(){location.href=origin+'/different';}};
}
test('local login uses a single-use document-bound plan and never echoes or submits credentials',()=>{
 const f=fixture(),p=f.req('prepare_login',{has_username:true});
 assert.match(p.login_id,/^[a-f0-9]{32}$/);
 const args={login_id:p.login_id,username:'dummy@example.com',password:'synthetic-password'};
 assert.deepEqual(f.req('local_login',args),{filled:true});
 assert.equal(f.user.value,args.username);assert.equal(f.pass.value,args.password);assert.equal(f.submits(),0);
 assert.equal(f.req('local_login',args).error,'login_unavailable');
});
test('login form guard refuses cross-origin action, GET, ambiguous, new password, overlay and submit override',()=>{
 for(const opts of [{crossOrigin:true},{method:'get'},{extra:true},{newPassword:true},{obscured:true},{override:true}]){
  const f=fixture(opts),p=f.req('prepare_login',{has_username:true});
  assert.ok(p.error);assert.equal(f.pass.value,'');assert.equal(f.submits(),0);
 }
});
test('changed destination or document invalidates approved plan without password fill',()=>{
 for(const change of [f=>f.navigate(),f=>f.form.action='https://other.example/login']){
  const f=fixture(),p=f.req('prepare_login',{has_username:true});change(f);
  assert.ok(f.req('local_login',{login_id:p.login_id,username:'dummy',password:'synthetic'}).error);
  assert.equal(f.pass.value,'');
 }
});
test('relay may request approval but cannot transmit login secrets or approve itself',()=>{
 const args={expected_url:url,entry_id:'a'.repeat(32),revision:1};
 assert.equal(validateSteps([{action:'vault.request_login',args}])[0].action,'vault.request_login');
 for(const extra of [{password:'synthetic'},{username:'dummy'},{confirmed:true},{entry_id:'bad'},{revision:0}])
  assert.throws(()=>validateSteps([{action:'vault.request_login',args:{...args,...extra}}]));
 assert.throws(()=>validateSteps([{action:'vault.request_login',args},{action:'page.current'}]));
 assert.throws(()=>validateSteps([{action:'page.local_login',args}]));
 assert.equal(supportedAction('vault.request_login',6),false);assert.equal(supportedAction('vault.request_login',7),true);
});

test('explicit registration mode fills two new-password fields, never submits',()=>{
 const f=fixture({newPassword:true,extra:true}),p=f.req('prepare_login',{has_username:true,mode:'register'});
 assert.equal(p.password_fields,2);
 const r=f.req('local_login',{login_id:p.login_id,mode:'register',username:'dummy@example.com',password:'synthetic'});
 assert.equal(r.filled,true);assert.equal(f.nodes[1].value,'synthetic');assert.equal(f.nodes[2].value,'synthetic');assert.equal(f.submits(),0);
 assert.equal(fixture().req('prepare_login',{has_username:true,mode:'register'}).error,'login_unavailable');
});
