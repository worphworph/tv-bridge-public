    // Restricted, read-only observation: no attributes, URLs, values, forms, credentials,
    // scripts, styles, hidden content, other documents or arbitrary caller JS are returned.
    const privateObservationSelector="form,input,textarea,select,option,[contenteditable],iframe,frame,object,embed,script,style,noscript,template,[hidden],[aria-hidden='true'],[inert],[role='dialog'],[role='alertdialog'],dialog,[aria-modal='true']";
    const authMarker=/password|passcode|secret|credential|api[ _-]*key|access[ _-]*token|oauth|session[ _-]*id|bearer|authorization|cookie|private[ _-]*key|one.time|credit.card|billing|payment|account[ _-]*number/i;
    const observationTagSet=new Set(["main","article","section","header","footer","nav","aside","h1","h2","h3","h4","h5","h6","p","div","span","ul","ol","li","dl","dt","dd","table","tr","th","td","blockquote","pre","code","a","button","img","figure","figcaption"]);
    function obsPrivate(el){
        let p=el,n=0;
        for(;p&&n<64;p=p.parentElement,n++){
            if(p.matches?.(privateObservationSelector))return true;
            // Attribute contents are inspected only locally as exclusion hints, never returned.
            if(authMarker.test([p.id,p.getAttribute?.("name"),p.getAttribute?.("class"),p.getAttribute?.("aria-label")].filter(Boolean).join(" ").slice(0,1024)))return true;
            const st=getComputedStyle(p);
            if(st.display==="none"||st.visibility!=="visible"||Number(st.opacity)===0)return true;
        }
        return p!==null; // fail closed on abnormally deep ancestry
    }
    const obsSecretPattern=/(?:https?:\/\/|[\w.+-]+@[\w.-]+\.[a-z]{2,}|\b[A-Za-z0-9_-]{24,}\b|\b\d{8,}\b|\b(?:\d[ -]?){13,19}\b)/i;
    function obsRedact(text){
        if(authMarker.test(text)||obsSecretPattern.test(text))return "[redacted]";
        return text.replace(/&/g,"&amp;").replace(/</g,"&lt;").replace(/>/g,"&gt;");
    }
    // Only normalized, selected computed properties. No CSS text, rules, selectors or URLs.
    const obsDisplays=new Set(["none","block","inline","inline-block","flex","inline-flex","grid","inline-grid","table","table-row","table-cell","list-item","contents"]);
    function obsColor(raw){
        const m=String(raw).match(/^rgba?\(\s*(\d{1,3})\s*,\s*(\d{1,3})\s*,\s*(\d{1,3})(?:\s*,\s*(0(?:\.\d+)?|1(?:\.0+)?))?\s*\)$/i);
        if(!m)return null;
        const rgb=m.slice(1,4).map(Number);
        if(rgb.some(n=>n>255))return null;
        return "#"+[...rgb,Math.round((m[4]===undefined?1:Number(m[4]))*255)].map(n=>n.toString(16).padStart(2,"0")).join("").toUpperCase();
    }
    const obsPositions=new Set(["static","relative","absolute","fixed","sticky"]);
    function obsPx(raw,min=0){
        const m=String(raw).match(/^(-?\d+(?:\.\d+)?)px$/);
        const n=m?Number(m[1]):NaN;
        return Number.isFinite(n)&&n>=min&&n<=8192?Math.round(n*10)/10:null;
    }
    function obsStyle(el,tag,ordinal){
        const st=getComputedStyle(el),background=obsColor(st.backgroundColor),color=obsColor(st.color);
        const size=String(st.fontSize).match(/^(\d+(?:\.\d+)?)px$/),fontSize=size?Number(size[1]):-1;
        const weight=Number(st.fontWeight);
        if(!background||!color||!obsDisplays.has(st.display)||!obsPositions.has(st.position)||!Number.isFinite(fontSize)||fontSize<0||fontSize>256||
            !Number.isInteger(weight)||weight<100||weight>900)return null;
        return {ordinal,tag,background,color,display:st.display,font_size_px:Math.round(fontSize*10)/10,font_weight:weight,
            position:st.position,width_px:obsPx(st.width),height_px:obsPx(st.height),margin_top_px:obsPx(st.marginTop,-8192),
            padding_top_px:obsPx(st.paddingTop),gap_px:obsPx(st.rowGap)};
    }
    function obsScripts(){
        const all=document.scripts,result={scanned:0,inline:0,external:0,module:0,async:0,defer:0,same_origin:0,truncated:all.length>256};
        for(let i=0;i<Math.min(all.length,256);i++){
            const script=all[i];result.scanned++;
            if(script.hasAttribute("src")){
                result.external++;
                try {if(new URL(script.src,document.baseURI).origin===location.origin)result.same_origin++;}
                catch(_){}
            }else result.inline++;
            if(String(script.type).toLowerCase()==="module")result.module++;
            if(script.async)result.async++;
            if(script.defer)result.defer++;
        }
        return result;
    }
    function safeDom(req){
        if(!document.body||document.readyState==="loading")return {error:"document_not_ready"};
        if((req.scope!=="viewport"&&req.scope!=="document")||!Number.isInteger(req.max_chars)||req.max_chars<100||req.max_chars>6000)return {error:"invalid_observation"};
        const modals=document.querySelectorAll('dialog[open],[role="dialog"],[role="alertdialog"],[aria-modal="true"]');
        if(modals.length>128||Array.from(modals).some(el=>visible(el,true)))return {error:"document_unavailable"};
        const viewport=req.scope==="viewport",max=req.max_chars;
        const walker=document.createTreeWalker(document.body,NodeFilter.SHOW_ELEMENT);
        const css=req.include_css===true?{samples:[],stylesheets:Math.min(document.styleSheets.length,4000),truncated:document.styleSheets.length>4000}:null;
        let scanned=0,nodes=0,markup="",truncated=false;
        while(walker.nextNode()){
            if(++scanned>4000){truncated=true;break;}
            const el=walker.currentNode,tag=String(el.localName||"").toLowerCase();
            if(!observationTagSet.has(tag)||obsPrivate(el)||!visible(el,viewport))continue;
            if(viewport&&hitState(el)!=="accessible")continue;
            let raw="";
            // Own rendered text only, never textContent of an ancestor or input attributes.
            for(const child of el.childNodes||[]){
                if(child.nodeType!==Node.TEXT_NODE)continue;
                if(raw.length>=240)break;
                raw+=" "+String(child.nodeValue||"").slice(0,240-raw.length);
            }
            const safe=obsRedact(clean(raw,240));
            if(!safe&&tag!=="img")continue;
            const line="<"+tag+">"+safe+"</"+tag+">\n";
            if(markup.length+line.length>max){truncated=true;break;}
            markup+=line;nodes++;
            if(css){
                if(css.samples.length>=8)css.truncated=true;
                else {
                    const sample=obsStyle(el,tag,nodes);
                    if(sample)css.samples.push(sample);else css.truncated=true;
                }
            }
        }
        const result={scope:req.scope,markup,nodes,truncated};
        if(css){css.truncated=css.truncated||truncated;result.css=css;}
        if(req.include_scripts===true)result.scripts=obsScripts();
        return result;
    }
    function safeCapture(){
        if(!document.body||document.readyState==="loading"||document.fullscreenElement)return {safe:false};
        // The entire native window is requested. Refuse rather than mask uncertain pixels.
        // Any visible interactive form, embedded page, protected/player/canvas or modal is unsafe.
        const blocked=document.querySelectorAll("form,input,textarea,select,[contenteditable],iframe,frame,object,embed,video,audio,canvas,dialog[open],[role='dialog'],[role='alertdialog'],[aria-modal='true']");
        if(blocked.length>256)return {safe:false};
        for(const el of blocked)if(visible(el,true)||((el.localName==="video"||el.localName==="audio")&&!el.paused))return {safe:false};
        const elements=document.createTreeWalker(document.body,NodeFilter.SHOW_ELEMENT);
        let elementCount=0;
        while(elements.nextNode()){
            if(++elementCount>4000)return {safe:false};
            const el=elements.currentNode;
            if(visible(el,true)&&(el.shadowRoot||String(el.localName||"").includes("-")||obsPrivate(el)))return {safe:false};
        }
        const walker=document.createTreeWalker(document.body,NodeFilter.SHOW_TEXT);
        let scanned=0,total=0;
        while(walker.nextNode()){
            if(++scanned>4000)return {safe:false};
            const node=walker.currentNode,el=node.parentElement;
            if(!el||!visible(el,true))continue;
            if(obsPrivate(el))return {safe:false};
            const raw=String(node.nodeValue||"");total+=raw.length;
            if(total>24000||authMarker.test(raw)||obsSecretPattern.test(raw))return {safe:false};
        }
        return {safe:true,document_id:documentId};
    }
