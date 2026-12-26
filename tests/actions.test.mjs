import test from 'node:test';
import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
import {validateSteps,capabilities,describeExecution,supportedAction,supportedStep,capabilitiesFor,canClaimInMode,classifyAck,validProtocol15Receipt} from '../cloud/lib/actions.mjs';
test('valid bounded native batch',()=>{assert.equal(validateSteps([{action:'page.current'},{action:'bookmarks.list',args:{limit:10}}]).length,2);assert.ok(capabilities.length>=20)});
test('reject arbitrary code, invalid links, unknown arguments and destructive unguarded actions',()=>{
 for(const steps of [[{action:'eval',args:{code:'alert(1)'}}],[{action:'page.open',args:{url:'javascript:alert(1)'}}],[{action:'page.current',args:{code:'x'}}],[{action:'tabs.close',args:{index:1}}],[{action:'bookmarks.delete',args:{id:'1'}}],[{action:'bookmarks.list',args:{limit:100}}],Array.from({length:9},()=>({action:'page.current'}))])assert.throws(()=>validateSteps(steps));
});

test('protocol 4 limits and guards',()=>{
 const expected_url='https://example.com/',snapshot_id='a'.repeat(32);
 assert.equal(validateSteps([{action:'page.click',args:{expected_url,snapshot_id,element_id:1}}])[0].action,'page.click');
 assert.equal(validateSteps([{action:'page.inspect',args:{expected_url,max_chars:6000}}]).length,1);
 assert.equal(validateSteps([{action:'downloads.delete',args:{id:'2',expected_name:'x.bin',mode:'file_and_record'}}]).length,1);
 assert.equal(validateSteps([{action:'sessions.save',args:{name:'reading'}}]).length,1);
 for(const steps of [[{action:'page.inspect'}],[{action:'page.click',args:{expected_url,element_id:1}}],[{action:'page.fill',args:{expected_url,snapshot_id,element_id:1,text:'x'.repeat(1001)}}],[{action:'page.screenshot',args:{expected_url}},{action:'page.current'}],[{action:'history.delete',args:{id:'1'}}],[{action:'downloads.delete',args:{id:'1',expected_name:'x'}}],[{action:'sessions.save',args:{name:''}}]])assert.throws(()=>validateSteps(steps));
});

test('execution summary distinguishes partial and requested receipts from observed results',()=>{
 const rec=(states,remaining_steps,extra={})=>({results:states.map(state=>({state})),remaining_steps,...extra});
 assert.equal(describeExecution(rec(['completed'],0)).native_completed,true);
 assert.equal(describeExecution(rec(['completed'],0)).effect_verified,false);
 assert.equal(describeExecution(rec(['navigation_requested'],0)).outcome,'requested');
 assert.equal(describeExecution(rec(['input_requested'],2)).outcome,'partial');
 assert.equal(describeExecution(rec(['rejected'],2)).outcome,'rejected');
 assert.equal(describeExecution(rec(['no_history'],0)).effect_verified,false);
 assert.equal(describeExecution(rec(['unknown'],0)).outcome,'uncertain');
 assert.equal(describeExecution({results:[{state:'completed',result_omitted:true}],remaining_steps:0}).outcome,'uncertain');
 assert.equal(describeExecution({results:[{state:'completed'}]}).effect_verified,false);
 assert.equal(describeExecution({saved:true,size:1}),null);
 assert.equal(describeExecution({error:'execution_failed'}).outcome,'uncertain');
 assert.equal(describeExecution(rec(['completed'],1,{stop_reason:'output_budget'})).stop_reason,'output_budget');
});

