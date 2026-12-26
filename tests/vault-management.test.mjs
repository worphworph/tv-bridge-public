import test from 'node:test';
import assert from 'node:assert/strict';
import {validateSteps,supportedAction} from '../cloud/lib/actions.mjs';
const generate={action:'vault.generate',args:{name:'Test',origin:'https://example.com',username:'test'}};
test('vault mutations are standalone, protocol 8 only and cannot carry plaintext secret',()=>{
 for(const step of [generate,{action:'vault.rename',args:{entry_id:'a'.repeat(32),revision:1,name:'Updated'}},{action:'vault.delete',args:{entry_id:'a'.repeat(32),revision:2}}]){
  assert.equal(validateSteps([step]).length,1);assert.equal(supportedAction(step.action,7),false);assert.equal(supportedAction(step.action,8),true);
  assert.throws(()=>validateSteps([step,{action:'page.current'}]));
  assert.throws(()=>validateSteps([{...step,args:{...step.args,secret:'never'}}]));
 }
 for(const origin of ['http://example.com','https://example.com/path','https://example.com/?key=x','https://x@example.com','https://example.com/#x'])
  assert.throws(()=>validateSteps([{...generate,args:{...generate.args,origin}}]));
 assert.throws(()=>validateSteps([{...generate,args:{...generate.args,name:' '}}]));
 assert.throws(()=>validateSteps([{action:'vault.delete',args:{entry_id:'a'.repeat(32)}}]));
});
