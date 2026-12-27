import test from 'node:test';
import assert from 'node:assert/strict';
import {validateSteps,capabilitiesFor,supportedAction,supportedStep,describeExecution} from '../cloud/lib/actions.mjs';
test('smart zoom requires protocol 20, a guarded page, and a standalone command',()=>{
 const step={action:'page.zoom_fit',args:{expected_url:'https://example.test/form',target:'form'}};
 assert.equal(supportedAction(step.action,19),false);
 assert.equal(supportedStep(step,19),false);
 assert.equal(supportedAction('page.zoom',19),true);
 assert.equal(supportedStep(step,20),true);
 assert.equal(capabilitiesFor(19).some(x=>x.action===step.action),false);
 assert.equal(capabilitiesFor(20).some(x=>x.action===step.action),true);
 assert.equal(validateSteps([step]).length,1);
 const generated={action:step.action,args:{expected_url:'about:blank#tvbridge-'+'a'.repeat(24)}};
 assert.equal(validateSteps([generated]).length,1);
 for(const rows of [[step,{action:'page.current'}],[{action:step.action,args:{target:'form'}}],
  [{action:step.action,args:{expected_url:'https://example.test/',target:'input'}}],
  [{action:step.action,args:{expected_url:'javascript:alert(1)'}}],
  [{action:step.action,args:{expected_url:'https://user:pass@example.test/'}}],
  [{action:step.action,args:{expected_url:'https://example.test/',x:10}}]])assert.throws(()=>validateSteps(rows));
});
test('smart zoom requested but unverified is not reported as full visibility',()=>{
 const incomplete={results:[{action:'page.zoom_fit',state:'zoom_requested',observation:{verified:false,kind:'smart_zoom_fit',fully_visible:false}}],remaining_steps:0};
 assert.equal(describeExecution(incomplete).effect_verified,false);
 const complete={results:[{action:'page.zoom_fit',state:'completed',observation:{verified:true,kind:'smart_zoom_fit',fully_visible:true}}],remaining_steps:0};
 assert.equal(describeExecution(complete).effect_verified,true);
});

test('semantic zoom requires an exact returned document handle, snapshot and one bounded ID on protocol 21',()=>{
 const action='page.zoom_fit',document_handle='a'.repeat(32),snapshot_id='b'.repeat(32);
 const region={action,args:{target:'region',document_handle,snapshot_id,region_id:48}};
 const element={action,args:{target:'element',document_handle,snapshot_id,element_id:24}};
 for(const step of [region,element]){
  assert.deepEqual(validateSteps([step]),[step]);
  assert.equal(supportedStep(step,20),false);
  assert.equal(supportedStep(step,21),true);
 }
 for(const args of [{...region.args,expected_url:'https://example.test/'},{...region.args,element_id:1},
  {...region.args,region_id:49},{...region.args,snapshot_id:'fake'},{...region.args,target:'auto'},
  {target:'region',expected_url:'https://example.test/',snapshot_id,region_id:1},{...region.args,selector:'table'},
  {...region.args,document_handle:undefined},{target:'element',document_handle,snapshot_id,region_id:1}])
  assert.throws(()=>validateSteps([{action,args}]));
 const old=capabilitiesFor(20).find(x=>x.action===action).args;
 const current=capabilitiesFor(21).find(x=>x.action===action).args;
 assert.deepEqual(old.properties.target.enum,['auto','form','main']);
 assert.equal(old.properties.document_handle,undefined);
 assert.deepEqual(current.properties.target.enum,['auto','form','main','region','element']);
 assert.equal(current.oneOf.length,3);
});
