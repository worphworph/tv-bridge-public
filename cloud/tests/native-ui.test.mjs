import test from 'node:test';
import assert from 'node:assert/strict';
import {validateSteps,capabilitiesFor,supportedStep,validProtocol15Receipt,canClaimInMode} from '../lib/actions.mjs';
const step=(args)=>({action:'native.ui',args});
test('native UI requires protocol 18; protected modes never claim it',()=>{
 const s=step({mode:'read',group:'ALL'});
 assert.equal(supportedStep(s,17),false);assert.equal(supportedStep(s,18),true);
 assert.equal(capabilitiesFor(17).some(x=>x.action==='native.ui'),false);
 assert.equal(capabilitiesFor(18).some(x=>x.action==='native.ui'),true);
 for(const m of ['local_blocked','media','files_only'])assert.equal(canClaimInMode({steps:[s]},m),false);
 assert.deepEqual(validateSteps([s]),[s]);
 assert.throws(()=>validateSteps([s,{action:'page.current'}]));
});
test('one batch with explicit expected values, exact groups and no duplicate keys',()=>{
 const c={group:'APPEARANCE',key:'KEEP_SCREEN_ON',expected:'false',value:'true'};
 const s=step({mode:'apply',changes:[c,{...c,key:'MATCH_FRAME_RATE'}]});
 assert.deepEqual(validateSteps([s]),[s]);assert.throws(()=>validateSteps([step({mode:'apply',changes:[c,c]})]));
 assert.throws(()=>validateSteps([step({mode:'apply',changes:[{...c,value:'arbitrary'}]})]));
 assert.throws(()=>validateSteps([step({mode:'open',target:'site_data'})]));
 assert.deepEqual(validateSteps([step({mode:'open',target:'site_data',expected_url:'https://example.com/'})]).length,1);
 assert.throws(()=>validateSteps([step({mode:'open',target:'site_data',expected_url:'file:///secret'})]));
});
test('receipts match exact planned results; no secret fields or fake completion',()=>{
 const c={group:'REMOTE',key:'CURSOR_SPEED',expected:'100',value:'120'};
 const s=step({mode:'apply',changes:[c]});
 const result={results:[{action:'native.ui',state:'completed',applied:[{group:'REMOTE',key:'CURSOR_SPEED',value:'120',restart:false}]}],remaining_steps:0,stop_reason:'finished'};
 assert.equal(validProtocol15Receipt(s,result),true);
 assert.equal(validProtocol15Receipt(s,{...result,results:[{...result.results[0],applied:[]}]}),false);
 assert.equal(validProtocol15Receipt(s,{...result,results:[{...result.results[0],applied:[{...result.results[0].applied[0],password:'x'}]}]}),false);
 const read=step({mode:'read',group:'ALL'});
 const rr={results:[{action:'native.ui',state:'completed',groups:[{group:'ADVANCED',rows:[{key:'PROXY_PASSWORD',kind:'local_only'}]}]}],remaining_steps:0,stop_reason:'finished'};
 assert.equal(validProtocol15Receipt(read,rr),true);
 rr.results[0].groups[0].rows[0].value='secret';assert.equal(validProtocol15Receipt(read,rr),false);
});
test('history query and bookmark group are gated and bounded',()=>{
 const h={action:'history.list',args:{query:'film',from_ms:100,until_ms:200}};
 assert.equal(supportedStep(h,17),false);assert.equal(supportedStep(h,18),true);
 assert.deepEqual(validateSteps([h]),[h]);
 assert.throws(()=>validateSteps([{...h,args:{from_ms:200,until_ms:100}}]));
 const item={id:'5',expected_title:'Film',expected_folder_id:'3'};
 const b={action:'bookmarks.batch',args:{mode:'move',folder_id:'6',items:[item,{...item,id:'7'}]}};
 assert.equal(supportedStep(b,17),false);assert.equal(supportedStep(b,18),true);
 assert.deepEqual(validateSteps([b]),[b]);
 assert.throws(()=>validateSteps([{...b,args:{...b.args,items:[item,item]}}]));
 assert.throws(()=>validateSteps([{...b,args:{mode:'delete',folder_id:'6',items:[item]}}]));
 const reorder={action:'bookmarks.batch',args:{mode:'reorder',folder_id:'3',items:[item,{...item,id:'7'}]}};
 assert.deepEqual(validateSteps([reorder]),[reorder]);
 assert.throws(()=>validateSteps([{...reorder,args:{mode:'reorder',items:[item]}}]));

});
test('optional media and text actions keep backward compatibility',()=>{
 const v={action:'video.panel',args:{operation:'play',expected_url:'https://example.com',video_id:'a'.repeat(32)}};
 assert.equal(supportedStep(v,17),false);assert.equal(supportedStep(v,18),true);
 assert.deepEqual(validateSteps([v]),[v]);assert.throws(()=>validateSteps([{...v,args:{operation:'play',expected_url:'https://example.com'}}]));
 const m={action:'media.configure',args:{expected_url:'https://example.com',speed_percent:125,loop:true}};
 assert.deepEqual(validateSteps([m]),[m]);assert.equal(canClaimInMode({steps:[m]},'media'),true);
 assert.throws(()=>validateSteps([{...m,args:{...m.args,speed_percent:123}}]));
 const tracks={action:'media.configure',args:{expected_url:'https://example.com',tracks_revision:'a'.repeat(32),quality_index:2,audio_index:1,subtitles_index:0}};
 assert.deepEqual(validateSteps([tracks]),[tracks]);
 assert.throws(()=>validateSteps([{...tracks,args:{expected_url:'https://example.com',quality_index:2}}]));
 assert.throws(()=>validateSteps([{...tracks,args:{expected_url:'https://example.com',tracks_revision:'a'.repeat(32)}}]));

 const c={action:'page.copy',args:{expected_url:'https://example.com',text:'Example',select:true}};
 assert.deepEqual(validateSteps([c]),[c]);assert.equal(supportedStep(c,17),false);
});
test('site panel groups exact settings and specific data types under one revision',()=>{
 const s=step({mode:'site_apply',expected_url:'https://example.com/',expected_revision:'a'.repeat(64),site_view:'TABLET',player:'BUILT_IN',clear_cache:true});
 assert.deepEqual(validateSteps([s]),[s]);
 assert.throws(()=>validateSteps([step({...s.args,expected_url:'file:///a'})]));
 assert.throws(()=>validateSteps([step({...s.args,popup_level:4})]));
 assert.throws(()=>validateSteps([step({mode:'site_apply',expected_url:'https://example.com/',expected_revision:'a'.repeat(64),clear_cache:false})]));
 const receipt={results:[{action:'native.ui',state:'site_update_requested',confirmation_required:true}],remaining_steps:0,stop_reason:'finished'};
 assert.equal(validProtocol15Receipt(s,receipt),true);
});

