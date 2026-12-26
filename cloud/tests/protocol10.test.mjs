import test from 'node:test';
import assert from 'node:assert/strict';
import {capabilitiesFor,validateSteps,supportedStep,canClaimInMode} from '../lib/actions.mjs';
const url='https://example.org/';
const handle='a'.repeat(32);
test('protocol 10 capability schema does not leak new options to protocol 9',()=>{
 const old=capabilitiesFor(9), next=capabilitiesFor(10);
 assert.equal(old.some(x=>x.action==='tabs.open_state'),false);
 assert.equal(next.some(x=>x.action==='tabs.open_state'),true);
 const before=old.find(x=>x.action==='page.locate').args;
 const after=next.find(x=>x.action==='page.locate').args;
 assert.ok(before.required.includes('expected_url'));
 assert.equal('document_handle' in before.properties,false);
 assert.equal('return_state' in before.properties,false);
 assert.ok(after.properties.document_handle);
 assert.ok(after.properties.return_state);
 assert.equal(after.oneOf.length,2);
});
test('guarded actions reject both guards and gate handles to protocol 10',()=>{
 const step={action:'page.locate',args:{label:'Continue',operation:'click',document_handle:handle,return_state:'yes'}};
 assert.deepEqual(validateSteps([step]),[step]);
 assert.equal(supportedStep(step,9),false);
 assert.equal(supportedStep(step,10),true);
 assert.throws(()=>validateSteps([{...step,args:{...step.args,expected_url:url}}]));
 assert.throws(()=>validateSteps([{...step,args:{label:'Continue',operation:'click'}}]));
});
test('protected local windows cannot claim navigation or files',()=>{
 for(const command of [{url},{steps:[{action:'page.current'}]},{file:{install:false}},{file:{install:true}},{export:{}}])
  assert.equal(canClaimInMode(command,'local_blocked'),false);
 assert.equal(canClaimInMode({file:{install:false}},'files_only'),true);
});

test('video panel controls require protocol 12 and explicit guarded settings',()=>{
 const status={action:'video.panel',args:{expected_url:url,operation:'status'}};
 const set={action:'video.panel',args:{expected_url:url,operation:'set_global_auto',enabled:'on'}};
 assert.deepEqual(validateSteps([status]),[status]);
 assert.deepEqual(validateSteps([set]),[set]);
 assert.equal(supportedStep(status,11),false);
 assert.equal(supportedStep(status,12),true);
 assert.ok(capabilitiesFor(12).some(x=>x.action==='video.panel'));
 assert.throws(()=>validateSteps([{...set,args:{expected_url:url,operation:'set_global_auto'}}]));
 assert.throws(()=>validateSteps([{...status,args:{...status.args,enabled:'off'}}]));
 assert.throws(()=>validateSteps([status,status]));
 assert.equal(canClaimInMode({steps:[set]},'local_blocked'),false);
});
