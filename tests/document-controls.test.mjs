
import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFileSync} from 'node:fs';
import {TextEncoder} from 'node:util';
import {webcrypto} from 'node:crypto';
const script=readFileSync(new URL('../android/BridgeDocument.js',import.meta.url),'utf8');
function setup({choices=false}={}){
 let listener,mutation;const sent=[];
 class Base{
  constructor(tag,attrs={}){this.tagName=tag;this.attrs=attrs;this.id='';this.isConnected=true;this.disabled=false;}
  getAttribute(k){return this.attrs[k]??null;}
  closest(s){return s.split(',').includes(this.tagName.toLowerCase())||this.parentRole&&s.includes("[role='"+this.parentRole+"']")?this:null;}
  matches(s){return s.split(',').some(x=>x===this.tagName.toLowerCase()||x.startsWith('input[')&&this.tagName==='INPUT'&&x.includes("'"+this.type+"'")||x==="[role='"+this.attrs.role+"']");}
  getBoundingClientRect(){return {width:100,height:20,left:10,right:110,top:30,bottom:50};}
  dispatchEvent(){}
 }
 class Input extends Base{
  constructor(type,attrs={}){super('INPUT',{type,...attrs});this.type=type;this.checked=false;this._value='';}
  get value(){return this._value;}
  set value(v){this._value=v;}
  click(){this.checked=this.type==='radio'?true:!this.checked;}
 }
 class Select extends Base{
  constructor(){super('SELECT',{'aria-label':'Country'});this.multiple=false;this.selectedIndex=0;this.options=['Poland','UK'].map((label,i)=>({label,value:String(i),disabled:false,selected:i===0,closest(){return null;}}));}
 }
 const input=new Input('text',{'aria-label':'Name'}),check=new Input('checkbox',{'aria-label':'Agree'}),radio=new Input('radio'),secret=new Input('text',{autocomplete:'one-time-code'}),select=new Select(),body=new Base('BODY'),article=new Base('ARTICLE'),p=new Base('P');
 const option=new Base('DIV',{role:'option'}),disabledChoice=new Base('DIV',{role:'option','aria-disabled':'true'}),orphan=new Base('DIV',{role:'option'});
 option.innerText='Polish (Poland)';option.parentRole='listbox';option.click=()=>{option.clicked=true;};
 disabledChoice.innerText='Disabled';disabledChoice.parentRole='listbox';
 orphan.innerText='Unrelated';
 const nodes=[{parentElement:p,nodeValue:'a'.repeat(250)},{parentElement:p,nodeValue:'b'.repeat(150)}];
 const location={href:'https://example.com/',protocol:'https:'},window={addEventListener(){}};window.top=window;
 const document={body,title:'Test',readyState:'complete',querySelector(s){return s==='article'?article:null;},createTreeWalker(_root,kind){const arr=kind===4?nodes:[input,check,radio,secret,select,...(choices?[option,disabledChoice,orphan]:[])];let i=-1;return {nextNode(){return ++i<arr.length;},get currentNode(){return arr[i];}};}};
 class Observer{constructor(fn){mutation=fn;}observe(){}disconnect(){}takeRecords(){return [];}}
 vm.runInNewContext(script,{window,location,document,NodeFilter:{SHOW_TEXT:4,SHOW_ELEMENT:1},performance:{now:()=>0},getComputedStyle:()=>({display:'block',visibility:'visible',opacity:'1'}),innerWidth:800,innerHeight:600,HTMLAnchorElement:class{},HTMLTextAreaElement:class{},HTMLInputElement:Input,HTMLSelectElement:Select,crypto:webcrypto,TextEncoder,URL,MutationObserver:Observer,setTimeout:()=>1,clearTimeout(){},Event:class{},communicatePort:{onMessage:{addListener(fn){listener=fn;}}},send(data){sent.push(JSON.parse(data));}});
 let n=0;const call=(action,args={})=>{const request_id=String(++n);listener({tvBridgeRequest:{request_id,action,expected_url:location.href,...args}});return sent.find(x=>x.tvBridgeReply===request_id).result;};
 return {call,input,check,radio,secret,select,option,mutate:()=>mutation()};
}
test('ordinary input and checkbox return immediate observed state; sensitive input omitted',()=>{
 const f=setup();let s=f.call('inspect');assert.equal(s.elements.length,4);
 let e=s.elements.find(x=>x.label==='Name');assert.equal(f.call('fill',{snapshot_id:s.snapshot_id,element_id:e.id,text:'Test'}).observed,true);
 assert.equal(f.input.value,'Test');
 s=f.call('inspect');e=s.elements.find(x=>x.label==='Agree');assert.equal(f.call('check',{snapshot_id:s.snapshot_id,element_id:e.id,checked:'on'}).observed,true);
 assert.equal(f.check.checked,true);
 s=f.call('inspect');e=s.elements.find(x=>x.label==='Agree');assert.equal(f.call('check',{snapshot_id:s.snapshot_id,element_id:e.id,checked:'on'}).observed,true);assert.equal(f.check.checked,true);
});
test('select validates option identity and refuses changed or disabled options',()=>{
 const f=setup();let s=f.call('inspect'),e=s.elements.find(x=>x.select);
 assert.equal(e.options.length,2);assert.equal(Object.hasOwn(e.options[0],'value'),false);
 assert.equal(f.call('select',{snapshot_id:s.snapshot_id,element_id:e.id,option_index:1}).observed,true);
 assert.equal(f.select.selectedIndex,1);
 s=f.call('inspect');e=s.elements.find(x=>x.select);f.select.options[0].value='changed';
 assert.equal(f.call('select',{snapshot_id:s.snapshot_id,element_id:e.id,option_index:0}).error,'element_changed');
 s=f.call('inspect');e=s.elements.find(x=>x.select);f.select.options[0].disabled=true;
 assert.equal(f.call('select',{snapshot_id:s.snapshot_id,element_id:e.id,option_index:0}).error,'element_changed');
});
test('article continuation does not skip text and rejects a changed document',()=>{
 const f=setup();let r=f.call('read',{scope:'article',max_chars:100}),text=r.text;
 assert.equal(r.scope,'article');
 for(let i=0;r.has_more&&i<10;i++){r=f.call('read',{cursor:r.cursor,max_chars:100});text+=r.text;}
 assert.equal(text,'a'.repeat(250)+'\n'+'b'.repeat(150));assert.equal(r.has_more,false);
 r=f.call('read',{max_chars:100});f.mutate();assert.equal(f.call('read',{cursor:r.cursor,max_chars:100}).error,'cursor_expired');
 assert.equal(f.call('ready').ready,true);
});