test('protocol 5 actions are gated and bounded',()=>{
 const expected_url='https://example.com/',snapshot_id='a'.repeat(32),element_id=1;
 assert.equal(supportedAction('page.select',4),false);
 assert.equal(supportedAction('page.select',5),true);
 assert.equal(supportedAction('page.inspect',3),false);
 assert.equal(supportedAction('page.inspect',4),true);
 assert.equal(supportedAction('page.current',2),true);
 assert.equal(supportedAction('page.current',1),false);
 assert.equal(capabilities.filter(x=>supportedAction(x.action,4)).length,36);
 assert.equal(capabilities.filter(x=>supportedAction(x.action,5)).length,49);
 for(const step of [
 {action:'page.select',args:{expected_url,snapshot_id,element_id,option_index:0}},
 {action:'page.check',args:{expected_url,snapshot_id,element_id,checked:'on'}},
 {action:'page.read',args:{expected_url,scope:'article',max_chars:6000}},
 {action:'page.wait_ready',args:{expected_url,tab_id:'12',timeout_ms:8000}}
 ])assert.equal(validateSteps([step]).length,1);
 for(const steps of [
 [{action:'page.select',args:{expected_url,snapshot_id,element_id,option_index:24}}],
 [{action:'page.check',args:{expected_url,snapshot_id,element_id,checked:'toggle'}}],
 [{action:'page.wait_ready',args:{expected_url,tab_id:'12',timeout_ms:8001}}],
 [{action:'page.read',args:{expected_url}},{action:'page.current'}],
 [{action:'page.read',args:{expected_url,cursor:'bad'}}]
 ])assert.throws(()=>validateSteps(steps));
 const observed=describeExecution({results:[{state:'input_requested',document:{observed:true}}],remaining_steps:0});
 assert.equal(observed.effect_verified,true);
 assert.equal(describeExecution({results:[{state:'input_requested',document:{observed:false}}],remaining_steps:0}).effect_verified,false);
});

test('native search, media and download commands remain explicit and gated',()=>{
 const expected_url='https://example.com/',snapshot_id='a'.repeat(32);
 for(const step of [
 {action:'page.find',args:{expected_url,query:'example'}},
 {action:'page.find_next',args:{expected_url,query:'example',direction:'forward'}},
 {action:'page.find_clear',args:{expected_url}},
 {action:'page.download',args:{expected_url,snapshot_id,element_id:1}},
 {action:'media.status',args:{expected_url}},
 {action:'media.play',args:{expected_url}},
 {action:'media.pause',args:{expected_url}},
 {action:'media.seek',args:{expected_url,position_seconds:60}}
 ]){assert.equal(validateSteps([step]).length,1);assert.equal(supportedAction(step.action,4),false);}
 for(const steps of [
 [{action:'page.download',args:{expected_url,url:'https://example.com/file'}}],
 [{action:'page.find',args:{expected_url,query:''}}],
 [{action:'media.seek',args:{expected_url,position_seconds:-1}}],
 [{action:'media.play',args:{expected_url}},{action:'media.pause',args:{expected_url}}]
 ])assert.throws(()=>validateSteps(steps));
});

test('fullscreen polling claims only explicit media commands',()=>{
 assert.equal(canClaimInMode({steps:[{action:'media.pause'}]},'media'),true);
 assert.equal(canClaimInMode({steps:[{action:'media.pause'},{action:'page.open'}]},'media'),false);
 assert.equal(canClaimInMode({file:{}},'media'),false);
 assert.equal(canClaimInMode({export:{}},'media'),false);
 assert.equal(canClaimInMode({url:'https://example.com/'},'media'),false);
 assert.equal(canClaimInMode({steps:[{action:'page.open'}]},'normal'),true);
});

test('only the same command and exact previous receipt can be acknowledged again',()=>{
 const c={id:'abc',state:'claimed'};
 assert.equal(classifyAck(c,'abc','digest'),'new');
 assert.equal(classifyAck(c,'other','digest'),'invalid');
 assert.equal(classifyAck({id:'abc',state:'completed',ackHash:'digest'},'abc','digest'),'duplicate');
 assert.equal(classifyAck({id:'abc',state:'completed',ackHash:'digest'},'abc','different'),'invalid');
 assert.equal(classifyAck({id:'abc',state:'expired'},'abc','digest'),'invalid');
 assert.equal(classifyAck(null,'abc','digest'),'invalid');
});

