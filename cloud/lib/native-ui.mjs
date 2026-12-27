// Typed browser interface: read native setting groups and apply an explicit bounded group.
export const nativeUiAction='native.ui';
const groups=['SEARCH','SITES','APPEARANCE','COLORS','REMOTE','ADVANCED','ABOUT'];
const menus=['main','lower','site','settings','adblock','filters','bookmarks','downloads','history','site_data'];
const choice=(...values)=>({type:'string',enum:values});
const key={type:'string',pattern:'^[A-Z][A-Z0-9_]{0,79}$'};
const value={type:'string',pattern:'^(true|false|[0-9]{1,5})$'};
const change={type:'object',properties:{group:choice(...groups),key,expected:value,value},required:['group','key','expected','value'],additionalProperties:false};
export const nativeUiSpec={mode:choice('read','apply','open','site_apply','state','close','address','context','address_workflow'),open_main:{type:'boolean'},operation:choice('read','copy','set','replace','go'),expected_address:{type:'string',maxLength:2048},text:{type:'string',maxLength:2048},start:{type:'integer',minimum:0,maximum:2048},end:{type:'integer',minimum:0,maximum:2048},group:choice('ALL',...groups),target:choice(...menus),expected_url:{type:'string',minLength:1,maxLength:2048},changes:{type:'array',minItems:1,maxItems:8,items:change},expected_revision:{type:'string',pattern:'^[a-f0-9]{64}$'},adblock_enabled:{type:'boolean'},popup_level:{type:'integer',minimum:0,maximum:3},site_view:choice('DESKTOP','MOBILE','TABLET','DESKTOP_ANDROID'),player:choice('BUILT_IN','SITE','SITE_PLAIN'),clear_cookies:{type:'boolean'},clear_storage:{type:'boolean'},clear_cache:{type:'boolean'}};
const record=v=>v!==null&&typeof v==='object'&&!Array.isArray(v);
const exact=(v,keys)=>record(v)&&Object.keys(v).length===keys.length&&keys.every(k=>Object.hasOwn(v,k));
const validKey=v=>typeof v==='string'&&/^[A-Z][A-Z0-9_]{0,79}$/.test(v);
const validValue=v=>typeof v==='string'&&/^(true|false|[0-9]{1,5})$/.test(v);
export function validateNativeUiArgs(a){
 if(a.mode==='state')return exact(a,['mode']);
 if(a.mode==='context')return exact(a,['mode','open_main'])&&typeof a.open_main==='boolean';
 if(a.mode==='address'||a.mode==='address_workflow'){
  if(a.mode==='address'&&['read','copy'].includes(a.operation))return exact(a,['mode','operation']);
  if(a.mode==='address'&&a.operation==='go')return exact(a,['mode','operation','expected_address']);
  if(a.mode==='address_workflow'){
   const byUrl=Object.hasOwn(a,'expected_url'),byAddress=Object.hasOwn(a,'expected_address'),opened=Object.hasOwn(a,'open_main');
   if(byUrl===byAddress||opened&&typeof a.open_main!=='boolean'||byUrl&&a.operation!=='set')return false;
   if(byUrl){
    if(typeof a.expected_url!=='string'||a.expected_url!==a.expected_url.trim()||/[\x00-\x20\x7f]/.test(a.expected_url))return false;
    if(!/^about:blank(?:#tvbridge-[a-f0-9]{24})?$/.test(a.expected_url)){
     try{const u=new URL(a.expected_url);if(!['http:','https:'].includes(u.protocol)||!u.hostname||u.username||u.password)return false;}catch{return false;}
    }
   }
   const fields=['mode','operation',byUrl?'expected_url':'expected_address','text',...(opened?['open_main']:[])];
   if(a.operation==='set')return exact(a,fields)&&typeof a.text==='string'&&a.text.length<=2048;
   if(a.operation==='replace')return exact(a,[...fields,'start','end'])&&a.start<=a.end&&a.end<=a.expected_address.length&&a.expected_address.length-a.end+a.start+a.text.length<=2048;
   return false;
  }
  if(a.operation==='set')return exact(a,['mode','operation','expected_address','text'])&&a.text.length<=2048;
  if(a.operation==='replace')return exact(a,['mode','operation','expected_address','text','start','end'])&&a.start<=a.end&&a.end<=a.expected_address.length&&a.expected_address.length-a.end+a.start+a.text.length<=2048;
  return false;
 }

 if(a.mode==='close')return exact(a,['mode','target'])&&['settings','main'].includes(a.target);
 if(a.mode==='read')return exact(a,['mode','group'])&&['ALL',...groups].includes(a.group);
 if(a.mode==='apply')return exact(a,['mode','changes'])&&Array.isArray(a.changes)&&a.changes.length>=1&&a.changes.length<=8&&
  a.changes.every(c=>exact(c,['group','key','expected','value'])&&groups.includes(c.group)&&validKey(c.key)&&validValue(c.expected)&&validValue(c.value))&&
  new Set(a.changes.map(c=>c.group+':'+c.key)).size===a.changes.length;
 if(a.mode==='site_apply'){
  const keys=['adblock_enabled','popup_level','site_view','player','clear_cookies','clear_storage','clear_cache'];
  const requested=keys.filter(k=>Object.hasOwn(a,k));
  if(!requested.length||!exact(a,['mode','expected_url','expected_revision',...requested])||
   typeof a.expected_revision!=='string'||!/^[a-f0-9]{64}$/.test(a.expected_revision))return false;
  try{const u=new URL(a.expected_url);if(!['http:','https:'].includes(u.protocol)||!u.hostname||u.username||u.password)return false;}catch{return false;}
  return requested.some(k=>!k.startsWith('clear_')||a[k]===true);
 }
 if(a.mode!=='open'||!menus.includes(a.target))return false;
 if(a.target==='settings')return exact(a,['mode','target','group'])&&groups.includes(a.group);
 if(['site','site_data'].includes(a.target)){
  if(!exact(a,['mode','target','expected_url']))return false;
  try{const u=new URL(a.expected_url);return ['http:','https:'].includes(u.protocol)&&!!u.hostname&&!u.username&&!u.password;}catch{return false;}
 }
 return exact(a,['mode','target']);
}
function validRow(r){
 if(!validKey(r?.key))return false;
 if(r.kind==='local_only')return exact(r,['key','kind']);
 if(typeof r.restart!=='boolean'||!validValue(r.value))return false;
 if(r.kind==='toggle')return exact(r,['key','kind','value','restart'])&&['true','false'].includes(r.value);
 if(r.kind==='choice')return exact(r,['key','kind','value','restart','options'])&&Array.isArray(r.options)&&r.options.length<=64&&r.options.every(x=>typeof x==='string'&&x.length<=120)&&/^\d+$/.test(r.value)&&Number(r.value)<r.options.length;
 if(r.kind==='slider')return exact(r,['key','kind','value','restart','min','max'])&&Number.isInteger(r.min)&&Number.isInteger(r.max)&&r.min>=0&&r.max<=10000&&/^\d+$/.test(r.value)&&Number(r.value)>=r.min&&Number(r.value)<=r.max;
 return false;
}
function validApplied(rows,plan,complete){
 return Array.isArray(rows)&&rows.length<=plan.length&&(!complete||rows.length===plan.length)&&rows.every((r,i)=>exact(r,['group','key','value','restart'])&&r.group===plan[i].group&&r.key===plan[i].key&&r.value===plan[i].value&&typeof r.restart==='boolean');
}
const validInterface=i=>exact(i,['chrome_visible','transitioning','media_fullscreen','page_visible','panels'])&&['chrome_visible','transitioning','media_fullscreen','page_visible'].every(k=>typeof i[k]==='boolean')&&Array.isArray(i.panels)&&i.panels.length<=15&&new Set(i.panels).size===i.panels.length&&i.panels.every(k=>['settings','site','bookmarks','downloads','download_screen','history','send','videos','tab_menu','popup_menu','find','player','video_choice','cursor_menu','tab_drawer'].includes(k));
const validAddress=x=>typeof x?.editing==='boolean'&&typeof x?.redacted==='boolean'&&(x.redacted?exact(x,['editing','redacted']):exact(x,['editing','redacted','text'])&&typeof x.text==='string'&&x.text.length<=2048);
export function validNativeUiReceipt(step,result){
 const timing=Object.hasOwn(result??{},'timing'),tail=timing?['timing']:[];
 if(timing&&(!exact(result.timing,['native_execution_ms'])||!Number.isInteger(result.timing.native_execution_ms)||result.timing.native_execution_ms<0||result.timing.native_execution_ms>300000))return false;
 if(exact(result,['error',...tail]))return typeof result.error==='string'&&/^[a-z0-9_]{1,120}$/.test(result.error);
 if(!exact(result,['results','remaining_steps','stop_reason',...tail])||result.remaining_steps!==0||!Array.isArray(result.results)||result.results.length!==1)return false;
 const r=result.results[0], a=step.args??{};
 if(r?.action!==nativeUiAction)return false;
 if(r.state==='rejected'){
  if(result.stop_reason!=='rejected'||typeof r.error!=='string'||!/^[a-z0-9_]{1,120}$/.test(r.error))return false;
  return exact(r,['action','state','error'])||a.mode==='apply'&&exact(r,['action','state','error','applied'])&&validApplied(r.applied,a.changes,false);
 }
 if(result.stop_reason!=='finished')return false;
 if(a.mode==='site_apply')return exact(r,['action','state','confirmation_required'])&&r.state==='site_update_requested'&&typeof r.confirmation_required==='boolean';
 if(a.mode==='context'){
  const o=r.observation;
  if(!validInterface(r.interface)||!exact(o,['verified','kind']))return false;
  if(r.state==='completed')return exact(r,['action','state','interface','address','observation'])&&validAddress(r.address)&&o.verified===true&&o.kind==='settled_context'&&!r.interface.transitioning;
  return r.state==='context_requested'&&exact(r,['action','state','interface','observation'])&&o.verified===false&&o.kind==='context_pending';
 }
 if(a.mode==='address_workflow'||a.mode==='address'&&a.operation==='go'){
  const o=r.observation;
  if(a.mode==='address_workflow'&&a.open_main===true&&r.state==='context_requested')
   return exact(r,['action','state','navigation_requested','interface','observation'])&&r.navigation_requested===false&&validInterface(r.interface)&&exact(o,['verified','kind'])&&o.verified===false&&o.kind==='context_pending';
  if(!exact(r,['action','state','navigation_requested','committed_chars','interface','observation'])||r.navigation_requested!==true||!Number.isInteger(r.committed_chars)||r.committed_chars<0||r.committed_chars>2048||!validInterface(r.interface)||!exact(o,['verified','kind','target_matches','interface_preserved'])||!['verified','target_matches','interface_preserved'].every(k=>typeof o[k]==='boolean'))return false;
  const complete=o.verified&&o.target_matches&&o.interface_preserved;
  if(complete)return r.state==='completed'&&o.kind==='navigation_committed';
  return r.state==='navigation_requested'&&['navigation_pending','unexpected_redirect','tab_or_browser_changed','interface_unconfirmed','navigation_unconfirmed'].includes(o.kind);
 }
 if(a.mode==='address'){
  if(r.state!=='completed')return false;
  if(a.operation==='read'){const x=r.address;return exact(r,['action','state','address'])&&validAddress(x);}
  if(a.operation==='copy')return exact(r,['action','state','copied_chars'])&&Number.isInteger(r.copied_chars)&&r.copied_chars>=1&&r.copied_chars<=2048;
  return exact(r,['action','state','edited_chars','navigation_requested'])&&r.navigation_requested===false&&Number.isInteger(r.edited_chars)&&r.edited_chars>=0&&r.edited_chars<=2048;
 }
 if(a.mode==='state'){const i=r.interface;return exact(r,['action','state','interface'])&&r.state==='completed'&&validInterface(i);}
 if(a.mode==='open'||a.mode==='close')return exact(r,['action','state','target'])&&r.state==='menu_requested'&&r.target===a.target;
 if(a.mode==='apply')return exact(r,['action','state','applied'])&&r.state==='completed'&&validApplied(r.applied,a.changes,true);
 if(a.mode==='read')return exact(r,['action','state','groups'])&&r.state==='completed'&&Array.isArray(r.groups)&&r.groups.length<=7&&new Set(r.groups.map(g=>g.group)).size===r.groups.length&&r.groups.every(g=>exact(g,['group','rows'])&&groups.includes(g.group)&&(a.group==='ALL'||a.group===g.group)&&Array.isArray(g.rows)&&g.rows.length<=100&&g.rows.every(validRow));
 return false;
}