test('custom listbox exposes only actionable choices and clicks by guarded reference',()=>{
 const f=setup({choices:true});const s=f.call('inspect');
 const option=s.elements.find(e=>e.label==='Polish (Poland)');assert.ok(option?.click);
 assert.equal(s.elements.some(e=>['Disabled','Unrelated'].includes(e.label)),false);
 assert.equal(f.call('click',{snapshot_id:s.snapshot_id,element_id:option.id}).state,'input_requested');
 assert.equal(f.option.clicked,true);
});

test('controls discovery skips page text and filters matching labels',()=>{
 const f=setup();const s=f.call('controls',{query:'name'});
 assert.equal(Object.hasOwn(s,'text'),false);assert.equal(s.elements.length,1);assert.equal(s.elements[0].label,'Name');
});
test('grouped form fills independent fields in a single snapshot, then consumes it',()=>{
 const f=setup();const s=f.call('controls'),input=s.elements.find(e=>e.label==='Name'),check=s.elements.find(e=>e.label==='Agree'),select=s.elements.find(e=>e.select);
 const items=[{action:'fill',element_id:input.id,text:'Witaj'},{action:'check',element_id:check.id,checked:'on'},{action:'select',element_id:select.id,option_index:1}];
 const r=f.call('form',{snapshot_id:s.snapshot_id,items});
 assert.equal(r.observed,true);assert.equal(r.remaining_items,0);assert.equal(r.results.length,3);
 assert.equal(f.input.value,'Witaj');assert.equal(f.check.checked,true);assert.equal(f.select.selectedIndex,1);
 assert.equal(f.call('form',{snapshot_id:s.snapshot_id,items}).error,'snapshot_expired');
});
test('grouped form refuses duplicate targets and unsupported clicks before mutation',()=>{
 const f=setup();let s=f.call('controls'),id=s.elements.find(e=>e.fill).id;
 const fill={action:'fill',element_id:id,text:'test'};
 assert.equal(f.call('form',{snapshot_id:s.snapshot_id,items:[fill,fill]}).error,'element_not_supported');assert.equal(f.input.value,'');
 s=f.call('controls');assert.equal(f.call('form',{snapshot_id:s.snapshot_id,items:[fill,{action:'click',element_id:2}]}).error,'element_not_supported');assert.equal(f.input.value,'');
});
test('grouped form stops on a rerendered target and reports remaining items',()=>{
 const f=setup();const s=f.call('controls'),input=s.elements.find(e=>e.fill),check=s.elements.find(e=>e.label==='Agree'),select=s.elements.find(e=>e.select);
 f.input.dispatchEvent=()=>{f.check.isConnected=false;};
 const r=f.call('form',{snapshot_id:s.snapshot_id,items:[{action:'fill',element_id:input.id,text:'test'},{action:'check',element_id:check.id,checked:'on'},{action:'select',element_id:select.id,option_index:1}]});
 assert.equal(r.observed,false);assert.equal(r.results[1].error,'element_changed');assert.equal(r.remaining_items,1);assert.equal(f.select.selectedIndex,0);
});
test('grouped form rechecks earlier values after later event handlers',()=>{
 const f=setup();const s=f.call('controls'),input=s.elements.find(e=>e.fill),select=s.elements.find(e=>e.select);
 f.select.dispatchEvent=()=>{f.input.value='changed';};
 const r=f.call('form',{snapshot_id:s.snapshot_id,items:[{action:'fill',element_id:input.id,text:'test'},{action:'select',element_id:select.id,option_index:1}]});
 assert.equal(r.observed,false);assert.equal(r.remaining_items,0);
});