test('protocol 6 form operations are bounded, closed and backwards compatible',()=>{
 const expected_url='https://example.com/',snapshot_id='a'.repeat(32);
 const fill={action:'fill',element_id:1,text:'example'},select={action:'select',element_id:2,option_index:0};
 const form=items=>({action:'page.form',args:{expected_url,snapshot_id,items}});
 assert.equal(validateSteps([form([fill,select])]).length,1);
 assert.equal(validateSteps([{action:'page.controls',args:{expected_url,query:'Name'}}]).length,1);
 assert.equal(supportedAction('page.form',5),false);assert.equal(supportedAction('page.form',6),true);
 assert.equal(supportedAction('page.controls',5),false);assert.equal(supportedAction('page.controls',6),true);
 assert.equal(capabilities.filter(x=>supportedAction(x.action,5)).length,49);
 for(const items of [[],[fill,fill],[{...fill,extra:true}],[{...fill,text:'x'.repeat(1001)}],[{action:'click',element_id:1}],[{action:'select',element_id:1,option_index:24}],Array.from({length:9},(_,i)=>({...fill,element_id:i+1}))])assert.throws(()=>validateSteps([form(items)]));
 assert.throws(()=>validateSteps([form([fill]),{action:'page.current'}]));
 const receipt=describeExecution({remaining_steps:0,results:[{action:'page.form',state:'input_requested',document:{observed:false,remaining_items:1,results:[{state:'input_requested',observed:false}]}}]});
 assert.equal(receipt.outcome,'partial');assert.equal(receipt.effect_verified,false);
});

test('snippet actions require stable id and revision and never expose a literal override on paste',()=>{
 const expected_url='https://example.com/',snapshot_id='a'.repeat(32),snippet_id='b'.repeat(32),revision=1;
 const paste={action:'page.fill_snippet',args:{expected_url,snapshot_id,element_id:1,snippet_id,revision}};
 for(const step of [paste,{action:'snippets.list',args:{query:'TTS'}},{action:'snippets.save',args:{name:'test',text:'sample'}},{action:'snippets.save',args:{name:'test',text:'updated',snippet_id,revision}},{action:'snippets.read',args:{snippet_id,revision}},{action:'snippets.delete',args:{snippet_id,revision}}]){
  assert.equal(validateSteps([step]).length,1);assert.equal(supportedAction(step.action,5),false);assert.equal(supportedAction(step.action,6),true);
 }
 for(const step of [{...paste,args:{...paste.args,text:'override'}},{action:'snippets.delete',args:{snippet_id}},{action:'snippets.save',args:{name:'test',text:'x',snippet_id}},{action:'snippets.save',args:{name:'test',text:'x'.repeat(6001)}}])assert.throws(()=>validateSteps([step]));
});

test('vault metadata is bounded and has no remote plaintext or mutation API',()=>{
 const list={action:'vault.list',args:{query:'test',limit:10}};
 assert.equal(validateSteps([list]).length,1);
 assert.equal(supportedAction('vault.list',5),false);
 assert.equal(supportedAction('vault.list',6),true);
 assert.throws(()=>validateSteps([{action:'vault.list',args:{include_secret:true}}]));
 assert.throws(()=>validateSteps([{action:'vault.read',args:{id:'test'}}]));
 assert.throws(()=>validateSteps([{action:'vault.fill',args:{id:'test'}}]));
 assert.throws(()=>validateSteps([list,{action:'page.current'}]));
});
test('system speech actions are explicit, bounded and restricted to protocol 6',()=>{
 const expected_url='https://example.com/';
 const steps=[
 {action:'tts.voices',args:{language:'pl',limit:20}},
 {action:'tts.select',args:{language:'en',voice:'sample-voice',rate:100,pitch:100,network:'no'}},
 {action:'tts.audition',args:{language:'pl',voice:'sample-voice'}},
 {action:'tts.read',args:{expected_url}},
 {action:'tts.read',args:{expected_url,language:'auto'}},
 {action:'tts.reset',args:{language:'en'}},
 {action:'tts.step',args:{direction:'previous'}},
 ...['status','pause','resume','stop'].map(s=>({action:'tts.'+s}))
 ];
 for(const step of steps){assert.equal(validateSteps([step]).length,1);assert.equal(supportedAction(step.action,5),false);assert.equal(supportedAction(step.action,6),true);}
 for(const step of [{action:'tts.read'},{action:'tts.audition',args:{language:'pl'}},{action:'tts.select',args:{language:'pl',voice:'v',rate:201}},{action:'tts.read',args:{expected_url,network:true}},{action:'tts.read',args:{expected_url,text:'unbounded override'}},{action:'tts.voices',args:{limit:21}}])assert.throws(()=>validateSteps([step]));
 assert.throws(()=>validateSteps([{action:'tts.stop'},{action:'page.current'}]));
 assert.equal(canClaimInMode({steps:[{action:'tts.read'}]},'media'),false);
});

