import test from 'node:test';
import assert from 'node:assert/strict';
import {DatabaseSync} from 'node:sqlite';
import {readFileSync} from 'node:fs';
import {r2Storage,r2Budget,r2LiveAccounting} from '../cloudflare/storage.mjs';
function db(){
 const sql=new DatabaseSync(':memory:');
 sql.exec(readFileSync(new URL('../cloudflare/schema.sql',import.meta.url),'utf8'));
 const wrap=(q,args=[])=>({bind(...v){return wrap(q,v)},async run(){const r=sql.prepare(q).run(...args);return {success:true,meta:{changes:Number(r.changes)}}},async all(){return {success:true,results:sql.prepare(q).all(...args)}}});
 return {prepare:wrap,used:()=>sql.prepare('SELECT reserved_bytes FROM r2_budget WHERE id=1').get().reserved_bytes,sql};
}
test('deletion credits only snapshotted successful writes, exactly once, bucket scoped',async()=>{
 const d=db(),reserve=r2Budget(d),a=r2LiveAccounting(d,'tv-bridge-private-files'),b=r2LiveAccounting(d,'tv-bridge-candidate-files');
 await reserve(1,0,10);await a.record('same',10);
 await reserve(1,0,7);await b.record('same',7);
 await reserve(1,0,4);
 const before=await a.beforeDelete(['same']);
 await reserve(1,0,5);await a.record('same',5);
 await Promise.all([a.afterDelete(before),a.afterDelete(before)]);
 assert.equal(d.used(),16);
 await b.afterDelete(await b.beforeDelete(['same']));assert.equal(d.used(),9);
 await a.afterDelete(await a.beforeDelete(['same']));assert.equal(d.used(),4);
});
test('failed deletes cannot reclaim reserved bytes',async()=>{
 const d=db(),reserve=r2Budget(d),a=r2LiveAccounting(d,'tv-bridge-private-files');
 let fail=true;
 const storage=r2Storage({async put(){return {etag:'one',key:'x'}},async delete(){if(fail)throw Error('failed delete')}},reserve,a);
 await storage.put('x','hello');assert.equal(d.used(),5);
 await assert.rejects(storage.del(['x']),/failed delete/);assert.equal(d.used(),5);
 fail=false;await storage.del(['x']);assert.equal(d.used(),0);
 await storage.del(['x']);assert.equal(d.used(),0);
});
test('reserved monthly operation counters survive reclamation',async()=>{
 const d=db(),reserve=r2Budget(d),a=r2LiveAccounting(d,'tv-bridge-private-files');
 await reserve(1,0,3);await a.record('a',3);
 await a.afterDelete(await a.beforeDelete(['a']));
 assert.equal(d.used(),0);
 assert.equal(d.sql.prepare('SELECT class_a FROM r2_budget').get().class_a,1);
});
