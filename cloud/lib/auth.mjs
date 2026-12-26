import {createHash,timingSafeEqual} from 'node:crypto';
// Only compare the original presented token against a stored digest.
// The digest itself is not a bearer credential.
export const validToken=s=>typeof s==='string'&&/^[A-Za-z0-9_-]{32,128}$/.test(s);
export const validDigest=s=>typeof s==='string'&&/^[a-f0-9]{64}$/.test(s);
export const tokenDigest=s=>createHash('sha256').update(s,'utf8').digest('hex');
export function validCredential(env,key){
 const raw=env[key],hash=env[key+'_SHA256'];
 if(raw!==undefined&&hash!==undefined)return false;
 return validToken(raw)||validDigest(hash);
}
export function matchCredential(env,key,presented){
 if(!validCredential(env,key)||!validToken(presented))return false;
 const expected=env[key+'_SHA256']??tokenDigest(env[key]);
 return timingSafeEqual(Buffer.from(tokenDigest(presented),'hex'),Buffer.from(expected,'hex'));
}
