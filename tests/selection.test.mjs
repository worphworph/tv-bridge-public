import fs from 'node:fs';
import vm from 'node:vm';
import assert from 'node:assert/strict';
const helper=fs.readFileSync(new URL('../android/BridgeSelection.js',import.meta.url),'utf8');
const rect=(left=10,top=10,right=40,bottom=30)=>({left,top,right,bottom,width:right-left,height:bottom-top});
const document={};const el={nodeType:1,parentElement:null,shadowRoot:null,tagName:'P',getRootNode:()=>document,contains:n=>n===el||n.parentElement===el};
const text={nodeType:3,parentElement:el,nodeValue:'',get length(){return this.nodeValue.length},getRootNode:()=>document};
const icon={nodeType:1,parentElement:el,shadowRoot:null,private:true,tagName:'IMG',getRootNode:()=>document};
const hiddenParent={nodeType:1,parentElement:el,shadowRoot:null,hidden:true,getRootNode:()=>document};
const hidden={nodeType:3,parentElement:hiddenParent,nodeValue:'hidden words',length:12,getRootNode:()=>document};
let selectedText='Actual visible selected text',collapsed=false,clears=0,reverse=false,extra=[],rangeRects=[rect()],hit=el;
function setText(value){selectedText=value;text.nodeValue=value;extra=[];rangeRects=[rect()];hit=el;}
setText(selectedText);
const range={commonAncestorContainer:el,startContainer:text,get endContainer(){return extra.findLast(x=>x.nodeType===3)||text},startOffset:0,get endOffset(){return this.endContainer.length},getClientRects:()=>rangeRects,intersectsNode:n=>!n.outside};
const selection={get isCollapsed(){return collapsed},get focusNode(){return reverse?range.startContainer:range.endContainer},get focusOffset(){return reverse?range.startOffset:range.endOffset},rangeCount:1,getRangeAt:()=>range,toString:()=>selectedText,removeAllRanges(){clears++}};
const nf={SHOW_ELEMENT:1,SHOW_TEXT:4,FILTER_ACCEPT:1,FILTER_REJECT:2,FILTER_SKIP:3};
Object.assign(document,{elementFromPoint:()=>hit,createRange:()=>({caret:false,node:null,setStart(n){this.node=n},setEnd(){},collapse(){this.caret=true},getClientRects(){return this.caret?[{left:reverse?10:40,right:reverse?10:40,top:10,bottom:30,width:0,height:20}]:this.node?.parentElement?.hidden?[]:[rect()]}}),createTreeWalker:(root,flags,filter)=>{let i=0;const nodes=[text,...extra];return {nextNode(){while(i<nodes.length){const n=nodes[i++];if(!filter||filter.acceptNode(n)===nf.FILTER_ACCEPT)return n;}return null;}}}});
const ctx={innerWidth:100,innerHeight:100,window:{getSelection:()=>selection},document,TextEncoder,Node:{ELEMENT_NODE:1,TEXT_NODE:3},NodeFilter:nf,obsPrivate:n=>!!n.private||!!n.hidden,visible:n=>!n.hidden,getComputedStyle:n=>({display:n.hidden?'none':'inline',visibility:'visible',opacity:1,userSelect:'text'}),authMarker:/password|secret/,obsSecretPattern:/https?:\/\/|[A-Za-z0-9_-]{24,}/,documentId:'test-doc'};
const {prepare,read}=vm.runInNewContext(helper+'\n({prepare:selectionPrepareLocal,read:selectionAtLocal})',ctx);
const token='aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee';
const local=(point)=>{assert.equal(prepare({copy_token:token}).state,'armed');return read({...point,copy_token:token})};
assert.equal(read({x:.2,y:.2,copy_token:token}).reason,'gesture_expired');
assert.equal(local({x:.2,y:.2}).text,selectedText);
assert.equal(local({x:.8,y:.8}).state,'outside');
for(const tag of ['H1','H2','H3','LI','P','SPAN']){el.tagName=tag;assert.equal(local({x:.95,y:.2}).text,selectedText);}
reverse=true;assert.equal(local({x:.01,y:.2}).text,selectedText);reverse=false;
ctx.window.visualViewport={width:50,height:50,offsetLeft:10,offsetTop:10};assert.equal(local({x:.3,y:.2}).text,selectedText);delete ctx.window.visualViewport;
assert.equal(local({x:-1,y:.2}).state,'unavailable');collapsed=true;assert.equal(local({x:.2,y:.2}).reason,'no_selection');collapsed=false;
// aria-hidden decorative IMG does not contribute text, therefore cannot discard the whole selection.
extra=[icon];assert.equal(local({x:.2,y:.2}).text,selectedText);
// Hidden text not returned by the actual browser selection is noncontributing.
extra=[hiddenParent,hidden];assert.equal(local({x:.2,y:.2}).text,selectedText);
selectedText+=' hidden words';assert.equal(local({x:.2,y:.2}).reason,'blocked_selection');
setText('visible label');el.private=true;assert.equal(local({x:.2,y:.2}).reason,'blocked_selection');el.private=false;
setText('word '.repeat(1800));assert.equal(local({x:.2,y:.2}).text,selectedText);
setText('word '.repeat(3400));assert.equal(local({x:.2,y:.2}).reason,'too_long');
setText('漢字 '.repeat(4000));assert.equal(local({x:.2,y:.2}).reason,'too_long');
setText('password secret');assert.equal(local({x:.2,y:.2}).reason,'blocked_selection');
setText('https://example.org/path');assert.equal(local({x:.2,y:.2}).text,selectedText);
setText('https://example.org/path?token=abc');assert.equal(local({x:.2,y:.2}).reason,'blocked_selection');
setText('https://user:pass@example.org/path');assert.equal(local({x:.2,y:.2}).reason,'blocked_selection');
setText('a'.repeat(30));assert.equal(local({x:.2,y:.2}).reason,'blocked_selection');
assert.equal(prepare({copy_token:token}).state,'armed');assert.equal(read({x:.2,y:.2,copy_token:'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb'}).state,'unavailable');assert.equal(read({x:.2,y:.2,copy_token:token}).state,'unavailable');assert.ok(clears>0);
console.log('selection contributor/geometry/privacy/bounds unit fixture passed');