test('snippet fill shares snapshot guards but supports longer text',()=>{
 const f=setup();let s=f.call('controls'),e=s.elements.find(e=>e.fill),text='Łąka — '.repeat(200);
 assert.equal(f.call('fill',{snapshot_id:s.snapshot_id,element_id:e.id,text}).error,'element_not_supported');
 s=f.call('controls');e=s.elements.find(e=>e.fill);
 assert.equal(f.call('fill_snippet',{snapshot_id:s.snapshot_id,element_id:e.id,text}).observed,true);
 assert.equal(f.input.value,text);
 s=f.call('controls');e=s.elements.find(e=>e.fill);f.input.attrs.autocomplete='one-time-code';
 assert.equal(f.call('fill_snippet',{snapshot_id:s.snapshot_id,element_id:e.id,text:'bad'}).error,'element_changed');
});

test('API key placeholders and linked labels remain excluded from ordinary controls',()=>{
 const f=setup();f.input.attrs.placeholder='API key';
 assert.equal(f.call('controls').elements.some(e=>e.label==='Name'),false);
 delete f.input.attrs.placeholder;f.input.labels=[{textContent:'API-Key'}];
 assert.equal(f.call('controls').elements.some(e=>e.label==='Name'),false);
});

test('grouped locally resolved snippets share ordinary field guards and verify exact long text',()=>{
 const f=setup(),s=f.call('controls'),id=s.elements.find(e=>e.fill).id,text='Łąka — '.repeat(200);
 const r=f.call('form',{snapshot_id:s.snapshot_id,items:[{action:'fill_snippet',element_id:id,text}]});
 assert.equal(r.observed,true);assert.equal(f.input.value,text);assert.equal(JSON.stringify(r).includes(text),false);
});
