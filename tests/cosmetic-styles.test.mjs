import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import vm from 'node:vm';
const ctx=vm.createContext({});
vm.runInContext(readFileSync(new URL('../android/BridgeCosmeticStyles.js',import.meta.url),'utf8'),ctx);
test('native sheet reused; no CSS creates no sheet',()=>{
 let created=0;
 class Sheet {constructor(){created++;this.cssRules=[];}replaceSync(css){this.cssRules=[css];}insertRule(css,i){if(css==='INVALID')throw Error();this.cssRules.splice(i,0,css);}}
 const original={site:true};
 const doc={defaultView:{CSSStyleSheet:Sheet},adoptedStyleSheets:[original]};
 const s=ctx.tvBridgeCosmeticStyles(doc);s.add('');s.attach();assert.equal(created,0);
 s.add('.ad{display:none!important}');const sheet=doc.adoptedStyleSheets[1];
 s.add('INVALID\n.banner{display:none!important}\n');
 assert.equal(created,1);assert.equal(sheet.cssRules.length,2);assert.equal(doc.adoptedStyleSheets[0],original);
 doc.adoptedStyleSheets=[original];s.attach();assert.equal(doc.adoptedStyleSheets[1],sheet);
});
test('fallback attaches style once when native sheets unavailable',()=>{
 let appended=0;const parent={appendChild(n){n.parentNode=this;appended++;}};
 const node={setAttribute(){},appendChild(x){this.css=(this.css||'')+x;},contains(){return false;}};
 const doc={defaultView:{},head:parent,createElement(){return node;},createTextNode(s){return s;}};
 const s=ctx.tvBridgeCosmeticStyles(doc);s.add('a{}');s.add('b{}');assert.equal(node.css,'a{}b{}');assert.equal(appended,1);assert.equal(s.owns(node),true);
});
