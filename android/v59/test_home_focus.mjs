import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
const text=fs.readFileSync(new URL('./home_focus.js',import.meta.url),'utf8');
let elements=[],scanCount=0,measureCount=0,restored=null;
function el(tag,box,extra={}){
 return Object.assign({tagName:tag,tabIndex:0,disabled:false,type:'',name:'',id:'',isConnected:true,
  getAttribute(k){return this.attrs?.[k]??null;},hasAttribute(k){return k==='href'&&this.tagName==='A';},
  closest(sel){return null;},getBoundingClientRect(){measureCount++;return this.box;},contains(other){return other===this;},
  box:{left:box[0],top:box[1],right:box[2],bottom:box[3]}},extra);
}
const details={open:false};
let blur=0;
let search=el('INPUT',[120,40,500,100],{type:'search',blur(){blur++;document.activeElement=null;}});
let summary=el('SUMMARY',[20,40,100,100],{parentElement:details,closest(sel){return sel==='details'?details:null;}});
let left=el('A',[100,220,230,290]),right=el('A',[330,220,500,290]);
function radio(value){return el('INPUT',[0,0,1,1],{type:'radio',value,checked:false,
 getAttribute(k){return k==='data-tvbridge-pref'?'search-engine':null;}});}
let r1=radio('engine_one'),r2=radio('engine-two');r1.labels=[];r2.labels=[];
function label(box,control){let e=el('LABEL',box,{tabIndex:-1,control,
 closest(sel){if(sel==='details')return details;if(sel==='details[open]')return details.open?details:null;return null;}});
 control.labels.push(e);return e;}
const option1=label([20,110,150,150],r1),option2=label([20,155,150,195],r2);
elements=[summary,search,left,right,r1,r2,option1,option2];
const visible=e=>e.isConnected&&!(e.tagName==='LABEL'&&!details.open);
const document={activeElement:search,querySelectorAll(){scanCount++;return elements;},
 elementFromPoint(x,y){return elements.find(e=>visible(e)&&x>=e.box.left&&x<=e.box.right&&y>=e.box.top&&y<=e.box.bottom)??null;}};
const window={innerWidth:800,innerHeight:500,dispatchEvent(e){if(e.type==='tvbridge:home-search-preference'){
 restored=e.detail;r1.checked=e.detail===r1.value;r2.checked=e.detail===r2.value;}}};
