import test from 'node:test';
import assert from 'node:assert/strict';
import {validateSteps,capabilitiesFor,supportedAction,canClaimInMode,validProtocol15Receipt,describeExecution} from '../lib/actions.mjs';

const action='native.filters', id='custom-'+'a'.repeat(32), op='12345678-1234-1234-1234-123456789abc';
const state={action,args:{mode:'state'}};
const change={action,args:{mode:'upsert',expected_generation:8,list_id:id,url:'https://example.org/filter.txt',enabled:false}};
const receipt=(row)=>({results:[{action,...row}],remaining_steps:0,stop_reason:'finished',timing:{native_execution_ms:11}});
test('native filters is a standalone protocol-17 action, blocked in protected modes',()=>{
 assert.equal(supportedAction(action,16),false);
 assert.equal(supportedAction(action,17),true);
 assert.ok(!capabilitiesFor(16).some(x=>x.action===action));
 const cap=capabilitiesFor(17).find(x=>x.action===action);
 assert.ok(cap&&!Object.hasOwn(cap.args.properties,'expected_url'));
 assert.deepEqual(validateSteps([state]),[state]);
 assert.deepEqual(validateSteps([change]),[change]);
 assert.throws(()=>validateSteps([state,change]));
 for(const mode of ['local_blocked','media','files_only'])assert.equal(canClaimInMode({steps:[change]},mode),false);
 assert.equal(canClaimInMode({steps:[change]},'normal'),true);
});
test('explicit generation and enabled required; reject secret/private-like paths and unrelated IDs',()=>{
 for(const args of [
  {mode:'upsert',list_id:id,url:'https://example.org/a',enabled:false},
  {mode:'upsert',expected_generation:8,url:'https://example.org/a'},
  {...change.args,list_id:'easylist'}, {...change.args,url:'https://user:pass@example.org/a'},
  {...change.args,url:'https://example.org/a?token=x'}, {...change.args,url:'https://localhost/a'},
  {...change.args,url:'https://127.0.0.1/a'},{...change.args,url:'https://a.local/a'},
  {mode:'state',enabled:true}
 ])assert.throws(()=>validateSteps([{action,args}]));
});
test('typed receipt cannot leak URLs or claim work finished if only queued',()=>{
 const request=receipt({state:'list_update_requested',operation_id:op,list_id:id,readback:action});
 assert.equal(validProtocol15Receipt(change,request),true);
 assert.equal(describeExecution(request).outcome,'requested');
 assert.equal(describeExecution(request).effect_verified,false);
 const changed=structuredClone(request);changed.results[0].list_id='custom';
 assert.equal(validProtocol15Receipt(change,changed),false);
 const read=receipt({state:'completed',status:{generation:8,loaded:true,updating:false,lists:[{id,enabled:false,active:false}],operation:{id:op,state:'completed',generation:8}}});
 assert.equal(validProtocol15Receipt(state,read),true);
 read.results[0].status.lists[0].url='https://secret.example/';
 assert.equal(validProtocol15Receipt(state,read),false);
});
