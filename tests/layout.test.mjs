import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFileSync} from 'node:fs';
import {webcrypto} from 'node:crypto';
import {TextEncoder} from 'node:util';
const source=readFileSync(new URL('../android/BridgeDocument.js',import.meta.url),'utf8');
function fixture(){
 const url='https://example.org/',nodes=[],sent=[];
 let listener;
 class El{
  constructor(tag,name,rect,attrs={},parent=null){this.tagName=tag.toUpperCase();this.innerText=name;this.attrs=attrs;this.rect=rect;this.parentElement=parent;this.children=[];this.isConnected=true;if(parent)parent.children.push(this);nodes.push(this);}
  getAttribute(k){return this.attrs[k]??null;}
  matches(s){return this.tagName==='A'&&(s.includes('a[href]')||s.includes('button,a,'))||this.tagName==='INPUT'&&s.split(',').includes('input');}
  closest(){return null;}
  contains(el){for(let n=el;n;n=n.parentElement)if(n===this)return true;return false;}
  getBoundingClientRect(){const [left,top,width,height]=this.rect;return {left,top,width,height,right:left+width,bottom:top+height};}
 }
 class Anchor extends El{constructor(name,rect,parent){super('a',name,rect,{},parent);this.href=url+name;}}
 class Input extends El{constructor(name,rect,parent){super('input','',rect,{'aria-label':name},parent);this.type='text';this.required=true;this.validity={valid:false};}}
 const body=new El('body','',[0,0,900,700]);
 const carousel=new El('div','',[0,0,900,160],{},body);
 new El('h2','Popular',[0,0,900,20],{},carousel);
 for(let i=0;i<3;i++)new Anchor('Popular '+(i+1),[10+i*220,40,200,80],carousel);
 const main=new El('main','',[0,180,900,400],{},body);
 new El('h1','Main feed',[0,180,900,20],{},main);
 const list=new El('ol','',[0,210,600,200],{},main);
 for(let i=0;i<3;i++){
  const item=new El('li','',[0,210+i*65,600,60],{},list);
  new Anchor('Article '+(i+1),[10,220+i*65,300,20],item);
 }
 const form=new El('form','',[0,450,500,60],{'aria-label':'Registration'},main);
 new Input('Name',[15,460,200,30],form);
 const location={href:url,protocol:'https:'},window={scrollX:0,scrollY:200,addEventListener(){}};window.top=window;
 const document={body,title:'Layout example',readyState:'complete',querySelectorAll(){return [];},createTreeWalker(root,kind){const a=kind===4?[]:nodes.filter(n=>n!==root&&root.contains(n));let i=-1;return {nextNode(){return ++i<a.length;},get currentNode(){return a[i];}};},elementFromPoint(x,y){return nodes.toReversed().find(n=>{const r=n.getBoundingClientRect();return x>=r.left&&x<r.right&&y>=r.top&&y<r.bottom;});}};
 vm.runInNewContext(source,{window,location,document,NodeFilter:{SHOW_TEXT:4,SHOW_ELEMENT:1},performance:{now:()=>0},getComputedStyle:()=>({display:'block',visibility:'visible',opacity:'1'}),innerWidth:900,innerHeight:700,crypto:webcrypto,TextEncoder,URL,HTMLAnchorElement:Anchor,HTMLInputElement:Input,HTMLTextAreaElement:class{},HTMLSelectElement:class{},communicatePort:{onMessage:{addListener(fn){listener=fn;}}},send(data){sent.push(JSON.parse(data));}});
 return ()=>{listener({tvBridgeRequest:{request_id:'layout',action:'state',expected_url:url}});return sent.at(-1).result;};
}
test('layout distinguishes horizontal carousel from vertical main feed and links controls to form and list hierarchy',()=>{
 const r=fixture()(),map=new Map(r.layout.nodes.map(n=>[n.id,n]));
 assert.equal(r.layout.coordinate_space,'viewport_css_pixels');assert.deepEqual(r.layout.scroll,[0,200]);
 const popular=r.elements.filter(e=>e.label.startsWith('Popular')),articles=r.elements.filter(e=>e.label.startsWith('Article'));
 assert.equal(popular.length,3);assert.equal(articles.length,3);
 assert.equal(popular[0].rect[1],popular[2].rect[1]);assert.ok(popular[2].rect[0]>popular[0].rect[0]);
 assert.equal(articles[0].rect[0],articles[2].rect[0]);assert.ok(articles[2].rect[1]>articles[0].rect[1]);
 assert.equal(map.get(popular[2].region_id).label,'Popular');
 const li=map.get(articles[2].region_id);assert.equal(li.kind,'li');assert.equal(map.get(map.get(li.parent).parent).label,'Main feed');
 assert.ok(articles[2].dom_order>articles[1].dom_order);
 const name=r.elements.find(e=>e.label==='Name');assert.equal(map.get(name.region_id).label,'Registration');assert.equal(name.required,true);assert.equal(name.invalid,true);
 assert.ok(r.layout.nodes.some(n=>n.kind==='h1'&&n.label==='Main feed'));assert.equal(r.layout.limited,false);
});
