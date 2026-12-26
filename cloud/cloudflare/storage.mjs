import {randomUUID} from 'node:crypto';
import {advance} from '../lib/queue.mjs';
// D1 is authoritative. A revision compare-and-swap prevents concurrent claims.
export function d1Transaction(db,{now=Date.now,sleep=ms=>new Promise(r=>setTimeout(r,ms))}={}){
 return async function transaction(fn){
  for(let attempt=0;attempt<5;attempt++){
   const row=await db.prepare('SELECT revision, payload FROM bridge_state WHERE id = 1').first();
   if(!row)throw Error('state schema not initialized');
   const s=JSON.parse(row.payload),n=now(),before=JSON.stringify(s);
   advance(s,n);
   const result=fn(s,n),after=JSON.stringify(s);
   if(before===after)return result;
   const update=await db.prepare('UPDATE bridge_state SET payload = ?, revision = revision + 1 WHERE id = 1 AND revision = ?').bind(after,row.revision).run();
   if(update.success!==true)throw Error('state write failed');
   if(update.meta?.changes===1)return result;
   if(update.meta?.changes!==0)throw Error('unexpected state write result');
   if(attempt<4)await sleep(25*(attempt+1));
  }
  throw Error('storage conflict; retry');
 };
}
// Limit this deployment's R2 traffic; does not account for other applications.
// Keep a lifetime upper bound on submitted bytes (including failed/overwritten
// puts). Never release reservations on an uncertain R2 operation or deletion.
// A verified empty-bucket maintenance procedure is needed before resetting bytes.
export function r2Budget(db,{now=Date.now,maxA=800000,maxB=8000000,maxBytes=8000000000}={}){
 return async function reserve(a,b,bytes){
  if(![a,b,bytes].every(x=>Number.isSafeInteger(x)&&x>=0))throw Error('invalid budget reservation');
  const month=new Date(now()).toISOString().slice(0,7);
  const result=await db.prepare(`UPDATE r2_budget SET month = ?,
   class_a = CASE WHEN month = ? THEN class_a ELSE 0 END + ?,
   class_b = CASE WHEN month = ? THEN class_b ELSE 0 END + ?,
   reserved_bytes = reserved_bytes + ?
   WHERE id = 1 AND month <= ?
   AND CASE WHEN month = ? THEN class_a ELSE 0 END + ? <= ?
   AND CASE WHEN month = ? THEN class_b ELSE 0 END + ? <= ?
   AND reserved_bytes + ? <= ?`)
   .bind(month,month,a,month,b,bytes,month,month,a,maxA,month,b,maxB,bytes,maxBytes).run();
  if(result.success!==true||result.meta?.changes!==1)throw Error('R2 safety budget exhausted or unavailable');
 };
}
export class R2PreconditionFailedError extends Error {
 constructor(){super('storage precondition failed');this.name='BlobPreconditionFailedError';}
}
// Translate the small existing private transfer contract; no public R2 URLs.
export function r2Storage(bucket,reserve,accounting=null){
 if(typeof reserve!=='function')throw Error('R2 budget required');
 return {
  async get(key){await reserve(0,1,0);const obj=await bucket.get(key);return obj?{stream:obj.body,blob:{etag:obj.etag}}:null;},
  async getRange(key,offset,length,expectedSize){
   if(!Number.isSafeInteger(offset)||!Number.isSafeInteger(length)||offset<0||length<1||offset+length>expectedSize)throw Error('invalid read range');
   await reserve(0,1,0);
   const obj=await bucket.get(key,{range:{offset,length}});
   if(!obj||obj.size!==expectedSize||obj.range?.offset!==offset||obj.range?.length!==length)return null;
   return {stream:obj.body,blob:{etag:obj.etag}};
  },
  async head(key){await reserve(0,1,0);const obj=await bucket.head(key);return obj?{etag:obj.etag,size:obj.size}:null;},
  async put(key,data,options={}){
   const conditions=new Headers();
   if(options.ifMatch)conditions.set('If-Match','"'+options.ifMatch+'"');
   else if(!options.allowOverwrite)conditions.set('If-None-Match','*');
   else throw Error('unconditional overwrite forbidden');
   const bytes=typeof data==='string'?new TextEncoder().encode(data).byteLength:data?.byteLength;
   if(!Number.isSafeInteger(bytes)||bytes<0)throw Error('unsupported R2 payload');
   await reserve(1,0,bytes);
   const obj=await bucket.put(key,data,{onlyIf:conditions,httpMetadata:{contentType:options.contentType??'application/octet-stream'}});
   if(!obj)throw new R2PreconditionFailedError();
   // Tracking failure never grants credit. The original reservation remains.
   if(accounting&&bytes>0)try{await accounting.record(key,bytes);}catch{console.warn('R2 reservation tracking unavailable');}
   return {etag:obj.etag,pathname:obj.key};
  },
  async list({prefix,limit,cursor}){await reserve(1,0,0);const page=await bucket.list({prefix,limit,...(cursor?{cursor}:{})});return {blobs:page.objects.map(o=>({pathname:o.key,size:o.size})),hasMore:page.truncated,cursor:page.cursor};},
  async del(keys){
   // Snapshot exact successful reservations before delete; new concurrent
   // writes recorded later cannot be credited by this deletion.
   let ids=[];
   if(accounting)try{ids=await accounting.beforeDelete(Array.isArray(keys)?keys:[keys]);}
   catch{console.warn('R2 reclamation snapshot unavailable');}
   await bucket.delete(keys);
   if(accounting&&ids.length)try{await accounting.afterDelete(ids);}
   catch{console.warn('R2 reclamation credit unavailable');}
  }
 };
}

