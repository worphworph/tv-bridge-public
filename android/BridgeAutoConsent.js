// Small, explicit opt-out-only CMP adapter. No consent writes, generic button
// search, arbitrary code or acceptance. Only an unambiguous visible reject.
function tvBridgeConsentCandidate(doc) {
    const win=doc.defaultView;
    if(!win||!/^https?:$/.test(win.location.protocol))return null;
    const pairs=[
        ['#onetrust-banner-sdk','#onetrust-reject-all-handler'],
        ['#CybotCookiebotDialog','#CybotCookiebotDialogBodyLevelButtonLevelOptinDeclineAll, #CybotCookiebotDialogBodyButtonDecline'],
        ['.cky-consent-container','.cky-btn-reject'],
        ['#cookiefirst-root,.cookiefirst-root','button[data-cookiefirst-action="reject"]']
    ];
    // Sourcepoint: known message URL patterns and vendor choice classes.
    // Consent-or-pay is explicitly excluded.
    const location=win.location;
    const sourcepoint=['/index.html','/privacy-manager/index.html','/ccpa_pm/index.html','/us_pm/index.html'].includes(location.pathname)&&
        /(?:[?&])(?:message_id|requestUUID|consentUUID)(?:=|&|$)/.test(location.search||'');
    if(sourcepoint&&!doc.querySelector('.sp_choice_type_9')){
        pairs.push(['body','.sp_choice_type_13,.sp_choice_type_REJECT_ALL']);
    }
    const labels=new Set(['reject all','reject all cookies','reject','decline all','decline','deny','deny all',
        'only necessary cookies','necessary cookies only','use necessary cookies only',
        'odrzuć wszystkie','odrzuć wszystkie pliki cookie','odrzuć wszystkie pliki cookies','odrzuć',
        'tylko niezbędne','tylko niezbędne pliki cookie','tylko niezbędne pliki cookies','nie wyrażam zgody']);
    const normalize=s=>String(s||'').replace(/\s+/g,' ').trim().toLowerCase();
    function visible(el){
        if(!el||!el.isConnected||el.closest('[hidden],[inert],[aria-hidden="true"]'))return false;
        const s=win.getComputedStyle(el),r=el.getBoundingClientRect();
        return s.display!=='none'&&s.visibility==='visible'&&Number(s.opacity)!==0&&
            r.width>0&&r.height>0&&r.right>0&&r.bottom>0&&r.left<win.innerWidth&&r.top<win.innerHeight;
    }
    const found=new Set();
    for(const [root,button] of pairs){
        const roots=doc.querySelectorAll(root);
        if(roots.length>8)return null;
        for(const node of roots){
            if(!visible(node))continue;
            const buttons=node.querySelectorAll(button);
            if(buttons.length>4)return null;
            for(const el of buttons){
                if(!el.matches('button,input[type="button"]')||el.disabled||el.getAttribute('aria-disabled')==='true'||!visible(el))continue;
                const text=normalize(el.textContent||el.value),aria=normalize(el.getAttribute('aria-label'));
                // Every nonempty label must agree. Never click a pay/subscribe or accept action.
                if(!(text||aria)||(text&&!labels.has(text))||(aria&&!labels.has(aria)))continue;
                if(el.form||el.hasAttribute('formaction'))continue;
                const r=el.getBoundingClientRect(),x=Math.max(0,Math.min(win.innerWidth-1,r.left+r.width/2)),y=Math.max(0,Math.min(win.innerHeight-1,r.top+r.height/2));
                const hit=doc.elementFromPoint(x,y);
                if(hit!==el&&!el.contains(hit))continue;
                found.add(el);
            }
        }
    }
    return found.size===1?[...found][0]:null;
}
function tvBridgeAutoConsent(doc, permitted) {
    const win=doc.defaultView;
    if(!win||typeof win.setTimeout!=='function'||!/^https?:$/.test(win.location.protocol))return;
    let attempts=0,timer=0,stopped=false;
    function stop(){stopped=true;if(timer)win.clearTimeout(timer);}
    function step(){
        timer=0;
        if(stopped||++attempts>40)return;
        if(!doc.hidden){
            const target=tvBridgeConsentCandidate(doc);
            if(target){stop();if(permitted())try{target.click();}catch(_){}return;}
        }
        timer=win.setTimeout(step,250);
    }
    win.addEventListener('pagehide',stop,{once:true});
    step();
}
