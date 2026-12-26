// Optional first native menu scenario. No DOM or transport dependency.
export const nativeFilterAction='native.filters';
export const nativeFilterSpec={
 mode:{type:'string',enum:['state','upsert']},
 expected_generation:{type:'integer',minimum:0,maximum:2147483647},
 list_id:{type:'string',pattern:'^(custom|custom-[a-f0-9]{32})$'},
 url:{type:'string',minLength:1,maxLength:2048},
 enabled:{type:'boolean'}
};
const record=v=>v!==null&&typeof v==='object'&&!Array.isArray(v);
const exact=(v,keys)=>record(v)&&Object.keys(v).length===keys.length&&keys.every(k=>Object.hasOwn(v,k));
const listId=id=>typeof id==='string'&&/^(custom|custom-[a-f0-9]{32})$/.test(id);
const uuid=id=>typeof id==='string'&&/^[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}$/.test(id);
const generation=n=>Number.isSafeInteger(n)&&n>=0&&n<=2147483647;
export function validateNativeFilterArgs(a){
 if(a.mode==='state')return exact(a,['mode']);
 const keys=['mode','expected_generation','url','enabled',...(Object.hasOwn(a,'list_id')?['list_id']:[])];
 if(a.mode!=='upsert'||!exact(a,keys)||!generation(a.expected_generation)||typeof a.enabled!=='boolean'||
    (Object.hasOwn(a,'list_id')&&!listId(a.list_id)))return false;
 try{
  const u=new URL(a.url);
  return u.protocol==='https:'&&u.hostname.includes('.')&&/[a-z]/i.test(u.hostname)&&
   !u.hostname.endsWith('.local')&&!u.hostname.endsWith('.localhost')&&!u.username&&!u.password&&
   !u.search&&!u.hash&&!/[\x00-\x20\x7f?#]/.test(a.url);
 }catch{return false;}
}
export function validNativeFilterReceipt(step,result){
 const e=typeof result?.error==='string'&&/^[a-z0-9_]{1,120}$/.test(result.error);
 const timing=Object.hasOwn(result??{},'timing');
 if(timing&&(!exact(result.timing,['native_execution_ms'])||
   !Number.isInteger(result.timing.native_execution_ms)||result.timing.native_execution_ms<0||result.timing.native_execution_ms>300000))return false;
 const tail=timing?['timing']:[];
 if(e)return exact(result,['error',...tail]);
 if(!exact(result,['results','remaining_steps','stop_reason',...tail])||result.remaining_steps!==0||
    !Array.isArray(result.results)||result.results.length!==1)return false;
 const row=result.results[0];
 if(row?.action!==nativeFilterAction)return false;
 if(row.state==='rejected')return result.stop_reason==='rejected'&&exact(row,['action','state','error'])&&
   typeof row.error==='string'&&/^[a-z0-9_]{1,120}$/.test(row.error);
 if(result.stop_reason!=='finished')return false;
 if(step.args?.mode==='upsert')return row.state==='list_update_requested'&&exact(row,['action','state','operation_id','list_id','readback'])&&
    uuid(row.operation_id)&&listId(row.list_id)&&row.readback===nativeFilterAction&&
    (step.args.list_id!==undefined?row.list_id===step.args.list_id:row.list_id!=='custom');
 if(step.args?.mode!=='state'||row.state!=='completed'||!exact(row,['action','state','status']))return false;
 const s=row.status, op=Object.hasOwn(s??{},'operation');
 if(!exact(s,['generation','loaded','updating','lists',...(op?['operation']:[])])||!generation(s.generation)||
    typeof s.loaded!=='boolean'||typeof s.updating!=='boolean'||!Array.isArray(s.lists)||s.lists.length>12||
    new Set(s.lists.map(l=>l?.id)).size!==s.lists.length||
    !s.lists.every(l=>exact(l,['id','enabled','active'])&&listId(l.id)&&typeof l.enabled==='boolean'&&typeof l.active==='boolean'))return false;
 return !op||(exact(s.operation,['id','state','generation'])&&uuid(s.operation.id)&&generation(s.operation.generation)&&
    ['queued','running','completed','failed','rejected','interrupted'].includes(s.operation.state));
}
