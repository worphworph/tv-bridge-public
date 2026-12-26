import test from 'node:test';
import assert from 'node:assert/strict';
import {validateSteps,supportedAction,describeExecution} from '../cloud/lib/actions.mjs';
const expected_url='https://example.com/';
const capture_id='a'.repeat(32);
test('pointer action requires bounded coordinates, exact URL and a one-use capture handle',()=>{
 const args={expected_url,capture_id,x:959,y:539};
 assert.equal(validateSteps([{action:'page.click_point',args}])[0].args.x,959);
 for(const bad of [{...args,x:960},{...args,y:-1},{...args,x:1.2},{...args,capture_id:'invalid'},{...args,capture_id:undefined},{...args,expected_url:undefined}])
   assert.throws(()=>validateSteps([{action:'page.click_point',args:bad}]));
 assert.throws(()=>validateSteps([{action:'page.click_point',args},{action:'page.current'}]));
 assert.equal(supportedAction('page.click_point',6),false);
 assert.equal(supportedAction('page.click_point',7),true);
});
test('site settings are URL bound; weakening protection requires a standalone local confirmation request',()=>{
 assert.throws(()=>validateSteps([{action:'browser.site_settings'}]));
 assert.equal(validateSteps([{action:'browser.site_settings',args:{expected_url}}])[0].action,'browser.site_settings');
 const args={expected_url,policy:'popups',mode:'allow'};
 assert.equal(validateSteps([{action:'browser.request_site_permission',args}])[0].args.policy,'popups');
 for(const bad of [{...args,policy:'tracking'},{...args,policy:'global'},{...args,mode:'temporary'},{...args,confirmed:true},{...args,expected_url:undefined}])
  assert.throws(()=>validateSteps([{action:'browser.request_site_permission',args:bad}]));
 assert.throws(()=>validateSteps([{action:'browser.request_site_permission',args},{action:'page.reload'}]));
 assert.equal(supportedAction('browser.request_site_permission',6),false);
 assert.equal(supportedAction('browser.site_settings',7),true);
 assert.equal(describeExecution({results:[{action:'browser.request_site_permission',state:'input_requested',confirmation:'local_dialog_required'}],remaining_steps:0}).effect_verified,false);
});
