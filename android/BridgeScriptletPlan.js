// A data-only adapter for the pinned Brave 0.13.7 scriptlet output.
// The executable implementations are bundled at build time, never taken from
// a page or response. Used by the generated frame bundle.
function tvBridgeParseScriptletPlan(wrapped, definitions, callableNames) {
    const prefix="(()=>{'use strict';const scriptletGlobals=Object.create(null);\n";
    const suffix="\n})();";
    if(typeof wrapped!=='string'||wrapped.length>262144||!wrapped.startsWith(prefix)||!wrapped.endsWith(suffix))return null;
    if(!Array.isArray(definitions)||definitions.length>128||!(callableNames instanceof Set))return null;
    let remaining=wrapped.slice(prefix.length,-suffix.length);
    const seen=new Set();
    // Brave emits a concatenation of exact pinned resource definitions in
    // arbitrary order, then try/catch-wrapped function invocations.
    while(remaining&&!remaining.startsWith("try {\n")){
        const found=definitions.find(d=>typeof d==='string'&&d.length&&remaining.startsWith(d+'\n'));
        if(!found||seen.has(found))return null;
        seen.add(found);remaining=remaining.slice(found.length+1);
    }
    const plan=[],start="try {\n",end="\n} catch ( e ) { }\n";
    while(remaining){
        if(plan.length>=64||!remaining.startsWith(start))return null;
        const i=remaining.indexOf(end,start.length);
        if(i<0)return null;
        const call=remaining.slice(start.length,i);
        const m=/^([A-Za-z_$][\w$]*)\(([\s\S]*)\)$/.exec(call);
        if(!m||!callableNames.has(m[1]))return null;
        let args;
        try{args=JSON.parse('['+m[2]+']');}catch(_){return null;}
        if(!Array.isArray(args)||args.length>32||args.some(x=>typeof x!=='string'||x.length>8192))return null;
        plan.push({name:m[1],args});
        remaining=remaining.slice(i+end.length);
    }
    return plan;
}
