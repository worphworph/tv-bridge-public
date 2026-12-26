import test from 'node:test';
import assert from 'node:assert/strict';
import {canClaimInMode} from '../cloud/lib/actions.mjs';
test('files-only mode claims only save-only incoming files',()=>{
 assert.equal(canClaimInMode({file:{install:false}},'files_only'),true);
 assert.equal(canClaimInMode({file:{install:true}},'files_only'),false);
 for(const c of [{export:{}},{url:'https://example.com'},{steps:[{action:'page.current'}]},{steps:[{action:'media.pause'}]},{file:{},steps:[{action:'page.current'}]}])
  assert.equal(canClaimInMode(c,'files_only'),false);
 assert.equal(canClaimInMode({file:{}},'normal'),true);
 assert.equal(canClaimInMode({file:{}},'media'),false);
 assert.equal(canClaimInMode({file:{}},'unknown'),false);
});

test('local native modal cannot claim any command or transfer',()=>{
 for(const command of [{file:{install:false}},{steps:[{action:'page.current'}]},{export:{}},{url:'https://example.com'}])
  assert.equal(canClaimInMode(command,'local_blocked'),false);
});
