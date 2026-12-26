import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import vm from 'node:vm';
const src=readFileSync(new URL('../android/BridgeCosmeticStyles.js',import.meta.url),'utf8');
const diagnostic=readFileSync(new URL('../android/BridgeAdDiagnostics.js',import.meta.url),'utf8');
test('one stylesheet survives replacement and visibility transitions',()=>{
  const intervals=new Map(), events={}, reports=[];let id=0;
  class Sheet { cssRules=[];replaceSync(css){this.cssRules=css.trim().split('\n')} insertRule(rule){this.cssRules.push(rule)} }
  const win={CSSStyleSheet:Sheet,setInterval(fn){intervals.set(++id,fn);return id},clearInterval(i){intervals.delete(i)},addEventListener(k,fn){events[k]=fn}};
  const doc={defaultView:win,adoptedStyleSheets:[],hidden:false,addEventListener(k,fn){events[k]=fn}};
  const sink=vm.runInNewContext(src+'\ntvBridgeCosmeticStyles',{})(doc);
  sink.setReport((k,n)=>reports.push([k,n]));
  sink.add('.banner { display: none !important; }');
  assert.equal(doc.adoptedStyleSheets.length,1);assert.equal(intervals.size,1);
  const sheet=doc.adoptedStyleSheets[0];doc.adoptedStyleSheets=[];
  for(const fn of intervals.values())fn();
  assert.equal(doc.adoptedStyleSheets[0],sheet);
  assert.ok(reports.some(([k,n])=>k==='css_reattached'&&n===1));
  doc.hidden=true;events.visibilitychange();assert.equal(intervals.size,0);
  doc.hidden=false;events.visibilitychange();assert.equal(intervals.size,1);
  events.pagehide();assert.equal(intervals.size,0);
  events.pageshow();assert.equal(intervals.size,1);
});
test('diagnostic sampling resumes when the document becomes visible',()=>{
  const tasks=[], reports=[];
  const win={setTimeout(fn){tasks.push(fn);return tasks.length},performance:{now:()=>0},getComputedStyle:()=>({display:'none'})};
  const el={};const doc={defaultView:win,hidden:true,querySelectorAll:()=>[el]};
  const d=vm.runInNewContext(diagnostic+'\ntvBridgeAdDiagnostics',{})(doc,(k,n)=>reports.push([k,n]));
  d.offer('.banner { display: none !important; }');tasks.shift()();
  assert.ok(reports.some(([k])=>k==='css_deferred'));
  doc.hidden=false;tasks.shift()();
  assert.ok(reports.some(([k,n])=>k==='css_sampled'&&n===1));
  assert.ok(reports.some(([k,n])=>k==='css_hidden'&&n===1));
});
