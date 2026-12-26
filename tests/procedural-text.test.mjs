import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import vm from 'node:vm';
const ctx=vm.createContext({});
vm.runInContext(readFileSync(new URL('../android/BridgeProceduralText.js',import.meta.url),'utf8'),ctx);
test('only typed internal literal rules decode',()=>{
 const r=ctx.tvBridgeTextRule('\x1f.ad\x1fSponsorowane');
 assert.equal(r.selector,'.ad');assert.equal(r.text,'Sponsorowane');
 assert.equal(ctx.tvBridgeTextRule('.ad:has-text(X)'),null);
 assert.equal(ctx.tvBridgeTextRule('\x1f.ad\x1f'),null);
});
test('case-sensitive text across nodes; over-budget fails open',()=>{
 const doc={createTreeWalker(el){let i=0;return {nextNode:()=>i<el.length?{data:el[i++]}:null}}};
 assert.equal(ctx.tvBridgeTextMatches(doc,['Sponso','rowane'],'Sponsorowane'),true);
 assert.equal(ctx.tvBridgeTextMatches(doc,['sponsorowane'],'Sponsorowane'),false);
 assert.equal(ctx.tvBridgeTextMatches(doc,['Sponsorowane','x'.repeat(8192)],'Sponsorowane'),false);
 assert.equal(ctx.tvBridgeTextMatches(doc,Array(129).fill('x'),'x'),false);
});
