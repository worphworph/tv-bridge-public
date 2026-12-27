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

test('protocol 22 described zoom has a single guarded semantic query and no arbitrary selectors',()=>{
 const action='page.zoom_fit',document_handle='a'.repeat(32),step={action,args:{target:'described',role:'image',document_handle,query:'Callanish Stones, erected in the late Neolithic'}};
 assert.deepEqual(validateSteps([step]),[step]);
 assert.equal(supportedStep(step,21),false);
 assert.equal(supportedStep(step,22),true);
 const old=capabilitiesFor(21).find(x=>x.action===action).args;
 const current=capabilitiesFor(22).find(x=>x.action===action).args;
 assert.equal(old.properties.query,undefined);
 assert.equal(current.oneOf.length,4);
 assert.ok(current.properties.target.enum.includes('described'));
 for(const args of [{...step.args,query:' '},{...step.args,query:'a'.repeat(301)},{...step.args,query:'image\nname'},{...step.args,document_handle:'invalid'}, {...step.args,expected_url:'https://example.test'},{...step.args,selector:'img'}, {...step.args,region_id:1}])
  assert.throws(()=>validateSteps([{action,args}]));
});

test('described spatial targets require a native role and position, query is optional only for this case',()=>{
 const action='page.zoom_fit',document_handle='a'.repeat(32);
 const args={target:'described',document_handle,role:'table',position:'right'};
 assert.equal(validateSteps([{action,args}]).length,1);
 for(const change of [{role:'img[src]'},{position:'diagonal'},{position:undefined},{role:undefined},{target:'region'}])
   assert.throws(()=>validateSteps([{action,args:{...args,...change}}]));
});

test('one-call described zoom uses exact URL as alternative to a handle, but never both',()=>{
 const action='page.zoom_fit',args={target:'described',expected_url:'https://example.test/',role:'image',query:'Caption'};
 assert.deepEqual(validateSteps([{action,args}]),[{action,args}]);
 assert.equal(supportedStep({action,args},21),false);assert.equal(supportedStep({action,args},22),true);
 assert.equal(validateSteps([{action,args:{...args,expected_url:'about:blank#tvbridge-'+'a'.repeat(24)}}]).length,1);
 assert.throws(()=>validateSteps([{action,args:{...args,document_handle:'a'.repeat(32)}}]));
 assert.throws(()=>validateSteps([{action,args:{...args,expected_url:'https://u:p@example.test'}}]));
 assert.throws(()=>validateSteps([{action,args:{...args,expected_url:undefined}}]));
});
