import test from 'node:test';
import assert from 'node:assert/strict';
import {webcrypto} from 'node:crypto';
import {validateSteps,supportedAction} from '../cloud/lib/actions.mjs';
import {vaultImportPage} from '../cloud/lib/vault-import-page.mjs';
test('encrypted import schemas reject raw secrets and unpaired update revisions',()=>{
 const step={action:'vault.prepare_import',args:{name:'Example',origin:'https://example.com',kind:'api_key'}};
 assert.equal(validateSteps([step]).length,1);assert.equal(supportedAction(step.action,7),false);
 assert.throws(()=>validateSteps([{...step,args:{...step.args,secret:'test'}}]));
 assert.throws(()=>validateSteps([{...step,args:{...step.args,entry_id:'a'.repeat(32)}}]));
});
test('client cryptographic format round trips and authenticates plan ID',async()=>{
 const c=webcrypto.subtle,pair=await c.generateKey({name:'RSA-OAEP',modulusLength:2048,publicExponent:new Uint8Array([1,0,1]),hash:'SHA-256'},true,['encrypt','decrypt']);
 const key=await c.generateKey({name:'AES-GCM',length:256},true,['encrypt','decrypt']),raw=await c.exportKey('raw',key),iv=webcrypto.getRandomValues(new Uint8Array(12)),id='a'.repeat(32);
 const wrapped=await c.encrypt({name:'RSA-OAEP'},pair.publicKey,raw);
 const aad=new TextEncoder().encode('tvbridge:vault-import:v1:'+id),secret=new TextEncoder().encode('synthetic-test');
 const cipher=await c.encrypt({name:'AES-GCM',iv,additionalData:aad},key,secret);
 const step={action:'vault.complete_import',args:{import_id:id,wrapped_key:Buffer.from(wrapped).toString('base64'),iv:Buffer.from(iv).toString('base64'),ciphertext:Buffer.from(cipher).toString('base64')}};
 assert.equal(validateSteps([step]).length,1);
 const decoded=await c.decrypt({name:'RSA-OAEP'},pair.privateKey,wrapped);
 const local=await c.importKey('raw',decoded,'AES-GCM',false,['decrypt']);
 assert.equal(new TextDecoder().decode(await c.decrypt({name:'AES-GCM',iv,additionalData:aad},local,cipher)),'synthetic-test');
 await assert.rejects(c.decrypt({name:'AES-GCM',iv,additionalData:new Uint8Array([1])},local,cipher));
});
test('import helper has no network or form destination',async()=>{
 const res=vaultImportPage();assert.match(res.headers.get('Content-Security-Policy'),/connect-src 'none'/);
 assert.match(res.headers.get('Content-Security-Policy'),/form-action 'none'/);
 const html=await res.text();assert.match(html,/RSA-OAEP/);assert.match(html,/AES-GCM/);
 assert.doesNotMatch(html,/<script[^>]*src=/);
});
