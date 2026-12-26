import test from 'node:test';
import assert from 'node:assert/strict';
import {validateSteps,supportedStep,capabilitiesFor,canClaimInMode,actionTool} from '../cloud/lib/actions.mjs';

const expected_url='https://example.test/';
const steps=[
 {action:'adblock.status',args:{expected_url}},
 {action:'adblock.metrics',args:{expected_url}},
 {action:'adblock.explain',args:{expected_url,request_url:'https://ads.test/ad.js',resource_type:'script',method:'GET'}},
 {action:'adblock.test.begin',args:{expected_url,scope:'normal_profile_session',expected_revision:0,mask:31,duration_seconds:60}},
 {action:'adblock.test.end',args:{expected_url,scope:'normal_profile_session',expected_revision:1,test_id:'01234567-89ab-4def-8123-0123456789ab'}},
 {action:'adblock.configure',args:{expected_url,scope:'normal_profile_site',expected_revision:2,mode:'set',mask:31}}
];
test('protocol 11 exposes all new actions; installed protocol 10 remains unchanged',()=>{
 for(const step of steps){
   assert.deepEqual(validateSteps([step]),[step]);
   assert.equal(supportedStep(step,10),false);
   assert.equal(supportedStep(step,11),true);
   assert.equal(capabilitiesFor(10).some(x=>x.action===step.action),false);
   assert.equal(capabilitiesFor(11).some(x=>x.action===step.action),true);
   assert.ok(actionTool.inputSchema.properties.steps.items.properties.action.enum.includes(step.action));
 }
 assert.ok(capabilitiesFor(10).some(x=>x.action==='browser.site_settings'));
});
test('exact arguments and standalone mutating tests',()=>{
 const invalid=[
  {...steps[0],args:{}},
  {...steps[0],args:{expected_url:'file:///private'}},
  {...steps[2],args:{...steps[2].args,request_url:'https://user:pass@example.test/'}},
  {...steps[2],args:{...steps[2].args,resource_type:'unknown'}},
  {...steps[2],args:{...steps[2].args,script:'alert(1)'}},
  {...steps[3],args:{...steps[3].args,mask:64}},
  {...steps[3],args:{...steps[3].args,duration_seconds:181}},
  {...steps[3],args:{...steps[3].args,scope:'all_profiles'}},
  {...steps[3],args:{...steps[3].args,expected_revision:-1}},
  {...steps[4],args:{...steps[4].args,test_id:'bad'}}
 ];
 for(const step of invalid)assert.throws(()=>validateSteps([step]));
 assert.throws(()=>validateSteps([steps[0],steps[3]]));
 assert.throws(()=>validateSteps([steps[4],steps[1]]));
 assert.equal(validateSteps(steps.slice(0,3)).length,3);
 assert.equal(validateSteps([{...steps[3],args:{...steps[3].args,scope:'normal_profile_site'}}]).length,1);
 assert.throws(()=>validateSteps([{...steps[5],args:{...steps[5].args,mode:'reset'}}]));
 const {mask,...reset}=steps[5].args;
 assert.equal(validateSteps([{action:'adblock.configure',args:{...reset,mode:'reset'}}]).length,1);
 assert.throws(()=>validateSteps([steps[5],steps[0]]));
});
test('protected browser modes refuse diagnostic actions',()=>{
 for(const step of steps){
  for(const mode of ['media','files_only','local_blocked'])
   assert.equal(canClaimInMode({steps:[step]},mode),false);
  assert.equal(canClaimInMode({steps:[step]},'normal'),true);
 }
});

test('list operation schema requires catalog ID and explicit toggle, no arbitrary URL',()=>{
 const step={action:'adblock.lists.change',args:{expected_url,expected_generation:1,mode:'configure',list_id:'ubo-filters',enabled:'on'}};
 assert.deepEqual(validateSteps([step]),[step]);
 assert.equal(supportedStep(step,10),false);
 assert.equal(supportedStep(step,11),true);
 assert.ok(capabilitiesFor(11).some(x=>x.action===step.action));
 for(const args of [
  {...step.args,list_id:'custom'}, {...step.args,list_id:'https://other.test/'},
  {...step.args,enabled:'true'}, {...step.args,source_url:'https://other.test/'},
  {...step.args,mode:'update'}, {...step.args,expected_generation:-1}
 ])assert.throws(()=>validateSteps([{...step,args}]));
 const {enabled,...update}=step.args;
 assert.equal(validateSteps([{...step,args:{...update,mode:'update'}}]).length,1);
 assert.equal(validateSteps([{...step,args:{expected_url,expected_generation:1,mode:'update'}}]).length,1);
 assert.throws(()=>validateSteps([steps[0],step]));
});

test('measurements require bounded time, exact current URL, revisions and UUID',()=>{
 const begin={action:'adblock.measure.begin',args:{expected_url,expected_generation:1,expected_revision:2,duration_seconds:60}};
 const end={action:'adblock.measure.end',args:{expected_url,measurement_id:'01234567-89ab-4def-8123-0123456789ab'}};
 for(const step of [begin,end]){
  assert.deepEqual(validateSteps([step]),[step]);
  assert.equal(supportedStep(step,10),false);
  assert.equal(supportedStep(step,11),true);
  assert.equal(canClaimInMode({steps:[step]},'local_blocked'),false);
  assert.throws(()=>validateSteps([steps[0],step]));
 }
 assert.throws(()=>validateSteps([{...begin,args:{...begin.args,duration_seconds:181}}]));
 assert.throws(()=>validateSteps([{...begin,args:{...begin.args,expected_revision:-1}}]));
 assert.throws(()=>validateSteps([{...end,args:{...end.args,measurement_id:'bad'}}]));
});
