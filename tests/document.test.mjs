import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFileSync} from 'node:fs';
import {TextEncoder} from 'node:util';
import {webcrypto} from 'node:crypto';
const script=readFileSync(new URL('../android/BridgeDocument.js',import.meta.url),'utf8');
function fixture({slowText=false,offscreen=false,longText=false,request={action:"inspect",max_chars:100}}={}){
 let clock=0,listener;const sent=[];
 class Anchor{
  constructor(){this.href='https://example.org/';this.tagName='A';this.innerText='More information';this.id='';this.isConnected=true;}
  getAttribute(){return null;}
  matches(s){return s.includes('a[href]')||s.includes('button,a,');}
  closest(){return null;}
  getBoundingClientRect(){return {width:100,height:20,left:10,right:110,top:offscreen?900:30,bottom:offscreen?920:50};}
 }
 const a=new Anchor(),p={...a,getAttribute:()=>null,closest:()=>null,getBoundingClientRect:()=>({width:100,height:20,left:0,right:100,top:0,bottom:20})};
 const location={href:'https://example.com/',protocol:'https:'};const window={addEventListener(){}};window.top=window;
 const document={title:'Example',body:{},createTreeWalker(_body,kind){const nodes=kind===4?[{parentElement:p,nodeValue:longText?'x'.repeat(500):'Example domain'}]:[a];let i=-1;return {nextNode(){return ++i<nodes.length;},get currentNode(){return nodes[i];}};}};
 const context={window,location,document,NodeFilter:{SHOW_TEXT:4,SHOW_ELEMENT:1},performance:{now:()=>clock},getComputedStyle(el){if(slowText&&el===p)clock+=200;return {display:'block',visibility:'visible',opacity:'1'};},innerWidth:800,innerHeight:600,HTMLAnchorElement:Anchor,HTMLTextAreaElement:class{},HTMLInputElement:class{},crypto:webcrypto,TextEncoder,URL,communicatePort:{onMessage:{addListener(fn){listener=fn;}}},send(data){sent.push(JSON.parse(data));}};
 vm.runInNewContext(script,context);
 listener({tvBridgeRequest:{request_id:'test',expected_url:location.href,...request}});
 return sent.find(x=>x.tvBridgeReply==='test').result;
}
test('slow text extraction does not starve independent element scan',()=>{
 const r=fixture({slowText:true});assert.equal(r.elements.length,1);assert.equal(r.elements[0].href,'https://example.org/');assert.equal(r.element_scan.limited,false);
});
test('offscreen link is explicitly counted but not exposed as clickable',()=>{
 const r=fixture({offscreen:true});assert.equal(r.elements.length,0);assert.equal(r.element_scan.offscreen,1);assert.equal(r.element_scan.scope,'viewport');
});
test('truncating a single text node is reported',()=>{
 const r=fixture({longText:true});assert.equal(r.text.length,100);assert.equal(r.truncated,true);
});

test('copy fragment verifies exact visible text and rejects absent text',()=>{
 const r=fixture({request:{action:'copy_fragment',text:'Example domain',select:false}});
 assert.equal(r.text,'Example domain');assert.equal(r.selected,false);
 const absent=fixture({request:{action:'copy_fragment',text:'not present',select:false}});
 assert.equal(absent.error,'element_not_found');
});
