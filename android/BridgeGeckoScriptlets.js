// Only native-generated, bundled-resource scriptlets; no external script sources.
// A temporary registration is scoped to an ordinary top-level navigation.
const bridgeScriptlets = (() => {
    const registrations = new Map();
    let epoch = 0;
    function remove(id) {
        const state = registrations.get(id);
        if (!state) return;
        registrations.delete(id);
        clearTimeout(state.timer);
        if (state.handle) Promise.resolve(state.handle.unregister()).catch(() => {});
    }
    function clear() {
        epoch++;
        for (const id of registrations.keys()) remove(id);
    }
    async function prepare(request, code, id) {
        if (!request || request.incognito || request.type !== 'main_frame' ||
            typeof code !== 'string' || !code || code.length > 262144 ||
            typeof browser.contentScripts?.register !== 'function') return false;
        let u;
        try { u=new URL(request.url); } catch (_) {return false;}
        if(!['https:','http:'].includes(u.protocol)||!/^[-.a-z0-9]+$/i.test(u.hostname))return false;
        remove(id);
        // Avoid overlapping registrations executing identical scriptlets twice.
        if(registrations.size>=8||[...registrations.values()].some(s=>s.origin===u.origin))return false;
        const state={origin:u.origin,handle:null,timer:null};
        const revision=epoch, expires=Date.now()+15000;
        registrations.set(id,state);
        state.timer=setTimeout(()=>remove(id),15000);
        const wrapped='(function(){if(window!==window.top||location.origin!=='+JSON.stringify(u.origin)+
            '||Date.now()>'+expires+')return;\n'+code+'\n})();';
        let timeout;
        try {
            const pending=browser.contentScripts.register({
                matches:[u.protocol+'//'+u.hostname+'/*'],
                js:[{code:wrapped}],world:'MAIN',runAt:'document_start',allFrames:false,
                cookieStoreId:'firefox-default'
            }).then(handle=>{
                if(epoch!==revision||registrations.get(id)!==state){Promise.resolve(handle.unregister()).catch(()=>{});return false;}
                state.handle=handle;return true;
            }).catch(()=>false);
            const ok=await Promise.race([pending,new Promise(resolve=>{timeout=setTimeout(()=>resolve(false),250);})]);
            if(!ok)remove(id);
            return ok;
        }catch(_){remove(id);return false;}
        finally{clearTimeout(timeout);}
    }
    return {prepare,remove,clear};
})();