/** Only successful, already reserved writes are tracked. No credit for historic
 * or failed PUTs. Production and staging share the budget, not object keys. */
export function r2LiveAccounting(db,bucketName,{id=randomUUID}={}){
 if(!['tv-bridge-private-files','tv-bridge-candidate-files'].includes(bucketName))throw Error('unknown accounting bucket');
 return {
  async record(key,bytes){
   if(typeof key!=='string'||key.length>1024||!Number.isSafeInteger(bytes)||bytes<=0)throw Error('invalid tracked object');
   const r=await db.prepare('INSERT INTO r2_live_puts (id,bucket,object_key,bytes) VALUES (?,?,?,?)').bind(id(),bucketName,key,bytes).run();
   if(!r.success||r.meta?.changes!==1)throw Error('tracking unavailable');
  },
  async beforeDelete(keys){
   if(!Array.isArray(keys)||keys.length>100||keys.some(k=>typeof k!=='string'))throw Error('invalid delete selection');
   const ids=[];
   for(let i=0;i<keys.length;i+=40){
    const batch=keys.slice(i,i+40);
    const rows=await db.prepare('SELECT id FROM r2_live_puts WHERE bucket = ? AND object_key IN ('+batch.map(()=>'?').join(',')+') LIMIT 500').bind(bucketName,...batch).all();
    if(!rows.success||!Array.isArray(rows.results))throw Error('tracking unavailable');
    ids.push(...rows.results.map(r=>r.id));
   }
   return [...new Set(ids)];
  },
  async afterDelete(ids){
   if(!Array.isArray(ids)||ids.length>2000||ids.some(x=>typeof x!=='string'||!/^[a-f0-9-]{36}$/.test(x)))throw Error('invalid credit selection');
   for(let i=0;i<ids.length;i+=40){
    const batch=ids.slice(i,i+40);
    const r=await db.prepare('DELETE FROM r2_live_puts WHERE bucket = ? AND id IN ('+batch.map(()=>'?').join(',')+')').bind(bucketName,...batch).run();
    if(!r.success)throw Error('tracking credit unavailable');
   }
  }
 };
}
