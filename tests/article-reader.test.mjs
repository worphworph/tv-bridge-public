import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFileSync} from 'node:fs';
import {webcrypto} from 'node:crypto';
const source=readFileSync(new URL('../android/BridgeDocument.js',import.meta.url),'utf8');
function fixture(wiki=true){
 let listener;const sent=[];
 class Element{
  constructor(tag,classes=[],role=null,parent=null){this.tag=tag;this.classes=classes;this.role=role;this.parent=parent;this.isConnected=true;}
  matches(s){return s.split(',').some(x=>x===this.tag||x.startsWith('.')&&this.classes.includes(x.slice(1))||x==="[role='"+this.role+"']");}
  closest(s){return this.matches(s)?this:this.parent?.closest(s)||null;}
  getBoundingClientRect(){return {width:600,height:20,left:0,right:600,top:0,bottom:20};}
 }
 const body=new Element('body'),main=new Element('main',[],null,body),toolbar=new Element('div',['vector-page-toolbar'],null,main);
 const article=new Element('article',[],null,main),parser=new Element('div',['mw-parser-output'],null,article);
 const tab=new Element('li',[],null,toolbar),p=new Element('p',[],null,parser),link=new Element('a',[],null,p),ref=new Element('sup',['reference'],null,p);
 const heading=new Element('h2',[],null,parser),edit=new Element('span',['mw-editsection'],null,heading);
 const nav=new Element('nav',[],null,parser),navli=new Element('li',[],null,nav),ad=new Element('div',['advertisement'],null,parser);
 const adp=new Element('p',[],null,ad),p2=new Element('p',[],null,parser);
 const nodes=[[tab,'Artykuł Dyskusja Czytaj Edytuj'],[p,'Paradoks Fermiego dotyczy istnienia cywilizacji pozaziemskich.'],[link,'Droga Mleczna'],[ref,'[1]'],[heading,'Możliwe rozwiązania'],[edit,'edytuj kod źródłowy'],[navli,'Menu nawigacyjne'],[adp,'Reklama'],[p2,'Kolejny akapit artykułu o gwiazdach i planetach.']].map(([parentElement,nodeValue])=>({parentElement,nodeValue}));
 const window={addEventListener(){}};window.top=window;
 const location={href:wiki?'https://pl.wikipedia.org/wiki/Test':'https://example.org/story',hostname:wiki?'pl.wikipedia.org':'example.org',protocol:'https:'};
 const document={body,documentElement:{lang:'pl'},querySelector(s){return s==='#mw-content-text .mw-parser-output'&&wiki?parser:s==='article'?article:s==='main'?main:null;},
  createTreeWalker(root){const selected=nodes.filter(n=>{for(let e=n.parentElement;e;e=e.parent)if(e===root)return true;return false;});let i=-1;return {nextNode(){return ++i<selected.length;},get currentNode(){return selected[i];}};}};
 class Observer{observe(){}disconnect(){}takeRecords(){return [];}}
 vm.runInNewContext(source,{window,location,document,NodeFilter:{SHOW_TEXT:4},performance:{now:()=>0},
 getComputedStyle:()=>({display:'block',visibility:'visible',opacity:'1'}),crypto:webcrypto,TextEncoder,URL,MutationObserver:Observer,setTimeout:()=>1,clearTimeout(){},communicatePort:{onMessage:{addListener(fn){listener=fn;}}},send(x){sent.push(JSON.parse(x));}});
 return scope=>{listener({tvBridgeRequest:{action:'read',scope,expected_url:location.href,request_id:'r',max_chars:6000}});return sent.at(-1).result;};
}
for(const wiki of [true,false])test((wiki?'Wikipedia':'Generic article')+' excludes navigation, editing, citations and ads but preserves prose links and headings',()=>{
 const r=fixture(wiki)('article');assert.equal(r.scope,'article');
 assert.match(r.text,/Paradoks Fermiego/);assert.match(r.text,/Droga Mleczna/);assert.match(r.text,/Możliwe rozwiązania/);assert.match(r.text,/Kolejny akapit/);
 assert.doesNotMatch(r.text,/Dyskusja|Czytaj|Edytuj|edytuj|Menu nawigacyjne|Reklama|\[1\]/);
});
test('general page read still includes navigation for intentional full-page use',()=>{const r=fixture()('page');assert.match(r.text,/Dyskusja/);assert.match(r.text,/Menu nawigacyjne/);});
