import {createHmac,randomBytes,timingSafeEqual} from 'node:crypto';
const lifetime=300;
const keyOK=k=>typeof k==='string'&&/^[a-f0-9]{64}$/.test(k);
const tokenOK=t=>typeof t==='string'&&/^[A-Za-z0-9_-]{32,128}$/.test(t);
const scopes={probe:['probe'],build:['probe','init','chunk','finish']};
const mac=(key,payload)=>createHmac('sha256',Buffer.from(key,'hex')).update('tv-bridge-cloudflare-build-ticket-v1:'+payload).digest('hex');
export function deriveBuildKey(controller){
 if(!tokenOK(controller))throw Error('Invalid controller configuration');
 return createHmac('sha256',controller).update('tv-bridge-cloudflare-build-key-v1').digest('hex');
}
export function issueBuildTicket(key,scope,now=Math.floor(Date.now()/1000)){
 if(!keyOK(key)||!Object.hasOwn(scopes,scope)||!Number.isSafeInteger(now))throw Error('Invalid build ticket configuration');
 const payload='v1.'+scope+'.'+(now+lifetime)+'.'+randomBytes(16).toString('hex');
 return {ticket:payload+'.'+mac(key,payload),expires_in:lifetime};
}
export function verifyBuildTicket(key,authorization,operation,now=Math.floor(Date.now()/1000)){
 if(!keyOK(key)||typeof authorization!=='string'||authorization.length>180||!Number.isSafeInteger(now))return false;
 const m=/^Bearer (v1\.(probe|build)\.(\d{10})\.[a-f0-9]{32})\.([a-f0-9]{64})$/.exec(authorization);
 if(!m||!scopes[m[2]].includes(operation))return false;
 const expiry=Number(m[3]);
 if(expiry<=now||expiry>now+lifetime+30)return false;
 return timingSafeEqual(Buffer.from(m[4],'hex'),Buffer.from(mac(key,m[1]),'hex'));
}
