import {test} from 'node:test';
import assert from 'node:assert/strict';
import {actionTool,validateWaitMs,waitForReceipt} from '../lib/actions.mjs';
const q={id:'command-1',state:'queued',expires_in_seconds:30};
function clock(){let time=0;return {now:()=>time,sleep:async ms=>{time+=ms}};}
test('wait parameter is optional, bounded and integral',()=>{
 assert.equal(validateWaitMs(undefined),0);assert.equal(validateWaitMs(8000),8000);
 for(const v of [-1,8001,1.5,'2',null])assert.throws(()=>validateWaitMs(v));
 assert.deepEqual(actionTool.inputSchema.properties.wait_ms,{type:'integer',minimum:0,maximum:8000});
});
test('legacy immediate, offline and terminal never read or sleep',async()=>{
 for(const [initial,wait] of [[q,0],[{state:'busy'},8000],[{id:q.id,state:'completed'},8000],[{id:q.id,state:'unknown'},8000]]){
  assert.equal(await waitForReceipt(initial,wait,async()=>assert.fail('read'),{sleep:async()=>assert.fail('sleep')}),initial);
 }
});
test('wait resolves existing receipt, preserving complete result and id',async()=>{
 const c=clock(),seen=[];const final={id:q.id,state:'completed',result:{results:[]}};
 const got=await waitForReceipt(q,8000,async id=>{seen.push(id);return seen.length===1?{id,state:'claimed'}:final;},c);
 assert.equal(got,final);assert.deepEqual(seen,[q.id,q.id]);assert.equal(c.now(),2500);
});
test('active wait is bounded to four reads; short budget uses one read',async()=>{
 for(const [budget,expected] of [[8000,4],[500,1]]){
  const c=clock();let reads=0;const got=await waitForReceipt(q,budget,async id=>{reads++;return {id,state:'claimed'};},c);
  assert.equal(got.state,'claimed');assert.equal(reads,expected);assert.equal(c.now(),budget);
 }
});
test('read failure after submission returns same known ID, no replay',async()=>{
 const c=clock();let reads=0,errors=0;
 const got=await waitForReceipt(q,8000,async id=>{reads++;if(reads===1)return {id,state:'claimed'};throw Error('storage unavailable');},{...c,onError:()=>errors++});
 assert.deepEqual(got,{id:q.id,state:'claimed',wait_interrupted:true});assert.equal(reads,2);assert.equal(errors,1);
});
test('unknown receipt stops immediately without polling a replacement command',async()=>{
 const c=clock();let reads=0;const got=await waitForReceipt(q,8000,async id=>{reads++;return {id,state:'unknown'};},c);
 assert.equal(got.state,'unknown');assert.equal(reads,1);
});

test('fast receipt observed after first 750ms read without extra reads',async()=>{
 const c=clock();let reads=0;const final={id:q.id,state:'completed'};
 const got=await waitForReceipt(q,8000,async id=>{assert.equal(id,q.id);reads++;return final;},c);
 assert.equal(got,final);assert.equal(reads,1);assert.equal(c.now(),750);
});