class CustomEvent {constructor(type,o){this.type=type;this.detail=o.detail;}}
const ctx=vm.createContext({window,document,Symbol,WeakMap,Map,CustomEvent,getComputedStyle(e){return {display:visible(e)?'block':'none',visibility:'visible',opacity:1,pointerEvents:'auto'};}});
const run=(action,target=0,pref=null)=>vm.runInContext(text.replace('__ACTION__',String(action)).replace('__TARGET__',String(target)).replace('__HOME_PREF__',JSON.stringify(pref)),ctx);
let snap=run(0,0,'engine-two');
assert.equal(scanCount,1);assert.equal(snap.target.edit,true);assert.equal(snap.restoreAck,true);assert.equal(restored,'engine-two');
const sid=snap.items.find(x=>x.summary).id, lid=snap.items.find(x=>x.link&&x.l===100).id;
// Live explicit target uses one geometry and no full scan, even after CSS/layout movement.
const before=measureCount;
assert.equal(run(5,lid).target.id,lid);assert.equal(scanCount,1);assert.equal(measureCount,before+1);
left.box={left:90,top:220,right:220,bottom:290};
assert.equal(run(5,lid).target.l,90);
left.isConnected=false;assert.equal(run(5,lid),null);assert.equal(scanCount,1);left.isConnected=true;
assert.equal(run(5,sid).target.summary,true);details.open=true;
snap=run(6,sid);assert.equal(snap.target.detailsOpen,true);assert.equal(snap.target.id,snap.items.find(x=>x.detailsOpen&&!x.summary&&x.t===155).id);assert.equal(scanCount,2);
const opt=snap.items.find(x=>x.detailsOpen&&!x.summary&&x.t===110).id;
assert.equal(run(5,opt).prefToken,'engine_one');
// Chromium click handler may run after immediate snapshot: not confirmed until checked.
assert.equal(run(10).prefToken,null);
// Handler prevents default, checks chosen radio, closes details and focuses summary.
r1.checked=true;r2.checked=false;details.open=false;document.activeElement=summary;
snap=run(6,opt);assert.equal(snap.target.id,sid);assert.equal(snap.prefToken,'engine_one');assert.equal(run(10).prefToken,'engine_one');
assert.equal(scanCount,3);
assert.equal(run(5,sid).target.summary,true);details.open=true;snap=run(6,sid);assert.equal(snap.target.id,snap.items.find(x=>x.detailsOpen&&!x.summary&&x.t===110).id);
const opt2=snap.items.find(x=>x.detailsOpen&&!x.summary&&x.t===155).id;
const closed=run(7,opt2);assert.equal(details.open,false);assert.equal(closed.target.id,snap.items.find(x=>x.search).id);assert.equal(r1.checked,true);assert.equal(r2.checked,false);
// Chrome return: same selected tile survives; an owned open details instead closes to search.
snap=run(0,lid);assert.equal(snap.target.id,lid);
details.open=true;snap=run(8,sid);
const menuItem=snap.items.find(x=>x.detailsOpen&&!x.summary&&x.t===110).id;
snap=run(0,menuItem);
assert.equal(details.open,false);assert.equal(snap.target.search,true);
assert.equal(r1.checked,true);assert.equal(r2.checked,false);
// Resize/refresh once, new selected IDs preserve live identity, no click replay.
window.innerWidth=900;snap=run(8,sid);assert.equal(snap.target.id,sid);
// Explicit leaving actual native focus is a narrow blur, no DOM scan.
document.activeElement=search;const searchId=snap.items.find(x=>x.search).id;const scans=scanCount;
run(9,searchId);assert.equal(blur,1);assert.equal(scanCount,scans);
// A renderer losing native hover cannot lose the logical mark. Selection changes
// and clearing the native menu use one explicit node; no new geometry scan.
for (const e of elements) {
 e.setAttribute=(k,v)=>{e.attrs={...e.attrs,[k]:v}};
 e.removeAttribute=k=>{if(e.attrs)delete e.attrs[k]};
}
let styles=[];
document.styleSheets=[{cssRules:[
 {selectorText:'a.tile',style:{cssText:'transition:outline-color .16s ease,transform .16s ease;',getPropertyValue(k){return k==='transition'?'outline-color .16s ease, transform .16s ease':'';}}},
 {selectorText:'a.tile:not(.tvbridge-launching):hover',style:{cssText:'transform:translateY(-2px);',getPropertyValue(k){return k==='transform'?'translateY(-2px)':'';}}},
 {selectorText:'.tile:hover,.search:hover',style:{cssText:'background:red;'}}
]}];
document.createElement=()=>({});
document.head={appendChild(style){styles.push(style);}};
snap=run(0,lid);
const beforePaint=scanCount;
const paint=vm.runInContext("window[Symbol.for('tvbridge.local.home.geometry.v62')].paint",ctx);
paint(lid);
assert.equal(left.attrs['data-tvbridge-home-selected'],'');
assert.match(styles[0].textContent,/\.tile\[data-tvbridge-home-selected\]/);
paint(sid);
assert.equal(left.attrs['data-tvbridge-home-selected'],undefined);
assert.equal(summary.attrs['data-tvbridge-home-selected'],'');
paint(0);
assert.equal(summary.attrs['data-tvbridge-home-selected'],undefined);
paint(sid);
assert.equal(summary.attrs['data-tvbridge-home-selected'],'');
paint(searchId);
assert.equal(search.attrs['data-tvbridge-home-selected'],'');
assert.equal(summary.attrs['data-tvbridge-home-selected'],undefined);
assert.match(styles[0].textContent,/input\[data-tvbridge-home-selected\].*outline:2px solid currentColor!important/);
paint(0);assert.equal(search.attrs['data-tvbridge-home-selected'],undefined);
assert.equal(styles.length,1);
assert.equal(scanCount,beforePaint);

