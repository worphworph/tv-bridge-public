// Normalize both legacy and current uBO computed-style operator syntax.
// No arbitrary pseudo-element or property expressions.
function tvBridgeParseComputedCss(type,arg) {
    if(typeof arg!=='string'||arg.length>512)return null;
    let pseudo=type==='matches-css-before'?'::before':type==='matches-css-after'?'::after':null;
    if(type==='matches-css'){
        const prefix=/^\s*(before|after)\s*,\s*/.exec(arg);
        if(prefix){pseudo='::'+prefix[1];arg=arg.slice(prefix[0].length);}
    }else if(!pseudo)return null;
    const i=arg.indexOf(':');if(i<1)return null;
    const property=arg.slice(0,i).trim(),value=arg.slice(i+1).trim();
    if(!/^[a-z-]{1,40}$/.test(property)||!value)return null;
    return {pseudo,property,value};
}
// Brave 0.13 structured procedural filters, not arbitrary JavaScript.
// Bounded, reversible marker-based effects; CSS is parsed by the rendering engine.
function tvBridgeRustProcedural(doc, encoded, report) {
    if (!doc.defaultView || !Array.isArray(encoded) || !encoded.length) return;
    const win=doc.defaultView, sink=tvBridgeCosmeticStyles(doc);
    const base='data-tvbridge-proc-'+Math.random().toString(36).slice(2);
    const stats={accepted:0,unsupported:0,limited:0,passes:0,matched:0};
    const rules=[];
    function selector(s) {
        if (typeof s!=='string'||!s.trim()||s.length>512||/[{}\x00-\x1f]/.test(s)) return null;
        try { doc.createElement('div').matches(s);return s; } catch (_) { return null; }
    }
    // Literal text and a deliberately limited linear regex dialect.
    // Support anchors and .* (including R.*E.*K.*L.*A.*M.*A), never run
    // arbitrary regular expressions against page text on the UI thread.
    function needle(raw) {
        if(typeof raw!=='string'||!raw.length||raw.length>256)return null;
        if(raw[0]!=='/') return s=>s.includes(raw);
        const end=raw.lastIndexOf('/');
        if(end===0)return null;
        const flags=raw.slice(end+1);
        if(flags!==''&&flags!=='i')return null;
        let p=raw.slice(1,end),start=p.startsWith('^'),finish=p.endsWith('$');
        if(start)p=p.slice(1);
        if(finish)p=p.slice(0,-1);
        const parts=p.split('.*');
        if(parts.length>16||parts.every(x=>!x)||parts.some(x=>/[\\[\]{}()+?*.^$|]/.test(x)))return null;
        const terms=flags==='i'?parts.map(x=>x.toLowerCase()):parts;
        return s=>{
            if(flags==='i')s=s.toLowerCase();
            if(start&&!s.startsWith(terms[0]))return false;
            if(finish&&!s.endsWith(terms[terms.length-1]))return false;
            if(start&&finish&&terms.length===1)return s===terms[0];
            let pos=0,limit=finish?s.length-terms[terms.length-1].length:s.length;
            for(let i=0;i<terms.length;i++){
                if(finish&&i===terms.length-1)return limit>=pos;
                const at=start&&i===0?0:s.indexOf(terms[i],pos);
                if(at<pos||at<0||at+terms[i].length>limit)return false;
                pos=at+terms[i].length;
            }
            return true;
        };
    }
    function text(el) {
        const w=doc.createTreeWalker(el,4);let s='',n,count=0;
        while((n=w.nextNode())){
            if(++count>128||n.data.length>8192-s.length)return null;
            s+=n.data;
        }
        return s;
    }
    function safeTarget(el) {
        return el&&el.isConnected&&el.nodeType===1&&!['HTML','BODY','HEAD','SCRIPT','STYLE','LINK','META'].includes(el.tagName)&&!sink.owns(el);
    }
    const allowedStyle=new Set(['display','visibility','opacity','height','min-height','max-height','width','min-width','max-width','margin','margin-top','margin-bottom','margin-left','margin-right','padding','padding-top','padding-bottom','padding-left','padding-right']);
    function effect(action) {
        if(action==null)return 'display:none!important';
        if(action.type!=='style'||typeof action.arg!=='string'||action.arg.length>512||/[{}@\\]/.test(action.arg))return null;
        const parsed=doc.createElement('div').style;parsed.cssText=action.arg;
        const raw=action.arg.split(';').map(x=>x.trim()).filter(Boolean);
        if(!raw.length||!parsed.length||raw.length>16||parsed.length>24)return null;
        if(raw.some(d=>{const i=d.indexOf(':');return i<1||!allowedStyle.has(d.slice(0,i).trim().toLowerCase());}))return null;
        const out=[];
        for(let i=0;i<parsed.length;i++){
            const name=parsed[i],v=parsed.getPropertyValue(name);
            if(!allowedStyle.has(name)||!v||/url\s*\(|var\s*\(|expression\s*\(/i.test(v))return null;
            out.push(name+':'+v+'!important');
        }
        return out.join(';');
    }
    // Each continuation has bounded fan-out. Do not reinterpret ambiguous
    // selectors or execute general XPath expressions on the renderer thread.
    const MAX_BRANCH=64;
    function relativeCss(raw) {
        if(!raw||raw.length>512||raw.includes(',')||/[\x00-\x1f{}\\]/.test(raw))return null;
        const trimmed=raw.trim(),lead=trimmed[0];
        if(lead==='>'||lead==='+'||lead==='~'||raw.startsWith(' ')){
            const relation=['>','+','~'].includes(lead)?lead:' ';
            const suffix=relation===' '?trimmed:trimmed.slice(1).trim();
            // Only a single, non-pseudo compound in relative positions.
            // This avoids escaping the current subject through nested selectors.
            if(!/^(?:[a-zA-Z][\w-]*|\*)?(?:[.#][\w-]+|\[[a-zA-Z_][\w-]*(?:=["'][\w -]+["'])?\])*$/.test(suffix)||!suffix)return null;
            const s=selector(suffix);if(!s)return null;
            return el=>{
                if(relation==='+')return el.nextElementSibling?.matches(s)?el.nextElementSibling:null;
                if(relation==='~'){
                    const out=[];let visits=0;
                    for(let p=el.nextElementSibling;p;p=p.nextElementSibling){
                        if(++visits>256)return [];
                        if(p.matches(s)){out.push(p);if(out.length>MAX_BRANCH)return [];}
                    }
                    return out;
                }
                const out=[];
                if(relation==='>'){
                    if(el.children.length>256)return [];
                    for(const p of el.children)if(p.matches(s)){out.push(p);if(out.length>MAX_BRANCH)return [];}
                    return out;
                }
                const walker=doc.createTreeWalker(el,1);let p,visits=0;
                while((p=walker.nextNode())){
                    if(++visits>512)return [];
                    if(p.matches(s)){out.push(p);if(out.length>MAX_BRANCH)return [];}
                }
                return out;
            };
        }
        // A continuation such as .sponsored or [data-ad] filters the subject itself.
        if(!/^(?:[.#][\w-]+|\[[a-zA-Z_][\w-]*(?:=["'][\w -]+["'])?\])+$/.test(trimmed))return null;
        const s=selector(trimmed);return s?(el=>el.matches(s)?el:null):null;
    }
    function xpath(raw){
        if(/^\.\.(?:\/\.\.){0,11}$/.test(raw)){
            const n=raw.split('/').length;
            return el=>{for(let i=0;i<n&&el;i++)el=el.parentElement;return el;};
        }
        const m=/^ancestor::([A-Za-z][\w-]*|\*)\[(1|2|3|4|5|6|7|8|9|10|11|12)\]$/.exec(raw);
        if(!m)return null;
        const tag=m[1].toLowerCase(),n=+m[2];
        return el=>{
            let found=0;
            for(let p=el.parentElement,i=0;p&&i<12;p=p.parentElement,i++){
                if((tag==='*'||p.localName===tag)&&++found===n)return p;
            }
            return null;
        };
    }
    function compile(raw) {
        if(typeof raw!=='string'||raw.length>4096)return null;
        let rule;try{rule=JSON.parse(raw);}catch(_){return null;}
        const ops=rule&&rule.selector;
        if(!Array.isArray(ops)||!ops.length||ops.length>8||ops[0].type!=='css-selector')return null;
        const first=selector(ops[0].arg),css=effect(rule.action);
        if(!first||!css||['*','html','body',':root'].includes(first.trim().toLowerCase()))return null;
        const tasks=[];
        for(const op of ops.slice(1)){
            if(!op||typeof op.arg!=='string')return null;
            const arg=op.arg;
            if(op.type==='css-selector'){
                const task=relativeCss(arg);if(!task)return null;tasks.push(task);
            }else if(op.type==='xpath'){
                const task=xpath(arg);if(!task)return null;tasks.push(task);
            }else if(op.type==='has-text'){
                const test=needle(arg);if(!test)return null;
                tasks.push(el=>{const s=text(el);return s!==null&&test(s)?el:null;});
            }else if(op.type==='min-text-length'){
                if(!/^\d{1,4}$/.test(arg)||+arg>8192)return null;
                tasks.push(el=>{const s=text(el);return s!==null&&s.length>=+arg?el:null;});
            }else if(op.type==='upward'){
                if(/^\d+$/.test(arg)){
                    const n=+arg;if(n<1||n>12)return null;
                    tasks.push(el=>{for(let i=0;i<n&&el;i++)el=el.parentElement;return el;});
                }else{
                    const s=selector(arg);if(!s)return null;
                    tasks.push(el=>{let p=el.parentElement;for(let i=0;p&&i<12;i++,p=p.parentElement)if(p.matches(s))return p;return null;});
                }
            }else if(['matches-css','matches-css-before','matches-css-after'].includes(op.type)){
                const match=tvBridgeParseComputedCss(op.type,arg);
                if(!match)return null;
                const test=needle(match.value);if(!test)return null;
                tasks.push(el=>{const v=win.getComputedStyle(el,match.pseudo).getPropertyValue(match.property);return v.length<=8192&&test(v)?el:null;});
            }else if(op.type==='matches-path'){
                const test=needle(arg);if(!test)return null;
                tasks.push(el=>test(win.location.pathname+win.location.search)?el:null);
            }else if(op.type==='matches-attr'){
                const i=arg.indexOf('='),name=i<0?arg:arg.slice(0,i);
                if(!/^[A-Za-z_:][A-Za-z0-9_:. -]{0,63}$/.test(name)||name.includes(' '))return null;
                const value=i<0?null:arg.slice(i+1);
                const test=value===null?null:needle(value);
                if(value!==null&&!test)return null;
                tasks.push(el=>{const v=el.getAttribute(name);return v!==null&&v.length<=8192&&(!test||test(v))?el:null;});
            }else return null; // Unrecognized operators and destructive actions remain unsupported.
        }
        return {first,tasks,css,marked:new Set()};
    }
    for(const raw of encoded.slice(0,96)){
        const r=compile(raw);
        if(!r){stats.unsupported++;continue;}
        r.mark=base+'-'+rules.length;rules.push(r);
        sink.add('['+r.mark+']{'+r.css+'}');
    }
    stats.accepted=rules.length;stats.limited+=Math.max(0,encoded.length-96);
    const last={accepted:0,unsupported:0,limited:0,passes:0,matched:0};
    function emitStats(){
        if(!report)return;
        for(const [key,kind] of [['accepted','proc_accepted'],['unsupported','proc_unsupported'],['limited','proc_limited'],['passes','proc_passes'],['matched','proc_marks']]){
            const delta=stats[key]-last[key];
            if(delta>0){last[key]=stats[key];report(kind,delta);}
        }
    }
    emitStats();
    if(!rules.length)return stats;
    let dirty=true,timer=0,work=null,stopped=false,visits=0;
    function schedule(){
        if(!timer&&!stopped&&!doc.hidden&&(dirty||work))timer=win.setTimeout(run,work?40:180);
    }
    function finishRule(r,seen,complete){
        if(complete){
            for(const el of r.marked)if(!seen.has(el))el.removeAttribute(r.mark);
        }else for(const el of r.marked)if(el.isConnected)seen.add(el);
        r.marked=seen;
    }
    function run(){
        timer=0;if(stopped||doc.hidden)return;
        sink.attach();
        if(!work){dirty=false;work={rule:0,nodes:null,index:0,seen:null};}
        const start=win.performance.now();let steps=0;
        while(work&&steps++<120&&win.performance.now()-start<7){
            const r=rules[work.rule];
            if(!r){stats.passes++;work=null;break;}
            if(!work.nodes){
                try{work.nodes=doc.querySelectorAll(r.first);}catch(_){work.rule++;continue;}
                if(work.nodes.length>2500){stats.limited++;work.nodes=null;work.rule++;continue;}
                work.index=0;work.seen=new Set();
            }
            if(work.index>=work.nodes.length){finishRule(r,work.seen,true);work.nodes=null;work.rule++;continue;}
            if(++visits>60000){stats.limited++;observer.disconnect();stopped=true;work=null;emitStats();return;}
            const initial=work.nodes[work.index++];
            try{
                let candidates=[initial],branchLimited=false;
                for(const task of r.tasks){
                    const next=new Set();
                    for(const el of candidates){
                        if(!safeTarget(el))continue;
                        const result=task(el);
                        for(const node of Array.isArray(result)?result:[result]){
                            if(safeTarget(node))next.add(node);
                            if(next.size>MAX_BRANCH){branchLimited=true;break;}
                        }
                        if(branchLimited)break;
                    }
                    if(branchLimited){stats.limited++;candidates=[];break;}
                    candidates=[...next];
                    if(!candidates.length)break;
                }
                for(const el of candidates){
                    if(!safeTarget(el)||work.seen.size>=1000)continue;
                    work.seen.add(el);
                    if(!el.hasAttribute(r.mark)){el.setAttribute(r.mark,'');stats.matched++;}
                }
            }catch(_){}
        }
        if(!work)emitStats();
        schedule();
    }
    function changed(){dirty=true;schedule();}
    const observer=new win.MutationObserver(records=>{
        if(records.some(m=>!sink.owns(m.target)&&!(m.type==='attributes'&&m.attributeName.startsWith(base))))changed();
    });
    observer.observe(doc,{subtree:true,childList:true,characterData:true,attributes:true});
    doc.addEventListener('visibilitychange',schedule);
    win.addEventListener('popstate',changed);
    if(win.navigation)win.navigation.addEventListener('navigate',changed);
    win.addEventListener('pagehide',e=>{if(!e.persisted){stopped=true;observer.disconnect();if(timer)win.clearTimeout(timer);}});
    schedule();
    return stats;
}