test('generated HTML requires protocol9 and a bounded standalone fragment',()=>{
 const step={action:'page.open_html',args:{title:'Polski',html:'<h1>Głosy</h1><p>Test</p>'}};
 assert.equal(supportedAction(step.action,8),false);assert.equal(supportedAction(step.action,9),true);
 assert.equal(validateSteps([step]).length,1);
 assert.throws(()=>validateSteps([step,{action:'page.current'}]));
 assert.throws(()=>validateSteps([{...step,args:{...step.args,html:'<!DOCTYPE a>'}}]));
 assert.throws(()=>validateSteps([{...step,args:{...step.args,html:'ą'.repeat(5000)}}]));
});

test('interactive preview is separately bounded, standalone and protocol13 gated',()=>{
 const html='<!doctype html><style>body{background:linear-gradient(red,blue)}</style><img src="data:image/png;base64,AA=="><script>document.body.dataset.ready="yes"</script>';
 const step={action:'page.open_html',args:{title:'Preview',html,format:'interactive'}};
 assert.deepEqual(validateSteps([step]),[step]);
 assert.equal(supportedStep(step,12),false);assert.equal(supportedStep(step,13),true);
 assert.equal(capabilitiesFor(12).find(x=>x.action==='page.open_html').args.properties.format,undefined);
 assert.equal(capabilitiesFor(13).find(x=>x.action==='page.open_html').args.properties.html.maxLength,262144);
 assert.throws(()=>validateSteps([{...step,args:{title:'Preview',html}}]));
 assert.throws(()=>validateSteps([step,{action:'page.current'}]));
 assert.throws(()=>validateSteps([{...step,args:{...step.args,html:'ą'.repeat(131073)}}]));
 assert.throws(()=>validateSteps([{...step,args:{...step.args,html:'x'.repeat(262145)}}]));
});

test('preview favicon is bounded PNG and interactive-only',()=>{
 const step={action:'page.open_html',args:{title:'Preview',html:'<p>home</p>',format:'interactive',favicon_png:'iVBORw0KGgo='}};
 assert.equal(validateSteps([step]).length,1);
 assert.throws(()=>validateSteps([{...step,args:{...step.args,format:'simple'}}]));
 assert.throws(()=>validateSteps([{...step,args:{...step.args,favicon_png:'not-a-png'}}]));
 assert.equal(capabilitiesFor(12).find(x=>x.action==='page.open_html').args.properties.favicon_png,undefined);
});

test('protocol 14 background tabs optional flag and bounded mixed batch',()=>{
 const foreground={action:'tabs.open',args:{url:'https://example.com/'}};
 const background={action:'tabs.open',args:{url:'https://example.net/',background:true}};
 const explicitForeground={action:'tabs.open',args:{url:'https://example.org/',background:false}};
 assert.deepEqual(validateSteps([background,background,foreground]),[background,background,foreground]);
 assert.deepEqual(validateSteps([explicitForeground]),[explicitForeground]);
 assert.equal(supportedStep(foreground,13),true);
 assert.equal(supportedStep(background,13),false);
 assert.equal(supportedStep(explicitForeground,13),false);
 assert.equal(supportedStep(background,14),true);
 assert.equal(capabilitiesFor(13).find(x=>x.action==='tabs.open').args.properties.background,undefined);
 assert.deepEqual(capabilitiesFor(14).find(x=>x.action==='tabs.open').args.properties.background,{type:'boolean'});
 for(const background of ['true',1,null,{},[]])assert.throws(()=>validateSteps([{action:'tabs.open',args:{url:'https://example.net/',background}}]));
 assert.throws(()=>validateSteps([{action:'tabs.open',args:{url:'data:text/html,x',background:true}}]));
 assert.throws(()=>validateSteps(Array.from({length:9},()=>background)));
});