// Regression for the authored Home pill: its query and provider chooser share
// a rounded form. Only actual interactive nodes remain in the geometry map.
const pill=el('FORM',[20,40,500,100],{
 querySelector(sel){return sel==='#query'?search:sel==='summary.engine-compact'?summary:null;},
 contains(other){return [this,summary,search,option1,option2].includes(other);},
 setAttribute(k,v){this.attrs={...this.attrs,[k]:v};},
 removeAttribute(k){if(this.attrs)delete this.attrs[k];}
});
document.getElementById=id=>id==='search'?pill:null;
let chooserBlur=0;
summary.blur=()=>{chooserBlur++;document.activeElement=null;};
const selection='data-tvbridge-home-selected', mode='data-tvbridge-home-search-mode';
document.activeElement=summary; // delayed native focus after provider menu's handler
paint(searchId);
assert.equal(pill.attrs[mode],'field');
assert.equal(pill.attrs[selection],'');
assert.equal(search.attrs[selection],undefined);
assert.equal(summary.attrs[selection],undefined);
assert.equal(chooserBlur,1);
assert.match(styles[0].textContent,/#search\[data-tvbridge-home-search-mode="field"\]\{outline-color:var\(--tvbridge-focus,currentColor\)!important\}/);
assert.match(styles[0].textContent,/#search\[data-tvbridge-home-search-mode\]:not\(\[data-tvbridge-home-search-mode="field"\]\)\{outline-color:transparent!important\}/);
assert.match(styles[0].textContent,/\.engine-compact\{outline-color:transparent!important;background:transparent!important\}/);
assert.match(styles[0].textContent,/#query\{outline:none!important;box-shadow:none!important\}/);
document.activeElement=search;
paint(sid);
assert.equal(pill.attrs[mode],'chooser');
assert.equal(pill.attrs[selection],undefined);
assert.equal(summary.attrs[selection],'');
assert.equal(blur,2);
document.activeElement=summary;
paint(lid);
assert.equal(pill.attrs[mode],'outside');
assert.equal(pill.attrs[selection],undefined);
assert.equal(summary.attrs[selection],undefined);
assert.equal(left.attrs[selection],'');
assert.equal(chooserBlur,2);
paint(searchId);
assert.equal(pill.attrs[mode],'field');
assert.equal(left.attrs[selection],undefined);
assert.equal(scanCount,beforePaint);
paint(0);
assert.equal(pill.attrs[mode],undefined);
assert.equal(pill.attrs[selection],undefined);
// When a provider option is logically selected, the chooser's stale native
// focus must not also highlight; after selecting and closing menu it is valid
// only while the chooser itself remains the logical target.
details.open=true;snap=run(8,sid);
const openOption=snap.items.find(x=>x.detailsOpen&&!x.summary).id;
document.activeElement=summary;
paint(openOption);
assert.equal(pill.attrs[mode],'menu');
assert.equal(summary.attrs[selection],undefined);
assert.equal(chooserBlur,3);
assert.equal(option1.attrs[selection],'');
details.open=false;document.activeElement=summary;
snap=run(6,openOption);paint(snap.target.id);
assert.equal(pill.attrs[mode],'chooser');
assert.equal(option1.attrs[selection],undefined);
paint(searchId);
assert.equal(pill.attrs[mode],'field');
assert.equal(summary.attrs[selection],undefined);
assert.equal(chooserBlur,4);
paint(0);
assert.equal(styles.length,1);
// Re-enter after a genuine editable OK and IME dismissal: the known field's
// native caret is blurred before the fresh geometry scan. The first LEFT
// can then select the original chooser, not leave stale query focus.
paint(searchId);
run(5,searchId);
paint(0);
document.activeElement=search;
const blurBeforeExit=blur;
snap=run(11,0);
assert.equal(blur,blurBeforeExit+1);
assert.equal(snap.target.id,searchId);
assert.equal(snap.items.find(x=>x.summary).id,sid);
paint(sid);
assert.equal(pill.attrs[mode],'chooser');
assert.equal(summary.attrs[selection],'');
assert.equal(pill.attrs[selection],undefined);
assert.match(styles[0].textContent,/#search\{transition:outline-color \.16s ease,box-shadow \.16s ease,transform \.16s ease\}/);
assert.match(styles[0].textContent,/#search\[data-tvbridge-home-search-mode="field"\]\{transform:translateY\(-2px\)\}/);
assert.match(styles[0].textContent,/@media\(prefers-reduced-motion:reduce\)\{#search\{transition:none\}\}/);
paint(0);

// Actual Shield page.state showed the provider shortcut between chooser
// [136,111,43,39] and input [217,119,596,22]. The old width threshold
// let it appear/disappear after the IME; it was then misclassified as a tile.
const go=el('A',[189,115,206.75,146],{
 classList:{contains(name){return name==='search-go';}},
 setAttribute(k,v){this.attrs={...this.attrs,[k]:v};},
 removeAttribute(k){if(this.attrs)delete this.attrs[k];}
});
const originalContains=pill.contains;
pill.contains=function(node){return node===go||originalContains.call(this,node);};
elements.push(go);
summary.box={left:136,top:111,right:179,bottom:150};
search.box={left:217,top:119,right:813,bottom:141};
left.box={left:115,top:202,right:351,bottom:305};
right.box={left:362,top:202,right:598,bottom:305};
for(let cycle=0;cycle<3;cycle++){
 // Cold Home, selection, open actual caret, clear visual, resize, dismiss.
 snap=run(0);paint(snap.target.id);
 assert.equal(snap.target.part,1);assert.equal(pill.attrs[mode],'field');
 assert.equal(snap.items.filter(x=>x.part===2).length,1);
 assert.equal(snap.items.some(x=>x.link&&x.l===189),false);
 run(5,searchId);paint(0);document.activeElement=search;
 window.innerHeight=330;go.box.right=207.25;
 window.innerHeight=540;snap=run(11);
 assert.equal(snap.target.id,searchId);assert.equal(snap.target.part,1);
 assert.equal(snap.items.some(x=>x.link&&x.l===189),false);
 paint(sid);assert.equal(pill.attrs[mode],'chooser');assert.equal(summary.attrs[selection],'');
 assert.match(styles[0].textContent,/engine-compact\[data-tvbridge-home-selected\]\{outline:2px solid var\(--tvbridge-focus,currentColor\)!important;outline-offset:-2px!important\}/);
 paint(searchId);assert.equal(pill.attrs[mode],'field');
 paint(lid);assert.equal(pill.attrs[mode],'outside');assert.equal(summary.attrs[selection],undefined);
 // The exact tile selection must also be the current JS selection.
 snap=run(8);assert.equal(snap.target.id,lid);
 paint(searchId);assert.equal(pill.attrs[mode],'field');
 paint(sid);assert.equal(pill.attrs[mode],'chooser');
 paint(0);go.box.right=206.75;
}
assert.equal(styles.length,1);
console.log('snapshot and live target, no full OK scan, checked preference delayed, restore ack, details Back, resize and blur passed');