test('group tabs by exact identity without touching legacy commands',()=>{
 const t={action:'tabs.batch',args:{mode:'close',items:[{id:'1',tab_url:'https://example.com',index:0},{id:'2',tab_url:'https://example.org',index:1}]}};
 assert.equal(supportedStep(t,17),false);assert.equal(supportedStep(t,18),true);
 assert.deepEqual(validateSteps([t]),[t]);
 assert.throws(()=>validateSteps([{...t,args:{...t.args,items:[t.args.items[0],t.args.items[0]]}}]));
 assert.throws(()=>validateSteps([t,{action:'tabs.list',args:{}}]));
});

test('mixed form and verified click use one workflow, opt-in protocol 18',()=>{
 const task={action:'page.workflow',args:{expected_url:'https://example.org',form:{snapshot_id:'a'.repeat(32),items:[{action:'fill',element_id:1,text:'hello'}]},items:[{action:'click',label:'Apply',verify_label:'Saved'}]}};
 assert.equal(supportedStep(task,17),false);assert.equal(supportedStep(task,18),true);
 assert.deepEqual(validateSteps([task]),[task]);
 assert.throws(()=>validateSteps([{...task,args:{...task.args,form:{snapshot_id:'a'.repeat(32),items:[{action:'fill_snippet',element_id:1,snippet_id:'b'.repeat(32),revision:1}]}}}]));
});