test('protocol15 owned source, safe DOM/window and appearance requests are standalone and guarded',()=>{
 const rev='a'.repeat(64),expected_url='https://example.com/';
 const allowed=[
  {action:'generated.info',args:{target:'home'}},
  {action:'generated.read',args:{target:'current',expected_revision:rev,offset:0,length:16384}},
  {action:'generated.replace',args:{target:'home',expected_revision:rev,html:'<p>new</p>'}},
  {action:'page.dom_read',args:{expected_url,scope:'viewport',max_chars:6000,include_css:true,include_scripts:true}},
  {action:'browser.screenshot',args:{expected_url}},
  {action:'appearance.read'},
  {action:'appearance.patch',args:{expected_revision:rev,changes:[{role:'ACCENT',argb:'#FF123456'},{role:'TEXT',argb:'#80FFFFFF'}]}}
 ];
 for(const step of allowed){
  const normalized={...step,args:step.args??{}};
  assert.deepEqual(validateSteps([step]),[normalized]);
  assert.equal(supportedStep(normalized,14),false);
  assert.equal(supportedStep(normalized,15),true);
  assert.ok(!capabilitiesFor(14).some(c=>c.action===step.action));
  assert.ok(capabilitiesFor(15).some(c=>c.action===step.action));
  assert.throws(()=>validateSteps([step,{action:'page.current'}]));
  for(const mode of ['media','files_only','local_blocked'])assert.equal(canClaimInMode({steps:[step]},mode),false);
 }
 const invalid=[
  {action:'generated.read',args:{target:'home',offset:0,length:1}},
  {action:'generated.read',args:{target:'home',expected_revision:rev,offset:0,length:16385}},
  {action:'generated.info',args:{target:'foreign',path:'/sdcard/private'}},
  {action:'generated.replace',args:{target:'home',expected_revision:rev,html:'x'.repeat(262145)}},
  {action:'generated.replace',args:{target:'home',expected_revision:rev,html:'ą'.repeat(131073)}},
  {action:'generated.replace',args:{target:'home',expected_revision:rev,html:'<p>x</p>',save_home:true}},
  {action:'page.dom_read',args:{expected_url:'file:///private',scope:'document',max_chars:100}},
  {action:'page.dom_read',args:{expected_url,scope:'document',max_chars:6001}},
  {action:'page.dom_read',args:{expected_url,scope:'document',max_chars:100,script:'x'}},
  {action:'page.dom_read',args:{expected_url,scope:'document',max_chars:100,include_css:'true'}},
  {action:'page.dom_read',args:{expected_url,scope:'document',max_chars:100,include_scripts:1}},
  {action:'browser.screenshot'},
  {action:'browser.screenshot',args:{expected_url:'https://user:password@example.com/'}},
  {action:'appearance.patch',args:{expected_revision:rev,changes:[{role:'COOKIES',argb:'#FF123456'}]}},
  {action:'appearance.patch',args:{expected_revision:rev,changes:[{role:'ACCENT',argb:'#FFFFFF'}]}},
  {action:'appearance.patch',args:{expected_revision:rev,changes:[{role:'ACCENT',argb:'#FF123456'},{role:'ACCENT',argb:'#FF654321'}]}},
  {action:'appearance.patch',args:{expected_revision:rev,changes:[{role:'ACCENT',argb:'#FF123456'}],apply_now:true}}
 ];
 for(const step of invalid)assert.throws(()=>validateSteps([step]));
});
test('protocol15 receipts reject stale or oversized source chunks, raw DOM and automatic color-apply claims',()=>{
 const revision='a'.repeat(64),source_sha256='b'.repeat(64),bytes=Buffer.from('ż');
 const step={action:'generated.read',args:{target:'home',expected_revision:revision,offset:0,length:2}};
 const generated={target:'home',revision,source_sha256,size:bytes.length,title:'Home',offset:0,length:bytes.length,chunk_base64:bytes.toString('base64'),next_offset:null};
 const result={results:[{action:'generated.read',state:'completed',generated}],remaining_steps:0,stop_reason:'finished'};
 assert.equal(validProtocol15Receipt(step,result),true);
 for(const patch of [{revision:'c'.repeat(64)},{offset:1},{length:1},{next_offset:1},{chunk_base64:'not valid'},{cookie:'secret'}]){
  assert.equal(validProtocol15Receipt(step,{...result,results:[{...result.results[0],generated:{...generated,...patch}}]}),false);
 }
 const dom={action:'page.dom_read',args:{expected_url:'https://example.com/',scope:'document',max_chars:100}};
 const summary={results:[{action:dom.action,state:'completed',document:{scope:'document',markup:'<h1>Visible &lt;text&gt;</h1>\n<p>Safe</p>\n',truncated:false,nodes:2}}],remaining_steps:0};
 assert.equal(validProtocol15Receipt(dom,summary),true);
 for(const markup of ['<p token="secret">text</p>\n','<script>evil</script>\n','<p><input></p>\n']){
  assert.equal(validProtocol15Receipt(dom,{...summary,results:[{...summary.results[0],document:{...summary.results[0].document,markup}}]}),false);
 }
 const patch={action:'appearance.patch',args:{expected_revision:revision,changes:[{role:'MENU',argb:'#FF222222'}]}};
 const confirmation={results:[{action:patch.action,state:'confirmation_required',appearance:{state:'confirmation_required',expected_revision:revision,change_count:1,restart_required_on_apply:true}}],remaining_steps:0};
 assert.equal(validProtocol15Receipt(patch,confirmation),true);
 assert.equal(describeExecution(confirmation).outcome,'requested');
 assert.equal(describeExecution(confirmation).native_completed,false);
 assert.equal(validProtocol15Receipt(patch,{...confirmation,results:[{...confirmation.results[0],state:'completed'}]}),false);
});

