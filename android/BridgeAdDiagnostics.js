// Bounded diagnostic sampling of elements matching offered cosmetic selectors.
// A matching element whose computed display is none is evidence, not proof
// that this rule alone caused hiding. No content, URLs or identifiers are sent.
function tvBridgeAdDiagnostics(doc,report){
    const win=doc.defaultView;
    const selectors=new Set(), hidden=new WeakSet();
    let timer=0,limited=false,rounds=0,deferred=0;
    function defer(fn) {
        if (++deferred>20) { limit(); return; }
        report('css_deferred',1);
        timer=win.setTimeout(fn,500);
    }
    function limit(){if(!limited){limited=true;report('css_limited',1);}}
    function offer(css){
        for(const line of (css||'').split('\n')){
            const m=/^(.+)\s*\{\s*display:\s*none\s*!important;?\s*\}\s*$/.exec(line);
            if(!m)continue;
            if(selectors.size>=1500){limit();break;}
            selectors.add(m[1].trim());
        }
        if(!timer&&rounds<2)timer=win.setTimeout(start,rounds?2500:1000);
    }
    function start(){
        timer=0;if(rounds>=2)return;
        if(doc.hidden){defer(start);return;}
        rounds++;
        const list=[...selectors];let i=0,sampled=0,count=0,visits=0;
        function step(){
            if(doc.hidden){defer(step);return;}
            const start=win.performance.now();let n=0;
            while(i<list.length&&n++<25&&win.performance.now()-start<5){
                let nodes;try{nodes=doc.querySelectorAll(list[i++]);sampled++;}catch(_){continue;}
                if(nodes.length>100)limit();
                for(let k=0;k<Math.min(nodes.length,100);k++){
                    if(++visits>1500){limit();i=list.length;break;}
                    const el=nodes[k];
                    if(!hidden.has(el)&&win.getComputedStyle(el).display==='none'){hidden.add(el);count++;}
                }
            }
            if(i<list.length){timer=win.setTimeout(step,40);return;}
            timer=0;
            if(sampled)report('css_sampled',sampled);
            if(count)report('css_hidden',count);
            if(rounds<2&&!timer)timer=win.setTimeout(start,2500);
        }
        step();
    }
    return {offer};
}
