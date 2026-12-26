import test from 'node:test';
import assert from 'node:assert/strict';
import {validateSteps,supportedStep,supportedAction,describeExecution} from '../cloud/lib/actions.mjs';
const click={action:'click',label:'Open menu',verify_label:'Choose item',scope:'viewport'};
const step={action:'page.workflow',args:{expected_url:'https://example.com/',items:[click,{action:'click',label:'Choose item',verify_label:'Done'}]}};
test('workflow is bounded, explicit, standalone and protocol gated',()=>{
 assert.equal(validateSteps([step]).length,1);
 assert.equal(supportedAction(step.action,7),false);assert.equal(supportedAction(step.action,8),true);
 assert.throws(()=>validateSteps([step,{action:'page.current'}]));
 for(const items of [[],[click,click,click,click],[{...click,verify_label:'Open menu'}],[{...click,verify_label:' '}],[{...click,action:'submit'}],[{...click,script:'anything'}],[{...click,observe_ms:6001}]])
  assert.throws(()=>validateSteps([{...step,args:{...step.args,items}}]));
 const legacy={action:'page.locate',args:{expected_url:'https://example.com/',label:'A',operation:'click'}};
 assert.equal(supportedStep(legacy,7),true);assert.equal(supportedStep({...legacy,args:{...legacy.args,scope:'viewport'}},7),false);
 assert.equal(supportedStep({...legacy,args:{...legacy.args,scope:'viewport'}},8),true);
});
test('a partial or unverified workflow is never a verified success',()=>{
 const row={action:'page.workflow',state:'input_requested',workflow:{verified:false,remaining_items:1},observation:{verified:false}};
 assert.equal(describeExecution({results:[row],remaining_steps:0}).outcome,'partial');
 assert.equal(describeExecution({results:[row],remaining_steps:0}).effect_verified,false);
 const ok={...row,workflow:{verified:true,remaining_items:0},observation:{verified:true}};
 assert.equal(describeExecution({results:[ok],remaining_steps:0}).effect_verified,true);
});

test('open_state requires source and target, is standalone and gated on protocol 8',()=>{
 const args={expected_url:'https://example.com/',url:'https://example.com/next',timeout_ms:6000};
 const step={action:'page.open_state',args};
 assert.equal(validateSteps([step]).length,1);
 assert.equal(supportedStep(step,7),false);assert.equal(supportedStep(step,8),true);
 assert.throws(()=>validateSteps([step,{action:'page.current'}]));
 assert.throws(()=>validateSteps([{...step,args:{url:args.url}}]));
 assert.throws(()=>validateSteps([{...step,args:{...args,timeout_ms:6001}}]));
 const row={action:step.action,state:'navigation_requested',observation:{verified:false}};
 assert.equal(describeExecution({results:[row],remaining_steps:0}).effect_verified,false);
 assert.equal(describeExecution({results:[row],remaining_steps:0}).outcome,'partial');
});

test('long observation requires protocol 8, legacy limit remains 2s',()=>{const step={action:'page.locate',args:{expected_url:'https://example.com/',label:'Start',operation:'click',observe_ms:6000}};assert.equal(validateSteps([step]).length,1);assert.equal(supportedStep(step,7),false);assert.equal(supportedStep(step,8),true);});