test('protocol15 replacement and full-window screenshot receipts stay scoped to exact new source and nonclickable image',()=>{
 const previous_revision='a'.repeat(64),revision='b'.repeat(64),html='<p>New 🏠</p>',title='Home';
 const step={action:'generated.replace',args:{target:'home',expected_revision:previous_revision,html}};
 const generated={target:'current',revision,source_sha256:createHash('sha256').update(html).digest('hex'),size:Buffer.byteLength(html),title,previous_revision,state:'navigation_requested'};
 const row={action:step.action,state:'navigation_requested',generated,page:{id:'17',url:'about:blank#tvbridge-'+'c'.repeat(24),title,loading:true}};
 assert.equal(validProtocol15Receipt(step,{results:[row],remaining_steps:0}),true);
 assert.equal(validProtocol15Receipt(step,{results:[{...row,generated:{...generated,target:'home'}}],remaining_steps:0}),false);
 assert.equal(validProtocol15Receipt(step,{results:[{...row,generated:{...generated,source_sha256:revision}}],remaining_steps:0}),false);
 assert.equal(validProtocol15Receipt(step,{results:[{...row,page:{...row.page,url:'data:text/html,private'}}],remaining_steps:0}),false);
 const shot={action:'browser.screenshot',args:{expected_url:'https://example.com/'}},screenshot={mime:'image/jpeg',width:960,height:540,image_base64:'/9j/AA=='};
 assert.equal(validProtocol15Receipt(shot,{results:[{action:shot.action,state:'completed',screenshot}],remaining_steps:0}),true);
 assert.equal(validProtocol15Receipt(shot,{results:[{action:shot.action,state:'completed',screenshot:{...screenshot,capture_id:'a'.repeat(32)}}],remaining_steps:0}),false);
 const roles=capabilitiesFor(15).find(x=>x.action==='appearance.patch').args.properties.changes.items.properties.role.enum.map(role=>({role,argb:null,default_argb:'#FF123456'}));
 const appearance={revision,adaptive_enabled:false,roles};
 const read={action:'appearance.read',args:{}};
 assert.equal(validProtocol15Receipt(read,{results:[{action:read.action,state:'completed',appearance}],remaining_steps:0}),true);
 assert.equal(validProtocol15Receipt(read,{results:[{action:read.action,state:'completed',appearance:{...appearance,profiles:{private:'secret'}}}],remaining_steps:0}),false);
});

