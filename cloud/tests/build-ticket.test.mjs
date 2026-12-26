import test from 'node:test';
import assert from 'node:assert/strict';
import {deriveBuildKey,issueBuildTicket,verifyBuildTicket} from '../lib/build-ticket.mjs';
const key=deriveBuildKey('a'.repeat(40)),now=1797424000;
test('short-lived build ticket is scoped to private build staging, not device commands',()=>{
 const {ticket,expires_in}=issueBuildTicket(key,'build',now);
 assert.equal(expires_in,300);
 for(const op of ['probe','init','chunk','finish'])assert.equal(verifyBuildTicket(key,'Bearer '+ticket,op,now),true);
 for(const op of ['send','list','discard','latest','signing','device-config'])assert.equal(verifyBuildTicket(key,'Bearer '+ticket,op,now),false);
 assert.equal(verifyBuildTicket(key,'Bearer '+ticket,'init',now+300),false);
 assert.equal(verifyBuildTicket(key,'Bearer '+ticket,'init',now-31),false);
 assert.equal(verifyBuildTicket(key,'Bearer '+key,'init',now),false);
 assert.equal(verifyBuildTicket(deriveBuildKey('b'.repeat(40)),'Bearer '+ticket,'init',now),false);
});
test('probe-only ticket refuses mutation outside the disposable probe and rejects tampering',()=>{
 const {ticket}=issueBuildTicket(key,'probe',now);
 assert.equal(verifyBuildTicket(key,'Bearer '+ticket,'probe',now),true);
 for(const op of ['init','chunk','finish'])assert.equal(verifyBuildTicket(key,'Bearer '+ticket,op,now),false);
 assert.equal(verifyBuildTicket(key,'Bearer '+ticket.replace('.probe.','.build.'),'init',now),false);
 assert.equal(verifyBuildTicket(key,'Bearer '+ticket.slice(0,-1)+(ticket.endsWith('0')?'1':'0'),'probe',now),false);
 assert.throws(()=>deriveBuildKey('short'));
});