test('native interface state, close, and address editing require protocol 19',()=>{
 const read=step({mode:'state'}),close=step({mode:'close',target:'settings'}),edit=step({mode:'address',operation:'replace',expected_address:'https://example.org/',start:19,end:20,text:'/demo'});
 for(const s of [read,close,edit]){assert.equal(supportedStep(s,18),false);assert.equal(supportedStep(s,19),true);assert.deepEqual(validateSteps([s]),[s]);}
 assert.throws(()=>validateSteps([step({mode:'close',target:'site_data'})]));
 assert.throws(()=>validateSteps([step({mode:'address',operation:'replace',expected_address:'abc',start:2,end:5,text:'x'})]));
 assert.equal(capabilitiesFor(18).find(x=>x.action==='native.ui').args.properties.operation,undefined);
 const receipt={results:[{action:'native.ui',state:'completed',interface:{chrome_visible:true,transitioning:false,media_fullscreen:false,page_visible:false,panels:['settings','tab_drawer']}}],remaining_steps:0,stop_reason:'finished'};
 assert.equal(validProtocol15Receipt(read,receipt),true);
 assert.equal(validProtocol15Receipt(edit,{results:[{action:'native.ui',state:'completed',edited_chars:24,navigation_requested:false}],remaining_steps:0,stop_reason:'finished'}),true);
});

test('protocol 21 groups context, Go and guarded edit+Go; old clients retain previous modes',()=>{
 const context=step({mode:'context',open_main:true}),go=step({mode:'address',operation:'go',expected_address:'https://example.org/'}),set=step({mode:'address_workflow',operation:'set',expected_address:'old',text:'new'}),replace=step({mode:'address_workflow',operation:'replace',expected_address:'old',text:'n',start:0,end:1});
 for(const s of [context,go,set,replace]){
  assert.equal(supportedStep(s,20),false);assert.equal(supportedStep(s,21),true);
  assert.deepEqual(validateSteps([s]),[s]);
  assert.throws(()=>validateSteps([s,{action:'page.current'}]));
 }
 for(const protocol of [18,19,20]){
  const p=capabilitiesFor(protocol).find(x=>x.action==='native.ui').args.properties;
  assert.equal(p.open_main,undefined);assert.ok(!p.mode.enum.includes('context'));assert.ok(!p.operation?.enum.includes('go'));
 }
 const p=capabilitiesFor(21).find(x=>x.action==='native.ui').args.properties;
 assert.ok(p.mode.enum.includes('context'));assert.ok(p.operation.enum.includes('go'));
 for(const a of [{mode:'context'},{...context.args,text:'x'},{...go.args,text:'x'},{...go.args,expected_address:undefined},{mode:'address_workflow',operation:'go',expected_address:'x'},{...replace.args,end:4},{...set.args,text:'x'.repeat(2049)}])assert.throws(()=>validateSteps([step(a)]));
});

