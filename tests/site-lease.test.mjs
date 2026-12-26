import test from 'node:test';
import assert from 'node:assert/strict';
import {validateSteps,supportedAction} from '../cloud/lib/actions.mjs';
test('temporary permission is explicit, local-request only, bounded and protocol 8',()=>{
 const args={expected_url:'https://example.com/',policy:'popups',mode:'allow',duration_seconds:300};
 const step={action:'browser.request_temporary_permission',args};
 assert.equal(validateSteps([step]).length,1);assert.equal(supportedAction(step.action,7),false);assert.equal(supportedAction(step.action,8),true);
 assert.throws(()=>validateSteps([step,{action:'page.current'}]));
 for(const a of [{...args,duration_seconds:901},{...args,duration_seconds:0},{...args,mode:'revoke'},{...args,policy:'tracking'},{...args,approved:true}])assert.throws(()=>validateSteps([{...step,args:a}]));
 assert.equal(validateSteps([{...step,args:{expected_url:args.expected_url,policy:'adblock',mode:'revoke'}}]).length,1);
});
