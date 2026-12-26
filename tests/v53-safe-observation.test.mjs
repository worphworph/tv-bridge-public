import fs from 'node:fs';
import vm from 'node:vm';
import assert from 'node:assert/strict';
import test from 'node:test';

const helper=fs.readFileSync(new URL('../android/BridgeSafeObservation.js',import.meta.url),'utf8');
test('approved V53 local DOM helper redacts private text and exposes only bounded metadata',()=>{
 const style={display:'block',visibility:'visible',opacity:'1',backgroundColor:'rgb(12, 20, 30)',color:'rgb(244, 244, 244)',fontSize:'18px',fontWeight:'400',position:'static',width:'100px',height:'20px',marginTop:'0px',paddingTop:'1px',rowGap:'2px'};
 const mk=(tag,text,priv=false)=>({localName:tag,id:'',parentElement:null,childNodes:[{nodeType:3,nodeValue:text}],matches:()=>priv,getAttribute:()=>null});
 const elements=[mk('p','Public & paragraph'),mk('p','bearer secret text'),mk('input','PRIVATE_VALUE',true)];
 const document={body:{},readyState:'complete',styleSheets:[],scripts:[{hasAttribute:()=>true,src:'https://example.org/app.js?secret=never',type:'module',async:true,defer:false}],baseURI:'https://example.org/',fullscreenElement:null,querySelectorAll:()=>[],createTreeWalker:(_,kind)=>{let i=-1,arr=kind===1?elements:elements.map(e=>({parentElement:e,nodeValue:e.childNodes[0].nodeValue}));return {nextNode(){return ++i<arr.length},get currentNode(){return arr[i]}}}};
 const cx=vm.createContext({document,NodeFilter:{SHOW_ELEMENT:1,SHOW_TEXT:2},Node:{TEXT_NODE:3},URL,location:{origin:'https://example.org'},getComputedStyle:()=>style,visible:()=>true,hitState:()=> 'accessible',clean:s=>s.trim(),documentId:'test-id'});
 vm.runInContext(helper+'\nglobalThis.observation={safeDom,safeCapture};',cx);
 const r=cx.observation.safeDom({scope:'document',max_chars:2000,include_css:true,include_scripts:true});
 assert(r.markup.includes('Public &amp; paragraph'));assert(r.markup.includes('[redacted]'));assert(!r.markup.includes('PRIVATE_VALUE'));
 assert.equal(r.css.samples[0].background,'#0C141EFF');assert.equal(r.scripts.external,1);assert.equal(r.scripts.same_origin,1);
 assert(!JSON.stringify(r).includes('app.js'));assert.equal(cx.observation.safeCapture().safe,false);
 assert.equal(cx.observation.safeDom({scope:'document',max_chars:99}).error,'invalid_observation');
 const basic=cx.observation.safeDom({scope:'document',max_chars:2000});
 assert(!Object.hasOwn(basic,'css'));assert(!Object.hasOwn(basic,'scripts'));
});