test('grouped UI receipts reject false completion, address leaks and malformed observations',()=>{
 const context=step({mode:'context',open_main:true}), go=step({mode:'address',operation:'go',expected_address:'https://example.org/'});
 const i={chrome_visible:true,transitioning:false,media_fullscreen:false,page_visible:true,panels:[]};
 const receipt=r=>({results:[{action:'native.ui',...r}],remaining_steps:0,stop_reason:'finished'});
 const ctx={state:'completed',interface:i,address:{editing:false,redacted:true},observation:{verified:true,kind:'settled_context'}};
 assert.equal(validProtocol15Receipt(context,receipt(ctx)),true);
 assert.equal(validProtocol15Receipt(context,receipt({...ctx,address:{...ctx.address,text:'secret'}})),false);
 assert.equal(validProtocol15Receipt(context,receipt({...ctx,interface:{...i,transitioning:true}})),false);
 const pending={state:'context_requested',interface:i,observation:{verified:false,kind:'context_pending'}};
 assert.equal(validProtocol15Receipt(context,receipt(pending)),true);
 assert.equal(validProtocol15Receipt(context,receipt({...pending,address:ctx.address})),false);
 const nav={state:'completed',navigation_requested:true,committed_chars:20,interface:i,observation:{verified:true,kind:'navigation_committed',target_matches:true,interface_preserved:true}};
 for(const s of [go,step({mode:'address_workflow',operation:'set',expected_address:'old',text:'new'})]){
  assert.equal(validProtocol15Receipt(s,receipt(nav)),true);
  assert.equal(validProtocol15Receipt(s,receipt({...nav,url:'secret'})),false);
  assert.equal(validProtocol15Receipt(s,receipt({...nav,observation:{...nav.observation,target_matches:false}})),false);
  assert.equal(validProtocol15Receipt(s,receipt({...nav,state:'navigation_requested',observation:{...nav.observation,kind:'unexpected_redirect',target_matches:false}})),true);
  assert.equal(validProtocol15Receipt(s,receipt({...nav,state:'navigation_requested',observation:{...nav.observation,kind:'navigation_pending'}})),false);
 }
});

test('fourth desktop Android site view is opt-in and requires protocol 22',()=>{
 const site=step({mode:'site_apply',expected_url:'https://example.com/',expected_revision:'a'.repeat(64),site_view:'DESKTOP_ANDROID'});
 const direct={action:'page.site_view',args:{mode:'desktop_android'}};
 const globalChoice=step({mode:'apply',changes:[{group:'SITES',key:'SITE_VIEW',expected:'2',value:'4'}]});
 for(const s of [site,direct,globalChoice]){
  assert.deepEqual(validateSteps([s]),[s]);
  assert.equal(supportedStep(s,21),false);
  assert.equal(supportedStep(s,22),true);
 }
 const old=capabilitiesFor(21).find(x=>x.action==='native.ui').args.properties.site_view.enum;
 const modern=capabilitiesFor(22).find(x=>x.action==='native.ui').args.properties.site_view.enum;
 assert.deepEqual(old,['DESKTOP','MOBILE','TABLET']);
 assert.deepEqual(modern,['DESKTOP','MOBILE','TABLET','DESKTOP_ANDROID']);
 assert.deepEqual(capabilitiesFor(22).find(x=>x.action==='page.site_view').args.properties.mode.enum,['mobile','tablet','desktop','desktop_android']);
});

test('one-call address workflow uses exact source URL and optionally opens chrome, gated on protocol 22',()=>{
 const s=step({mode:'address_workflow',operation:'set',expected_url:'https://example.com/',text:'https://example.org/',open_main:true});
 assert.deepEqual(validateSteps([s]),[s]);
 assert.equal(supportedStep(s,21),false);assert.equal(supportedStep(s,22),true);
 const prior=step({mode:'address_workflow',operation:'set',expected_address:'',text:'https://example.org/'});
 assert.equal(supportedStep(prior,21),true);
 assert.equal(supportedStep({...prior,args:{...prior.args,open_main:true}},21),false);
 for(const args of [{...s.args,expected_address:''},{...s.args,expected_url:'javascript:alert(1)'},{...s.args,expected_url:'https://u:p@example.com/'},{...s.args,operation:'replace',start:0,end:2},{...s.args,open_main:'yes'}])
  assert.throws(()=>validateSteps([step(args)]));
 const pending={results:[{action:'native.ui',state:'context_requested',navigation_requested:false,interface:{chrome_visible:true,transitioning:true,media_fullscreen:false,page_visible:true,panels:[]},observation:{verified:false,kind:'context_pending'}}],remaining_steps:0,stop_reason:'finished'};
 assert.equal(validProtocol15Receipt(s,pending),true);
 assert.equal(validProtocol15Receipt(prior,pending),false);
 const incorrect=structuredClone(pending);incorrect.results[0].navigation_requested=true;
 assert.equal(validProtocol15Receipt(s,incorrect),false);
});
