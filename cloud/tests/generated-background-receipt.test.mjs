import test from 'node:test';
import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
import {validProtocol15Receipt,describeExecution} from '../lib/actions.mjs';

const html='<div>neutral</div>';
const rev='a'.repeat(64);
const step={action:'generated.replace',args:{target:'home',expected_revision:rev,html,title:'Preview'}};
const generated={target:'current',revision:'b'.repeat(64),source_sha256:createHash('sha256').update(html).digest('hex'),
 size:Buffer.byteLength(html),title:'Preview',previous_revision:rev,state:'navigation_requested'};
const page={id:'17',url:'about:blank#tvbridge-'+'c'.repeat(24),title:'Preview',loading:true};
const legacy={results:[{action:'generated.replace',state:'navigation_requested',generated,page}],remaining_steps:0,stop_reason:'action_boundary'};
const background=structuredClone(legacy);
Object.assign(background.results[0],{state:'completed',background:true,selected_unchanged:true});
Object.assign(background.results[0].generated,{target:'preview',state:'preview_created'});
Object.assign(background.results[0].page,{loading:false,lazy:true});
background.stop_reason='finished';

test('legacy foreground and exact lazy background receipt both accepted',()=>{
 assert.equal(validProtocol15Receipt(step,legacy),true);
 assert.equal(validProtocol15Receipt(step,background),true);
 assert.equal(describeExecution(background).outcome,'completed');
 assert.equal(describeExecution(background).effect_verified,false);
});
test('reject forged/incomplete/background or stale revision/HTML receipts',()=>{
 const mutations=[
  r=>r.results[0].selected_unchanged=false,
  r=>delete r.results[0].selected_unchanged,
  r=>r.results[0].page.id='0',
  r=>r.results[0].page.id='-5',
  r=>r.results[0].page.loading=true,
  r=>r.results[0].page.lazy=false,
  r=>r.results[0].generated.target='current',
  r=>r.results[0].generated.state='navigation_requested',
  r=>r.results[0].state='navigation_requested',
  r=>r.results[0].generated.previous_revision='d'.repeat(64),
  r=>r.results[0].generated.source_sha256='d'.repeat(64),
  r=>r.results[0].generated.size++,
  r=>r.results[0].page.title='Other',
  r=>r.results[0].page.raw_html=html,
  r=>r.stop_reason='action_boundary'
 ];
 for(const mutate of mutations){const r=structuredClone(background);mutate(r);assert.equal(validProtocol15Receipt(step,r),false);}
});
