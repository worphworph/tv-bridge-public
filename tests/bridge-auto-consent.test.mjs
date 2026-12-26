import {test} from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
const ctx=vm.createContext({});
vm.runInContext(fs.readFileSync(new URL('../android/BridgeAutoConsent.js',import.meta.url),'utf8'),ctx);
function fixture(label='Reject all',opts={}){
    const el={isConnected:true,disabled:!!opts.disabled,textContent:label,form:opts.form?{}:null,
        matches:()=>true,closest:()=>null,contains:()=>false,hasAttribute:()=>false,
        getAttribute:n=>n==='aria-label'?opts.aria||null:null,
        getBoundingClientRect:()=>({left:20,top:20,right:80,bottom:50,width:60,height:30})};
    const root={...el,querySelectorAll:()=>opts.ambiguous?[el,{...el}]:[el]};
    const doc={defaultView:{location:{protocol:'https:'},innerWidth:100,innerHeight:100,
        getComputedStyle:e=>({display:opts.hidden&&e===el?'none':'block',visibility:'visible',opacity:'1'})},
        querySelectorAll:s=>s==='#onetrust-banner-sdk'?[root]:[],
        elementFromPoint:()=>opts.covered?root:el};
    return {doc,el};
}
test('recognized and visible refusal only',()=>{
    for(const label of ['Reject all','Odrzuć wszystkie','Deny','Only necessary cookies']){
        const {doc,el}=fixture(label);assert.equal(ctx.tvBridgeConsentCandidate(doc),el);
    }
    for(const label of ['Accept all','Reject all and subscribe','Continue','Reject and pay','']){
        assert.equal(ctx.tvBridgeConsentCandidate(fixture(label).doc),null);
    }
});
test('conflicting labels, hidden, disabled, form and covered targets are rejected',()=>{
    for(const opt of [{aria:'Accept all'},{hidden:true},{disabled:true},{form:true},{covered:true}]){
        assert.equal(ctx.tvBridgeConsentCandidate(fixture('Reject all',opt).doc),null);
    }
});

test('Sourcepoint recognizes direct refusal, not paywall or unrelated page',()=>{
    function sourcepoint(label,opts={}){
        const {doc,el}=fixture(label);
        doc.defaultView.location={protocol:'https:',pathname:opts.path||'/index.html',search:opts.search??'?message_id=123'};
        doc.querySelector=s=>s==='.sp_choice_type_9'&&opts.pay?{}:null;
        const root={...el,querySelectorAll:s=>s==='.sp_choice_type_13,.sp_choice_type_REJECT_ALL'?[el]:[]};
        doc.querySelectorAll=s=>s==='body'?[root]:[];
        return {doc,el};
    }
    let f=sourcepoint('Reject all');assert.equal(ctx.tvBridgeConsentCandidate(f.doc),f.el);
    for(const f of [sourcepoint('Reject all',{pay:true}),sourcepoint('Reject all and subscribe'),
        sourcepoint('Accept all'),sourcepoint('Reject all',{path:'/other'}),sourcepoint('Reject all',{search:''})]){
        assert.equal(ctx.tvBridgeConsentCandidate(f.doc),null);
    }
});
