// Build-time only: select a fixed audited subset from a pinned uBO source tree.
// Usage: node assemble-scriptlets.mjs <ubo checkout> <output json>
// No runtime downloading, no trusted scriptlets, no arbitrary remote source.
import fs from 'node:fs';
import path from 'node:path';
import {pathToFileURL} from 'node:url';
const [root,output,frameOutput,planSource]=process.argv.slice(2);
if(!root||!output)throw Error('Expected uBO checkout and output');
const {builtinScriptlets}=await import(pathToFileURL(path.resolve(root,'src/js/resources/scriptlets.js')));
const selected=['abort-current-script.js','abort-on-property-read.js','abort-on-property-write.js','set-constant.js','prevent-fetch.js','prevent-setTimeout.js','prevent-setInterval.js','prevent-requestAnimationFrame.js','prevent-addEventListener.js','json-prune.js','prevent-xhr.js','prevent-window-open.js','noeval-if.js','spoof-css.js',
    'adjust-setInterval.js','adjust-setTimeout.js','remove-attr.js','call-nothrow.js','xml-prune.js'];
const names=new Map(),functions=new Map();
for(const item of builtinScriptlets){
    if(!item.name||typeof item.fn!=='function')continue;
    if(names.has(item.name))throw Error('Duplicate resource '+item.name);
    names.set(item.name,item);functions.set(item.fn,item.name);
}
const resources=new Map(),visiting=new Set();
function add(name,dependency=false){
    if(resources.has(name))return;
    if(visiting.has(name))throw Error('Dependency cycle '+name);
    const item=names.get(name);
    if(!item||item.requiresTrust||item.world&&item.world!=='MAIN')
        throw Error('Unsupported or privileged resource '+name);
    if(dependency&&!name.endsWith('.fn'))throw Error('Unexpected callable dependency '+name);
    visiting.add(name);
    const deps=(item.dependencies||[]).map(d=>typeof d==='string'?d:functions.get(d));
    if(deps.some(d=>!d))throw Error('Unresolved dependency '+name);
    deps.forEach(d=>add(d,true));
    let source=item.fn.toString();
    if(!/^(?:function\s+[\w$]+\s*\(|class\s+[\w$]+\b)/.test(source))
        throw Error('Not a named function or class: '+name);
    // uBO provides a private scriptletGlobals namespace. The integration must
    // wrap the complete injected_script with this declaration, not expose it to pages.
    resources.set(name,{name,aliases:item.aliases||[],kind:{mime:dependency?'fn/javascript':'application/javascript'},
        content:Buffer.from(source).toString('base64'),dependencies:deps,permission:0});
    visiting.delete(name);
}
for(const name of selected)add(name);
const result=[...resources.values()];
const all=new Set();
for(const item of result)for(const n of [item.name,...item.aliases]){
    if(all.has(n))throw Error('Ambiguous alias '+n);all.add(n);
}
fs.mkdirSync(path.dirname(output),{recursive:true});
fs.writeFileSync(output,JSON.stringify(result));
console.log('Selected '+selected.length+' public scriptlets and '+(result.length-selected.length)+' helpers; '+fs.statSync(output).size+' bytes.');

if(frameOutput){
    if(!planSource)throw Error('Expected data-only plan parser source');
    const defs=result.map(item=>Buffer.from(item.content,'base64').toString('utf8'));
    const functionNames=new Set();
    for(const def of defs){
        const name=/^(?:function\s+|class\s+)([\w$]+)/.exec(def)?.[1];
        if(!name||functionNames.has(name))throw Error('Ambiguous bundled definition');
        functionNames.add(name);
    }
    const entries=selected.map(name=>{
        const def=Buffer.from(resources.get(name).content,'base64').toString('utf8');
        const callable=/^function\s+([\w$]+)\s*\(/.exec(def)?.[1];
        if(!callable)throw Error('Expected callable resource '+name);
        return JSON.stringify(callable)+':'+callable;
    });
    const parser=fs.readFileSync(planSource,'utf8');
    // No native-provided executable code is evaluated. A response can invoke
    // only a pinned function with string arguments in its own frame.
    const code='(function(){\n"use strict";\n'+
        'if(window===window.top||!/^https?:$/.test(location.protocol))return;\n'+
        'const bridge=window.TVBridgeFrameScriptlets;\nif(!bridge||typeof bridge.postMessage!=="function")return;\n'+
        'const scriptletGlobals=Object.create(null);\n'+defs.join('\n')+'\n'+parser+'\n'+
        'const definitions='+JSON.stringify(defs)+';\n'+
        'const callables=Object.freeze(Object.assign(Object.create(null),{'+entries.join(',')+'}));\n'+
        'const allowed=new Set(Object.keys(callables));\nlet done=false;\n'+
        'const origin=location.origin;const started=Date.now();\n'+
        'bridge.onmessage=event=>{if(done)return;done=true;bridge.onmessage=null;'+
        'if(location.origin!==origin||Date.now()-started>3000)return;'+
        'const plan=tvBridgeParseScriptletPlan(event.data,definitions,allowed);if(!plan)return;'+
        'for(const call of plan){try{callables[call.name](...call.args)}catch(_){}}};\n'+
        'bridge.postMessage("frame-v1");\n})();\n';
    if(Buffer.byteLength(code)>1024*1024)throw Error('Frame bundle too large');
    fs.mkdirSync(path.dirname(frameOutput),{recursive:true});
    fs.writeFileSync(frameOutput,code);
}