test('optional DOM CSS/script metadata is exact, bounded and request gated',()=>{
 const step={action:'page.dom_read',args:{expected_url:'https://example.com/',scope:'document',max_chars:200,include_css:true,include_scripts:true}};
 const css={samples:[{ordinal:1,tag:'main',background:'#112233FF',color:'#FFFFFFFF',display:'block',font_size_px:16.5,font_weight:400,width_px:960,height_px:540,margin_top_px:-8,padding_top_px:12,gap_px:null,position:'relative'}],stylesheets:2,truncated:false};
 const scripts={scanned:3,inline:1,external:2,module:1,async:1,defer:0,same_origin:1,truncated:false};
 const document={scope:'document',markup:'<main>Public text</main>\n',nodes:1,truncated:false,css,scripts};
 const result={results:[{action:step.action,state:'completed',document}],remaining_steps:0};
 const withDoc=doc=>({...result,results:[{...result.results[0],document:doc}]});
 assert.equal(validProtocol15Receipt(step,result),true);
 assert.equal(validProtocol15Receipt({...step,args:{...step.args,include_css:false,include_scripts:false}},result),false);
 assert.equal(validProtocol15Receipt(step,withDoc({...document,css:undefined})),false);
 assert.equal(validProtocol15Receipt(step,withDoc({...document,css:{...css,samples:[{...css.samples[0],background:'url(https://example.com/a)'}]}})),false);
 assert.equal(validProtocol15Receipt(step,withDoc({...document,css:{...css,samples:[{...css.samples[0],font_size_px:1000}]}})),false);
 assert.equal(validProtocol15Receipt(step,withDoc({...document,css:{...css,samples:[{...css.samples[0],padding_top_px:-1}]}})),false);
 assert.equal(validProtocol15Receipt(step,withDoc({...document,css:{...css,samples:[{...css.samples[0],position:'url(x)'}]}})),false);
 assert.equal(validProtocol15Receipt(step,withDoc({...document,css:{...css,raw_stylesheet:'body{color:red}'}})),false);
 assert.equal(validProtocol15Receipt(step,withDoc({...document,scripts:{...scripts,source:'alert(1)'}})),false);
 assert.equal(validProtocol15Receipt(step,withDoc({...document,scripts:{...scripts,same_origin:3}})),false);
});

test('V53 native timing is accepted only as a bounded integer, without relaxing receipt shape',()=>{
 const revision='a'.repeat(64);
 const step={action:'generated.read',args:{target:'home',expected_revision:revision,offset:0,length:1}};
 const generated={target:'home',revision,source_sha256:'b'.repeat(64),size:1,title:'Home',offset:0,length:1,chunk_base64:'YQ==',next_offset:null};
 const row={action:step.action,state:'completed',generated};
 const base={results:[row],remaining_steps:0,stop_reason:'finished'};
 assert.ok(validProtocol15Receipt(step,base)); // old receipts
 for(const v of [0,1,300000])assert.ok(validProtocol15Receipt(step,{...base,timing:{native_execution_ms:v}}));
 for(const timing of [null,{},[],{native_execution_ms:-1},{native_execution_ms:300001},{native_execution_ms:0.1},
  {native_execution_ms:'5'},{native_execution_ms:1,extra:true}])assert.equal(validProtocol15Receipt(step,{...base,timing}),false);
 assert.equal(validProtocol15Receipt(step,{...base,timing:{native_execution_ms:5},extra:true}),false);
 assert.equal(validProtocol15Receipt(step,{...base,timing:{native_execution_ms:5},results:[{...row,generated:{...generated,revision:'c'.repeat(64)}}]}),false);
 assert.ok(validProtocol15Receipt(step,{error:'execution_failed',timing:{native_execution_ms:50}}));
});
