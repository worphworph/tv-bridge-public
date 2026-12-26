import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import fs from 'node:fs';

const source=fs.readFileSync(new URL('../android/BridgeGeckoScriptlets.js',import.meta.url),'utf8');
function setup(register){
 const handles=[];
 const ctx=vm.createContext({URL,Date,JSON,Promise,setTimeout,clearTimeout,
   browser:{contentScripts:{register:register|| (async options=>{
     const handle={options,removed:false,async unregister(){this.removed=true;}};
     handles.push(handle);return handle;
   })}}});
 vm.runInContext(source+'\nthis.adapter=bridgeScriptlets;',ctx);
 return {adapter:ctx.adapter,handles};
}
test('only normal main frames, exact origin and document start',async()=>{
 const {adapter,handles}=setup();
 const req={url:'https://example.test:8443/path',type:'main_frame'};
 assert.equal(await adapter.prepare({...req,incognito:true},'probe()', 'a'),false);
 assert.equal(await adapter.prepare({...req,type:'sub_frame'},'probe()', 'a'),false);
 assert.equal(await adapter.prepare(req,'probe()', 'a'),true);
 const h=handles[0];
 assert.equal(h.options.matches[0],'https://example.test/*');
 assert.equal(h.options.world,'MAIN');
 assert.equal(h.options.runAt,'document_start');
 assert.equal(h.options.cookieStoreId,'firefox-default');
 assert.ok(h.options.js[0].code.includes('https://example.test:8443'));
 assert.equal(await adapter.prepare(req,'probe()', 'b'),false);
 adapter.remove('a');
 assert.equal(h.removed,true);
});
test('profile reconfiguration revokes pending registration',async()=>{
 let resolve;
 const {adapter}=setup(()=>new Promise(r=>resolve=r));
 const pending=adapter.prepare({url:'https://example.test/',type:'main_frame'},'probe()','a');
 adapter.clear();
 let removed=false;
 resolve({async unregister(){removed=true;}});
 assert.equal(await pending,false);
 assert.equal(removed,true);
});
test('registration timeout does not hold navigation indefinitely',async()=>{
 let resolve;
 const {adapter}=setup(()=>new Promise(r=>resolve=r));
 assert.equal(await adapter.prepare({url:'https://example.test/',type:'main_frame'},'probe()','a'),false);
 let removed=false;
 resolve({async unregister(){removed=true;}});
 await new Promise(r=>setTimeout(r,0));
 assert.equal(removed,true);
});
