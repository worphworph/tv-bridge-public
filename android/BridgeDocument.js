// Fixed top-frame request/reply in the built-in extension. No eval or periodic extraction; a short-lived cursor observes invalidating mutations only.
if (window === window.top && /^https?:$/.test(location.protocol)) {
    const excluded="script,style,noscript,template,textarea,input,select,option,[contenteditable],[hidden],[aria-hidden='true']";
    // Traverse open shadow trees only; never enter a different document or closed root.
    const composedParent=el=>el.parentElement||el.getRootNode?.()?.host||null;
    function closestComposed(el,selector){
        for(let node=el,depth=0;node&&depth<64;node=composedParent(node),depth++)
            if(node.matches?.(selector))return node;
        // Retain ordinary closest semantics (including synthetic test DOMs).
        return el.closest?.(selector)||null;
    }
    function openWalker(root){
        const stack=[document.createTreeWalker(root,NodeFilter.SHOW_ELEMENT)];
        return {currentNode:null,nextNode(){
            while(stack.length){
                const walker=stack[stack.length-1];
                if(!walker.nextNode()){stack.pop();continue;}
                const el=walker.currentNode;
                if(el.shadowRoot&&stack.length<16)stack.push(document.createTreeWalker(el.shadowRoot,NodeFilter.SHOW_ELEMENT));
                this.currentNode=el;return true;
            }
            return false;
        }};
    }
    function labelledBy(el){
        const ids=(el.getAttribute("aria-labelledby")||"").trim().split(/\s+/).filter(Boolean).slice(0,4);
        const root=el.getRootNode?.()||document;
        return ids.map(id=>root.getElementById?.(id)?.textContent||"").join(" ").slice(0,240);
    }
    const sensitive=el=>{
        const t=(el.getAttribute("type")||"").toLowerCase();
        const descriptor=[el.getAttribute("name"),el.id,el.getAttribute("aria-label"),labelledBy(el),el.getAttribute("placeholder"),
            el.labels&&Array.from(el.labels).slice(0,2).map(x=>x.textContent).join(" ")].filter(Boolean).join(" ");
        return ["password","hidden","file"].includes(t) ||
            /password|passcode|passwd|secret|api[ _-]*key|otp|one.time|credit.card|card.number|cvv|cvc|security.code|token|pin.code/i.test(descriptor) ||
            /password|one-time-code|cc-|transaction-|webauthn/i.test(el.getAttribute("autocomplete")||"");
    };
    const clean=(v,n)=>String(v||"").replace(/\s+/g," ").trim().slice(0,n);
    const geometry=el=>{
        if(!el||!el.isConnected||closestComposed(el,"[hidden],[aria-hidden='true'],[inert]"))return null;
        const style=getComputedStyle(el);
        if(style.display==="none"||style.visibility!=="visible"||Number(style.opacity)===0)return null;
        const r=el.getBoundingClientRect();
        return r.width>0&&r.height>0?r:null;
    };
    const inViewport=r=>r.right>0&&r.bottom>0&&r.left<innerWidth&&r.top<innerHeight;
    const visible=(el,viewport)=>{
        const r=geometry(el);
        return !!r&&(!viewport||inViewport(r));
    };
    // Bounded hit testing: DOM presence is not proof of accessibility.
    function hitState(el,rect=geometry(el)){
        if(!rect||!inViewport(rect))return "offscreen";
        if(typeof document.elementFromPoint!=="function")return "unknown";
        const left=Math.max(0,rect.left),right=Math.min(innerWidth,rect.right),
            top=Math.max(0,rect.top),bottom=Math.min(innerHeight,rect.bottom);
        for(const fraction of [0.5,0.25,0.75]){
            const x=left+(right-left)*fraction,y=(top+bottom)/2;
            let hit=document.elementFromPoint(x,y);
            // Retargeted hits can point at a shadow host. Descend only through
            // open roots and require the actual target or its composed child.
            for(let n=0;hit?.shadowRoot&&n<16;n++){
                const next=hit.shadowRoot.elementFromPoint?.(x,y);
                if(!next||next===hit)break;
                hit=next;
            }
            for(let node=hit,n=0;node&&n<64;node=composedParent(node),n++)
                if(node===el||el.contains?.(node))return "accessible";
        }
        return "obscured";
    }
    const customChoice=el=>{
        const role=el.getAttribute("role");
        if(role==="option")return !!el.closest("[role='listbox']");
        if(["menuitem","menuitemcheckbox","menuitemradio"].includes(role))
            return !!el.closest("[role='menu']");
        return false;
    };
    const label=el=>clean(el.getAttribute("aria-label")||labelledBy(el)||el.getAttribute("title")||
        (el.labels&&Array.from(el.labels).slice(0,2).map(x=>x.textContent).join(" "))||
        el.getAttribute("placeholder")||((el.matches("button,a,summary,[role='button'],[role='link']")||customChoice(el))?el.innerText:"")||el.getAttribute("alt"),120);
    const canFill=el=>!sensitive(el)&&!el.disabled&&!el.readOnly&&!closestComposed(el,"[aria-disabled='true'],fieldset[disabled]")&&
        (el instanceof HTMLTextAreaElement||el instanceof HTMLInputElement&&["text","search","email","url","tel","number"].includes(el.type));
    const canClick=el=>!sensitive(el)&&!el.disabled&&el.getAttribute("aria-disabled")!=="true"&&
        (el.matches("a[href],button,summary,input[type='button'],input[type='submit'],input[type='checkbox'],input[type='radio'],[role='button'],[role='link'],[role='checkbox']")||customChoice(el))&&
        !closestComposed(el,"[aria-disabled='true'],fieldset[disabled]");
    const downloadUrl=el=>{if(!(el instanceof HTMLAnchorElement))return null;try{const u=new URL(el.href);return /^https?:$/.test(u.protocol)&&!u.username&&!u.password&&u.href.length<=2048?u.href:null;}catch{return null;}};
    const canSelect=el=>el instanceof HTMLSelectElement&&!el.multiple&&!el.disabled&&!closestComposed(el,'fieldset[disabled]')&&!sensitive(el);
    const canCheck=el=>el instanceof HTMLInputElement&&["checkbox","radio"].includes(el.type)&&!el.disabled&&!el.closest("fieldset[disabled]")&&!sensitive(el);
    const optionsFor=el=>Array.from(el.options).slice(0,24).map((o,index)=>({index,label:clean(o.label||o.textContent,100),disabled:!!(o.disabled||o.closest("optgroup[disabled]")),selected:!!o.selected}));
    let snapshot=null,reading=null,pendingObservation=null;
    // Keep article speech separate from the general page inspection used for navigation.
    const articleNoise=excluded+",nav,aside,footer,button,summary,form,[role='navigation'],[role='menu'],[role='menubar'],[role='tablist'],[role='toolbar'],[role='dialog'],[role='banner'],[role='contentinfo'],[role='complementary'],[role='button'],[aria-modal='true'],[inert],.mw-editsection,.mw-indicators,.mw-references-wrap,.references,.reference,.reflist,.navbox,.vertical-navbox,.infobox,.toc,.vector-toc,.vector-page-toolbar,.vector-page-titlebar,.mw-portlet,.hatnote,.metadata,.ambox,.noprint,.mw-jump-link,.catlinks,.shortdescription,.sidebar,.cookie-banner,.cookie-consent,.breadcrumbs,.breadcrumb,.share-buttons,.social-share,.related-posts,.advertisement";
    const articleBlock="p,h1,h2,h3,h4,h5,h6,blockquote,li,dt,dd,pre";
    function articleRoot(){
        // MediaWiki's main landmark also contains discussion/edit tabs. Prefer the actual parser output.
        if(/(^|\.)wikipedia\.org$/i.test(location.hostname||"")){
            const wiki=document.querySelector("#mw-content-text .mw-parser-output")||
                document.querySelector("#bodyContent .mw-parser-output")||
                document.querySelector("#mw-content-text");
            if(wiki&&wiki.isConnected&&visible(wiki,false))return wiki;
        }
        const selector="article,[itemprop='articleBody'],[role='main'],main,.article-body,.article-content,.entry-content,.post-content,.story-body,#content";
        const candidates=typeof document.querySelectorAll==="function"?Array.from(document.querySelectorAll(selector)).slice(0,24):[];
        const start=performance.now();
        let best=null,bestScore=0;
        for(const el of candidates){
            if(performance.now()-start>100)break;
            if(!visible(el,false)||el.closest(articleNoise))continue;
            let chars=0,paragraphs=0;
            for(const p of Array.from(el.querySelectorAll("p,blockquote")).slice(0,60)){
                if(performance.now()-start>100)break;
                if(p.closest(articleNoise)||!visible(p,false))continue;
                const n=String(p.textContent||"").trim().length;
                if(n>=50){chars+=Math.min(n,1500);paragraphs++;}
            }
            // Semantic article bodies win ties against a larger main wrapper.
            const score=chars+paragraphs*80+(el.matches("article,[itemprop='articleBody'],.article-body,.article-content,.entry-content,.post-content,.story-body")?250:0);
            if(chars>0&&score>bestScore){best=el;bestScore=score;}
        }
        return best||document.querySelector("article")||document.querySelector("main")||document.body;
    }
    function stopReading(){
        if(reading){reading.observer.disconnect();clearTimeout(reading.timer);reading=null;}
    }
    // A cursor is bound to this document, URL and DOM generation. No extraction
    // between explicit read requests. Stop rather than mix different revisions.
    function readPage(req){
        if(!document.body)throw Error("document_not_ready");
        if(!req.cursor){
            stopReading();
            const article=req.scope==="article";
            const root=article?articleRoot():document.body;
            const r={id:makeId(),url:location.href,root,article,walker:document.createTreeWalker(root,NodeFilter.SHOW_TEXT),pending:"",nodes:0,pages:0,chars:0,changed:false,done:false};
            r.observer=new MutationObserver(()=>{r.changed=true;});
            r.observer.observe(root,{subtree:true,childList:true,characterData:true,attributes:true,attributeFilter:["hidden","aria-hidden","style","class"]});
            r.timer=setTimeout(()=>{if(reading===r)stopReading();},120000);
            reading=r;
        }
        const r=reading;
        if(!r||r.url!==location.href||(req.cursor&&req.cursor!==r.id)||!r.root.isConnected||r.changed||r.observer.takeRecords().length){stopReading();throw Error("cursor_expired");}
        const max=Math.min(6000,Math.max(100,Number(req.max_chars)||4000)),start=performance.now();
        let text="",visited=0;
        while(text.length<max&&r.nodes<50000&&visited<4000&&performance.now()-start<100){
            if(r.pending){
                const n=Math.min(max-text.length,r.pending.length);
                text+=r.pending.slice(0,n);r.pending=r.pending.slice(n);
                continue;
            }
            if(!r.walker.nextNode()){r.done=true;break;}
            r.nodes++;visited++;
            const node=r.walker.currentNode,el=node.parentElement;
            if(!el||el.closest(r.article?articleNoise:excluded)||!visible(el,false))continue;
            if(r.article&&!el.closest(articleBlock))continue;
            const value=String(node.nodeValue||"").replace(/\s+/g," ").trim();
            if(value)r.pending=(r.chars+text.length>0?"\n":"")+value;
        }
        // Bound the wire representation too, preserving any clipped suffix for the next request.
        const encoder=new TextEncoder();
        let end=text.length;
        while(end>0&&encoder.encode(JSON.stringify(text.slice(0,end))).length>24000)end=Math.floor(end*0.8);
        if(end<text.length){r.pending=text.slice(end)+r.pending;text=text.slice(0,end);r.done=false;}
        r.pages++;r.chars+=text.length;
        const limit=!r.done&&(r.pages>=30||r.nodes>=50000);
        const more=!r.done&&!limit;
        const out={text,scope:r.root===document.body?"page":"article",page:r.pages,has_more:more,limit_reached:limit,cursor:more?r.id:null};
        const lang=String(document.documentElement?.lang||"").toLowerCase().split(/[-_]/)[0];
        if(lang==="pl"||lang==="en")out.language=lang;
        if(!more)stopReading();
        return out;
    }
    // Locate an explicitly given visible text fragment, including adjacent inline nodes.
    // No hidden fields/selection history; bounded scan and exact single match.
    function copyFragment(req){
        if(typeof req.text!=="string"||!req.text.trim()||req.text.length>4000||typeof req.select!=="boolean")throw Error("element_not_supported");
        const needle=req.text.replace(/\s+/g," ").trim();
        if(!needle)throw Error("element_not_supported");
        const start=performance.now(),walker=document.createTreeWalker(document.body,NodeFilter.SHOW_TEXT);
        let buffer="",map=[],count=0,priorBlock=null,complete=false;
        while(count++<4000&&buffer.length<64000&&performance.now()-start<100){
            if(!walker.nextNode()){complete=true;break;}
            const node=walker.currentNode,el=node.parentElement;
            if(!el||el.closest(excluded)||!visible(el,false)||sensitive(el))continue;
            const block=el.closest("p,li,h1,h2,h3,h4,h5,h6,blockquote,div,section,article");
            if(priorBlock&&priorBlock!==block&&buffer&&!buffer.endsWith(" ")){buffer+=" ";map.push(null);}
            priorBlock=block;
            const raw=String(node.nodeValue||"");
            for(let i=0;i<raw.length&&buffer.length<64000;i++){
                const ch=raw[i];
                if(/\s/.test(ch)){if(buffer&&!buffer.endsWith(" ")){buffer+=" ";map.push({node,offset:i});}}
                else {buffer+=ch;map.push({node,offset:i});}
            }
        }
        if(!complete)throw Error("search_limited");
        const at=buffer.indexOf(needle);
        if(at<0)throw Error("element_not_found");
        if(buffer.indexOf(needle,at+1)>=0)throw Error("ambiguous_element");
        if(req.select){
            const first=map[at],last=map[at+needle.length-1];
            if(!first||!last||!first.node.isConnected||!last.node.isConnected)throw Error("element_changed");
            const range=document.createRange();range.setStart(first.node,first.offset);range.setEnd(last.node,last.offset+1);
            const selection=window.getSelection();if(!selection)throw Error("element_not_supported");
            selection.removeAllRanges();selection.addRange(range);
        }
        return {text:needle,selected:req.select};
    }
    const makeId=()=>Array.from(crypto.getRandomValues(new Uint8Array(16)),v=>v.toString(16).padStart(2,"0")).join("");
    const documentId=makeId();
    // One bounded semantic layout snapshot, using the same live document and
    // element handles as inspect. Coordinates are CSS pixels relative to the
    // current viewport, not guessed from DOM order or screen pixels.
    const layoutTags=new Set(["main","nav","aside","header","footer","section","article","form","fieldset","details","dialog","ul","ol","li","table","tr","h1","h2","h3","h4","h5","h6"]);
    const layoutRoles=new Set(["main","navigation","complementary","banner","contentinfo","region","article","form","group","list","listitem","menu","menubar","listbox","tablist","toolbar","dialog","alertdialog","heading","row","table"]);
    function layoutKind(el){
        const tag=el.tagName?.toLowerCase()||"",role=el.getAttribute?.("role")||"";
        if(layoutRoles.has(role))return role;
        if(layoutTags.has(tag))return tag;
        // Many sites use generic containers rather than HTML landmarks.
        // Recognize a locally headed group without relying on site-specific selectors.
        if(tag==="div"){
            const children=el.children;
            for(let i=0;i<Math.min(children?.length||0,8);i++)
                if(/^h[1-6]$/i.test(children[i].tagName||"")||children[i].getAttribute?.("role")==="heading")return "group";
        }
        return null;
    }
    function layoutRect(r){
        return r?[r.left,r.top,r.width,r.height].map(v=>Math.round(v)):null;
    }
    function layoutName(el,kind){
        const explicit=el.getAttribute("aria-label")||labelledBy(el)||el.getAttribute("title");
        if(explicit)return clean(explicit,100);
        if(/^h[1-6]$/.test(kind)||kind==="heading")return clean(el.innerText||el.textContent,100);
        // Direct heading/legend describes a section without reading all of its contents.
        const children=el.children;
        for(let i=0;i<Math.min(children?.length||0,12);i++){
            const child=children[i],tag=child.tagName?.toLowerCase()||"";
            if((/^h[1-6]$/.test(tag)||tag==="legend"||tag==="summary"||child.getAttribute?.("role")==="heading")&&visible(child,false))
                return clean(child.innerText||child.textContent,100);
        }
        // Common article headers nest their heading one level deeper.
        for(let i=0;i<Math.min(children?.length||0,12);i++){
            const child=children[i];
            if(child.tagName?.toLowerCase()!=="header")continue;
            for(let j=0;j<Math.min(child.children?.length||0,12);j++){
                const h=child.children[j];
                if(/^h[1-6]$/i.test(h.tagName||"")&&visible(h,false))return clean(h.innerText||h.textContent,100);
            }
        }
        return "";
    }
    function documentLayout(root,elements,refs,target,regionRefs){
        const nodes=[],known=new Map(),controls=new Map(),start=performance.now();
        let limited=false,scanned=0;
        function region(el){
            if(!el||el===document.body)return null;
            if(known.has(el))return known.get(el);
            const stack=[];
            let node=el,parent=null;
            for(let depth=0;node&&node!==document.body&&depth<48;node=composedParent(node),depth++){
                if(known.has(node)){parent=known.get(node);break;}
                const kind=layoutKind(node);
                if(kind)stack.push([node,kind]);
                if(node===root)break;
            }
            for(let i=stack.length-1;i>=0;i--){
                const [item,kind]=stack[i];
                if(nodes.length>=48||performance.now()-start>65){limited=true;break;}
                const id=nodes.length+1;
                const row={id,parent,kind,label:layoutName(item,kind),rect:layoutRect(geometry(item))};
                if(/^h[1-6]$/.test(kind))row.level=Number(kind[1]);
                nodes.push(row);known.set(item,id);regionRefs.set(id,{el:item,kind,label:row.label,rect:row.rect});parent=id;
            }
            return parent;
        }
        // Map returned actionable references first, so a large navigation menu
        // cannot starve the context of controls already in the snapshot.
        for(const row of elements){
            const el=refs.get(row.id)?.el;
            if(!el)continue;
            controls.set(el,row);
            row.rect=layoutRect(geometry(el));
            refs.get(row.id).zoomRect=row.rect;
            const parent=region(el);
            if(parent!==null)row.region_id=parent;
            if(row.fill||row.select||row.check){
                row.required=!!el.required||el.getAttribute("aria-required")==="true";
                row.invalid=el.getAttribute("aria-invalid")==="true"||el.validity?.valid===false;
            }
        }
        // Independent budget: include visible headings and content regions
        // even after the interactive scan reaches its 24-control limit.
        if(!target){
            const scan=openWalker(root);
            while(scan.nextNode()){
                if(++scanned>8000||performance.now()-start>65){limited=true;break;}
                const el=scan.currentNode,control=controls.get(el);
                if(control)control.dom_order=scanned;
                if(known.has(el)){nodes[known.get(el)-1].dom_order=scanned;continue;}
                const kind=layoutKind(el);
                if(!kind||!visible(el,true))continue;
                const id=region(el);
                if(known.has(el)&&id!==null)nodes[id-1].dom_order=scanned;
            }
        }
        return {coordinate_space:"viewport_css_pixels",viewport:[innerWidth,innerHeight],scroll:[window.scrollX||0,window.scrollY||0],nodes,limited,scanned:Math.min(scanned,8000)};
    }
    function inspect(req,target=null){
        if(!document.body)throw Error("document_not_ready");
        const max=Math.min(6000,Math.max(100,Number(req.max_chars)||4000));
        const stateOnly=req.action==="state",controlsOnly=stateOnly||req.action==="controls",query=controlsOnly?clean(req.query,120).toLowerCase():"";
        const start=performance.now(),parts=[];let length=0,visited=0,truncated=false;
        const walker=controlsOnly?null:document.createTreeWalker(document.body,NodeFilter.SHOW_TEXT);
        while(walker&&walker.nextNode()){
            if(++visited>6000||performance.now()-start>90||length>=max){truncated=true;break;}
            const node=walker.currentNode,el=node.parentElement;
            if(!el||el.closest(excluded)||!visible(el,false))continue;
            const normalized=String(node.nodeValue||'').replace(/\s+/g,' ').trim();
            const value=normalized.slice(0,Math.max(0,max-length));
            if(value){parts.push(value);length+=value.length+1;}
            if(normalized.length>value.length){truncated=true;break;}
        }
        const selector="a[href],button,summary,input,textarea,select,[role='button'],[role='link'],[role='checkbox'],[role='option'],[role='menuitem'],[role='menuitemcheckbox'],[role='menuitemradio']";
        // Prefer one unambiguously visible, hit-tested modal. Never choose among
        // competing dialogs or traverse embedded documents.
        let modal=null,modalAmbiguous=false;
        if(stateOnly&&!target&&typeof document.querySelectorAll==="function"){
            const possible=document.querySelectorAll("dialog[open],[role='dialog'],[role='alertdialog'],[aria-modal='true']");
            if(possible.length<=12){
                const active=Array.from(possible).filter(el=>visible(el,true)&&hitState(el)==="accessible");
                if(active.length===1)modal=active[0];
                else if(active.length>1)modalAmbiguous=true;
            }else modalAmbiguous=true;
        }
        const elements=[],refs=new Map(),scan=target?{currentNode:target,nextNode:(()=>{let first=true;return ()=>{const value=first;first=false;return value;};})()}:openWalker(modal||document.body);
        // Give element discovery its own bounded time budget. Expensive text extraction
        // must not starve the interactive scan.
        const elementStart=performance.now();
        let candidates=0,offscreen=0,obscured=0,unknownHit=0,frames=0,shadowHosts=0,elementTruncated=false;
        const dialogs=new Set(modal?[modal]:[]);
        while(scan.nextNode()){
            if(++candidates>8000||performance.now()-elementStart>100||elements.length>=24){elementTruncated=true;break;}
            const el=scan.currentNode;
            if(stateOnly){
                if(el.tagName?.toLowerCase()==="iframe"&&visible(el,true))frames++;
                if(el.shadowRoot&&visible(el,true))shadowHosts++;
            }
            if(!el.matches(selector)||sensitive(el))continue;
            const click=canClick(el),fill=canFill(el),select=typeof HTMLSelectElement!=="undefined"&&canSelect(el),check=canCheck(el);if(!click&&!fill&&!select&&!check)continue;
            const name=label(el);
            if(query&&!name.toLowerCase().includes(query))continue;
            const r=geometry(el);
            if(!r)continue;
            if(!inViewport(r)){offscreen++;continue;}
            const hit=hitState(el,r);
            if(hit==="obscured"){obscured++;continue;}
            if(hit==="unknown"){unknownHit++;if(stateOnly)continue;}
            if(stateOnly){
                const dialog=el.closest("dialog[open],[role='dialog'],[role='alertdialog'],[aria-modal='true']");
                if(dialog)dialogs.add(dialog);
            }
            const id=elements.length+1,href=el instanceof HTMLAnchorElement?el.href:null;
            const options=select?optionsFor(el):null;
            // Option identity is retained locally, not exposed as a raw value.
            refs.set(id,{el,name,click,fill,href,select,check,options,optionRefs:select?Array.from(el.options).slice(0,24):null,optionValues:select?Array.from(el.options).slice(0,24).map(o=>o.value):null});
            const row={id,tag:el.tagName.toLowerCase(),label:name,click,fill};
            if(downloadUrl(el))row.download=true;
            if(select){row.select=true;row.options=options;row.options_truncated=el.options.length>24;}
            if(check){row.check=true;row.checked=!!el.checked;row.type=el.type;}
            // No link credentials, queries or fragments in the returned element metadata.
            if(href)try{const u=new URL(href);if(/^https?:$/.test(u.protocol)&&!u.username&&!u.password)row.href=(u.origin+u.pathname).slice(0,300);}catch{}
            elements.push(row);
        }
        const snapshot_id=makeId();
        snapshot={id:snapshot_id,url:location.href,body:document.body,until:Date.now()+60000,refs};
        const out={snapshot_id,document_id:documentId,url:location.href.slice(0,2048),url_truncated:location.href.length>2048,title:clean(document.title,200),text:parts.join("\n").slice(0,max),truncated,elements,element_scan:{scope:modal?'active_dialog':'viewport',scanned:Math.min(candidates,8000),offscreen,obscured,unknown_hit:unknownHit,limited:elementTruncated}};
        snapshot.regions=new Map();
        out.layout=documentLayout(modal||document.body,elements,refs,target,snapshot.regions);
        if(stateOnly&&req.vault==="yes"&&!modal&&!modalAmbiguous)out.protected_fields=protectedFields();
        if(controlsOnly){delete out.text;delete out.truncated;}
        if(stateOnly){
            out.ready=document.readyState!=="loading";
            out.dialogs=Array.from(dialogs).slice(0,4).map(el=>({role:clean(el.getAttribute("role"),40)||"dialog",label:clean(el.getAttribute("aria-label")||el.getAttribute("title"),120)}));
            // Bounded metadata only. Never return child text or full frame URLs,
            // and never assume a cross-origin frame is readable.
            const inventory=[];
            const frameNodes=document.querySelectorAll("iframe,frame");
            const frameLimit=Math.min(frameNodes.length,64);
            for(let i=0;i<frameLimit&&inventory.length<8;i++){
                const frame=frameNodes[i];
                if(!visible(frame,true))continue;
                const rect=frame.getBoundingClientRect();
                if(!inViewport(rect))continue;
                let origin=null,kind="unknown",access="inaccessible";
                try{
                    const src=frame.getAttribute("src")||"";
                    if(frame.hasAttribute("srcdoc"))kind="srcdoc";
                    else if(!src||src.trim()==="about:blank")kind="about_blank";
                    else{
                        const url=new URL(src,document.baseURI);
                        if(/^https?:$/.test(url.protocol)&&!url.username&&!url.password){
                            kind="http";origin=url.origin.slice(0,200);
                        }else kind="other";
                    }
                    const child=frame.contentDocument;
                    if(child){
                        access="same_origin";
                        const actual=new URL(child.URL);
                        if(/^https?:$/.test(actual.protocol)&&!actual.username&&!actual.password){
                            kind="http";origin=actual.origin.slice(0,200);
                        }
                    }
                }catch{}
                inventory.push({kind,declared_or_readable_origin:origin,access,
                    width:Math.min(16384,Math.max(0,Math.round(rect.width))),
                    height:Math.min(16384,Math.max(0,Math.round(rect.height)))});
            }
            out.frame_hints={visible_iframes:frames,visible_open_shadow_hosts:shadowHosts,scan_limited:elementTruncated,
                inventory,inventory_limited:frameNodes.length>frameLimit||inventory.length===8};
            out.screen_hint=elements.length===0?"visual_inspection_needed":modal?"active_dialog":modalAmbiguous||obscured>0?"overlay_possible":"controls_available";
            if(modalAmbiguous)out.dialog_scope_uncertain=true;
            // A visible human-verification interstitial is a handoff hint, not
            // a signal to interact with the challenge or assume it is solved.
            const challengeTitle=/prove your humanity|verify (that )?you are (a )?human|just a moment|human verification/i.test(document.title||"");
            let challengeFrame=false;
            if(document.querySelectorAll){
                const list=document.querySelectorAll("iframe[src*='recaptcha'],iframe[src*='hcaptcha'],iframe[src*='challenges.cloudflare.com']");
                for(let i=0;i<Math.min(list.length,8);i++)if(visible(list[i],true)&&hitState(list[i])==="accessible"){challengeFrame=true;break;}
            }
            if(challengeTitle||challengeFrame)out.interaction_hint="human_verification_possible";
        }
        const encoder=new TextEncoder();
        while(encoder.encode(JSON.stringify(out)).length>27000&&out.text?.length>0){
            out.text=out.text.slice(0,Math.floor(out.text.length*0.8));out.truncated=true;
        }
        // Keep actionable handles first. Removing trailing structure never
        // leaves a dangling reference in a returned control.
        while(encoder.encode(JSON.stringify(out)).length>27000&&out.layout.nodes.length){
            const removed=out.layout.nodes.pop().id;out.layout.limited=true;snapshot.regions.delete(removed);
            for(const row of out.elements)if(row.region_id===removed)delete row.region_id;
        }
        // Options can be large in aggregate; drop trailing elements with their refs,
        // never issue a handle for an element omitted from the reply.
        while(encoder.encode(JSON.stringify(out)).length>27000&&out.elements.length){
            refs.delete(out.elements.pop().id);out.element_scan.limited=true;
        }
        return out;
    }
    function validateRef(snap,req){
        if(!snap||Date.now()>snap.until||snap.url!==location.href||snap.body!==document.body)throw Error("snapshot_expired");
        const ref=snap.refs.get(req.element_id);
        if(!ref||!visible(ref.el,true)||sensitive(ref.el)||label(ref.el)!==ref.name||
            (ref.href!==null&&ref.el.href!==ref.href))throw Error("element_changed");
        if(hitState(ref.el)==="obscured")throw Error("element_obscured");
        return ref;
    }
    function operate(snap,req){
        const ref=validateRef(snap,req);
        if(req.action==="download"&&ref.click&&canClick(ref.el)){
            const url=downloadUrl(ref.el);
            if(!url||url!==ref.href)throw Error("element_not_supported");
            // Native activity consumes this URL locally, never returns it to MCP.
            return {download_url:url};
        }
        if(req.action==="click"&&ref.click&&canClick(ref.el)){
            ref.el.click();return {state:"input_requested"};
        }
        if(["fill","fill_snippet"].includes(req.action)&&ref.fill&&canFill(ref.el)&&typeof req.text==="string"&&req.text.length<=(req.action==="fill_snippet"?6000:1000)){
            const el=ref.el,proto=el instanceof HTMLTextAreaElement?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;
            Object.getOwnPropertyDescriptor(proto,"value").set.call(el,req.text);
            el.dispatchEvent(new Event("input",{bubbles:true}));el.dispatchEvent(new Event("change",{bubbles:true}));
            return {state:"input_requested",observed:el.isConnected&&el.value===req.text,observation:"field_value"};
        }
        if(req.action==="select"&&ref.select&&canSelect(ref.el)&&Number.isInteger(req.option_index)){
            const el=ref.el,index=req.option_index,o=el.options[index],old=ref.options[index];
            if(!old||!o||o!==ref.optionRefs[index]||o.value!==ref.optionValues[index]||old.label!==clean(o.label||o.textContent,100)||o.disabled||o.closest("optgroup[disabled]"))throw Error("element_changed");
            el.selectedIndex=index;
            el.dispatchEvent(new Event("input",{bubbles:true}));el.dispatchEvent(new Event("change",{bubbles:true}));
            return {state:"input_requested",observed:el.isConnected&&el.options[index]===o&&el.selectedIndex===index,observation:"selected_option"};
        }
        if(req.action==="check"&&ref.check&&canCheck(ref.el)&&["on","off"].includes(req.checked)){
            const el=ref.el,want=req.checked==="on";
            if(el.type==="radio"&&!want)throw Error("element_not_supported");
            if(el.checked!==want)el.click();
            return {state:"input_requested",observed:el.isConnected&&el.checked===want,observation:"checked_state"};
        }
        throw Error("element_not_supported");
    }
    function form(snap,req){
        const items=req.items;
        if(!Array.isArray(items)||items.length<1||items.length>8)throw Error("element_not_supported");
        const ids=new Set();
        // Validate the complete shape before any mutation. Click/submit is deliberately separate.
        for(const item of items){
            if(!item||!Number.isInteger(item.element_id)||ids.has(item.element_id))throw Error("element_not_supported");
            ids.add(item.element_id);
            const ref=validateRef(snap,item);
            const allowed=["fill","fill_snippet"].includes(item.action)?["action","element_id","text"]:item.action==="select"?["action","element_id","option_index"]:item.action==="check"?["action","element_id","checked"]:[];
            if(!allowed.length||Object.keys(item).some(k=>!allowed.includes(k)))throw Error("element_not_supported");
            if(["fill","fill_snippet"].includes(item.action)&&!(ref.fill&&canFill(ref.el)&&typeof item.text==="string"&&item.text.length<=(item.action==="fill_snippet"?6000:1000)))throw Error("element_not_supported");
            if(item.action==="select"&&!(ref.select&&canSelect(ref.el)&&Number.isInteger(item.option_index)&&item.option_index>=0&&item.option_index<24))throw Error("element_not_supported");
            if(item.action==="check"&&!(ref.check&&canCheck(ref.el)&&["on","off"].includes(item.checked)))throw Error("element_not_supported");
        }
        const results=[];
        for(const item of items){
            try{
                if(snapshot!==null||document.readyState==="loading")throw Error("page_changed");
                const result=operate(snap,item);
                results.push({element_id:item.element_id,action:item.action,...result});
                if(!result.observed)break;
            }catch(e){
                results.push({element_id:item.element_id,action:item.action,state:"rejected",error:["snapshot_expired","element_changed","element_not_supported","page_changed"].includes(e.message)?e.message:"document_action_failed"});break;
            }
        }
        // A later field's event handler may invalidate an earlier observed value.
        let observed=results.length===items.length&&results.every(r=>r.observed===true);
        if(observed)try{
            for(const item of items){
                const el=validateRef(snap,item).el;
                if(["fill","fill_snippet"].includes(item.action)&&el.value!==item.text||item.action==="select"&&el.selectedIndex!==item.option_index||item.action==="check"&&el.checked!==(item.checked==="on")){observed=false;break;}
            }
        }catch{observed=false;}
        return {state:"input_requested",observed,results,remaining_items:items.length-results.length,observation:"form_values"};
    }
    // Exact normalized label, full bounded scan, no guessing on duplicates or truncation.
    const targetSelector="a[href],button,summary,input,textarea,select,[role='button'],[role='link'],[role='checkbox'],[role='option'],[role='menuitem'],[role='menuitemcheckbox'],[role='menuitemradio']";
    function findExact(name,tag,operation,viewport=false){
        const scan=openWalker(document.body),start=performance.now();
        let found=null,count=0;
        while(scan.nextNode()){
            if(++count>8000||performance.now()-start>100)throw Error("search_limited");
            const el=scan.currentNode;
            if(!el.matches(targetSelector)||tag&&el.tagName.toLowerCase()!==tag||sensitive(el))continue;
            if(!canClick(el)&&!canFill(el)&&!canSelect(el)&&!canCheck(el))continue;
            if(label(el).toLowerCase()!==name||!visible(el,viewport))continue;
            if(found)throw Error("ambiguous_element");
            found=el;
        }
        if(found&&operation==="click"&&!canClick(found))throw Error("element_not_supported");
        return found;
    }
    // Observation can be a newly visible control OR a newly visible exact status/output.
    // Static text is never an actionable target; existing/ambiguous/hidden text is not proof.
    function findObserved(name){
        const control=findExact(name,null,"locate",true);
        if(control)return {element:control,kind:"new_visible_control"};
        const scan=openWalker(document.body),start=performance.now();
        let found=null,count=0;
        while(scan.nextNode()){
            if(++count>8000||performance.now()-start>100)throw Error("search_limited");
            const el=scan.currentNode;
            if(!el.matches("output,[role='status'],[role='alert'],h1,h2,h3,h4,h5,h6,p")||
                sensitive(el)||closestComposed(el,excluded)||!visible(el,true))continue;
            if(clean(el.innerText,121).toLowerCase()!==name)continue;
            if(found)throw Error("ambiguous_element");
            found=el;
        }
        return found?{element:found,kind:"new_visible_text"}:null;
    }
    function locate(req){
        if(!document.body||document.readyState==="loading"||document.visibilityState!=="visible")throw Error("document_not_ready");
        if(typeof req.label!=="string"||!clean(req.label,120)||req.label.length>120||
            !["locate","click"].includes(req.operation)||req.observe_ms!==undefined&&(req.operation!=="click"||!Number.isInteger(req.observe_ms)||req.observe_ms<200||req.observe_ms>6000)||req.tag!==undefined&&!["a","button","summary","input","textarea","select","div","span","li"].includes(req.tag)||
            req.verify_label!==undefined&&(req.operation!=="click"||typeof req.verify_label!=="string"||!clean(req.verify_label,120)||req.verify_label.length>120)||req.scope!==undefined&&!["document","viewport"].includes(req.scope))throw Error("element_not_supported");
        snapshot=null;pendingObservation=null;
        const body=document.body,url=location.href,name=clean(req.label,120).toLowerCase(),viewport=req.scope==="viewport",el=findExact(name,req.tag,req.operation,viewport);
        if(!el)throw Error("element_not_found");
        const originalHref=el instanceof HTMLAnchorElement?el.href:null;
        const scrolled=!visible(el,true);
        if(scrolled)el.scrollIntoView({block:"center",inline:"nearest",behavior:"instant"});
        // Re-scan before acting: scrolling can trigger lazy DOM replacement.
        if(document.body!==body)return {error:"page_changed",error_stage:"body_replaced",delivery:"not_dispatched"};
        if(location.href!==url)return {error:"page_changed",error_stage:"url_changed_during_locate",delivery:"not_dispatched"};
        if(document.visibilityState!=="visible")return {error:"page_changed",error_stage:"document_hidden",delivery:"not_dispatched"};
        if((scrolled&&findExact(name,req.tag,req.operation,viewport)!==el)||!visible(el,true)||label(el).toLowerCase()!==name||
            (originalHref!==null&&el.href!==originalHref))throw Error("element_changed");
        if(req.operation==="locate"){
            const out=inspect({action:"controls"},el);
            if(out.elements.length!==1)throw Error("element_obscured");
            return {...out,located:true,scrolled};
        }
        if(hitState(el)!=="accessible")throw Error("element_obscured");
        const verifyName=req.verify_label===undefined?null:clean(req.verify_label,120).toLowerCase();
        let absent=false;
        if(verifyName)try{absent=findObserved(verifyName)===null;}catch{}
        if(document.body!==body||location.href!==url||document.visibilityState!=="visible"||!visible(el,true)||!canClick(el)||label(el).toLowerCase()!==name||
            (originalHref!==null&&el.href!==originalHref))return {error:"element_changed",delivery:"not_dispatched"};
        if(hitState(el)!=="accessible")return {error:"element_obscured",delivery:"not_dispatched"};
        // Never retry a click. Synchronous observation is deliberately limited:
        // asynchronous DOM changes/navigation require a later independent read.
        el.click();
        let observed=false,kind="not_verified";
        if(absent&&document.body===body&&location.href===url)try{
            const target=findObserved(verifyName);
            observed=!!target&&hitState(target.element)==="accessible";
            if(observed)kind=target.kind;
        }catch{}
        const result={state:"input_requested",located:true,scrolled,observed,observation:kind};
        // Only a label known absent before the click may be verified asynchronously.
        // The short-lived handle stays bound to this exact document and operation.
        if(req.observe_ms&&absent&&!observed&&document.body===body&&location.href===url){
            const id=makeId();
            pendingObservation={id,body,url,name:verifyName,until:Date.now()+req.observe_ms+1500};
            result.observation_id=id;
        }
        return result;
    }
    function probeObservation(req){
        const p=pendingObservation;
        if(!p||p.id!==req.observation_id||p.body!==document.body||p.url!==location.href||Date.now()>p.until||
            document.visibilityState!=="visible")return {observed:false,status:"expired"};
        try{
            const target=findObserved(p.name);
            if(target&&hitState(target.element)==="accessible"){
                pendingObservation=null;
                return {observed:true,status:target.kind};
            }
        }catch{return {observed:false,status:"uncertain"};}
        return {observed:false,status:"pending"};
    }
    // Do not automatically discard editable data. No field contents are returned.
    // HTTP request method/history is not exposed by this document guard; the
    // browser's native resubmission confirmation must never be auto-accepted.
    function reloadGuard(){
        if(!document.body||document.readyState==="loading"||document.visibilityState!=="visible")
            return {allowed:false,reason:"document_not_ready"};
        const start=performance.now(),scan=document.createTreeWalker(document.body,NodeFilter.SHOW_ELEMENT);
        let count=0;
        while(scan.nextNode()){
            if(++count>8000||performance.now()-start>100)return {allowed:false,reason:"scan_limited"};
            const el=scan.currentNode;
            if(el.shadowRoot||el.tagName?.toLowerCase()==="iframe")
                return {allowed:false,reason:"embedded_editor_unknown"};
            if(el.isContentEditable)return {allowed:false,reason:"editable_content_present"};
            if(el instanceof HTMLInputElement){
                if(el.type==="password"||el.type==="file")return {allowed:false,reason:"sensitive_form_present"};
                if(["checkbox","radio"].includes(el.type)?el.checked!==el.defaultChecked:
                    !["hidden","button","submit","reset","image"].includes(el.type)&&el.value!==el.defaultValue)
                    return {allowed:false,reason:"edited_form"};
            }
            if(el instanceof HTMLTextAreaElement&&el.value!==el.defaultValue)
                return {allowed:false,reason:"edited_form"};
            if(el instanceof HTMLSelectElement){
                const options=Array.from(el.options);
                if(options.length>1000)return {allowed:false,reason:"scan_limited"};
                if(el.multiple?options.some(o=>o.selected!==o.defaultSelected):
                    el.selectedIndex!==(options.reduce((last,o,i)=>o.defaultSelected?i:last,-1)>=0?
                        options.reduce((last,o,i)=>o.defaultSelected?i:last,-1):options.findIndex(o=>!o.disabled&&!o.closest("optgroup[disabled]"))))
                    return {allowed:false,reason:"edited_form"};
            }
        }
        return {allowed:true,document_id:documentId};
    }
    // A dedicated local-only login path. Generic remote fill must never gain password access.
    let loginPlan=null;
    function loginFields(mode="login"){
        if(location.protocol!=="https:"||!document.body||document.readyState==="loading"||document.visibilityState!=="visible")
            throw Error("login_unavailable");
        const start=performance.now(),scan=document.createTreeWalker(document.body,NodeFilter.SHOW_ELEMENT);
        const passwords=[];let count=0;
        while(scan.nextNode()){
            if(++count>8000||performance.now()-start>100)throw Error("login_unavailable");
            const el=scan.currentNode;
            if(el instanceof HTMLInputElement&&el.type==="password"&&visible(el,false)){
                passwords.push(el);if(passwords.length>(mode==="register"?2:1))throw Error("login_ambiguous");
            }
        }
        const pass=passwords[0];
        if(!pass||!pass.form||passwords.some(p=>p.disabled||p.readOnly||p.closest("[aria-disabled='true'],fieldset[disabled]")||
            p.form!==pass.form||(mode==="register"?p.getAttribute("autocomplete")==="current-password":p.getAttribute("autocomplete")==="new-password")||
            p.value!==""||hitState(p)!=="accessible"))throw Error("login_unavailable");
        if(mode==="register"&&!passwords.some(p=>p.getAttribute("autocomplete")==="new-password")&&
            !passwords.some(p=>/confirm|repeat|powtórz|potwierdź/i.test(label(p))))throw Error("login_unavailable");
        const form=pass.form;
        const action=new URL(form.action,location.href);
        if(action.origin!==location.origin||action.protocol!=="https:"||action.username||action.password||
            form.method.toLowerCase()!=="post")throw Error("login_unavailable");
        const controls=Array.from(form.elements);
        if(controls.length>100)throw Error("login_ambiguous");
        // Submit controls may override a form's destination or method; refuse any unsafe override.
        for(const el of controls){
            if(el.hasAttribute("formaction")){
                const target=new URL(el.getAttribute("formaction"),location.href);
                if(target.origin!==location.origin||target.protocol!=="https:"||target.username||target.password)
                    throw Error("login_unavailable");
            }
            if(el.hasAttribute("formmethod")&&el.getAttribute("formmethod").toLowerCase()!=="post")
                throw Error("login_unavailable");
        }
        const users=controls.filter(el=>el instanceof HTMLInputElement&&["text","email"].includes(el.type)&&
            !el.disabled&&!el.readOnly&&!closestComposed(el,"[aria-disabled='true'],fieldset[disabled]")&&!sensitive(el)&&
            hitState(el)==="accessible");
        const explicit=users.filter(el=>["username","email"].includes(el.getAttribute("autocomplete")||""));
        const user=explicit.length===1?explicit[0]:explicit.length===0&&users.length===1?users[0]:null;
        return {form,pass,passwords,user,action:action.href};
    }
    function prepareLogin(req){
        loginPlan=null;
        const mode=req.mode==="register"?"register":"login";
        const fields=loginFields(mode);
        if(req.origin!==location.origin||req.has_username===true&&(!fields.user||fields.user.value!==""))
            throw Error("login_unavailable");
        const id=makeId();
        loginPlan={...fields,mode,id,url:location.href,body:document.body,until:Date.now()+30000};
        return {login_id:id,username_field:!!fields.user,password_fields:fields.passwords.length};
    }
    function localLogin(req){
        const plan=loginPlan;loginPlan=null;
        if(!plan||plan.id!==req.login_id||plan.url!==location.href||plan.body!==document.body||
            Date.now()>plan.until||req.origin!==location.origin||typeof req.password!=="string"||
            !req.password||req.password.length>2048||typeof req.username!=="string"||req.username.length>254)
            throw Error("login_unavailable");
        if((req.mode==="register"?"register":"login")!==plan.mode)throw Error("login_unavailable");
        const fields=loginFields(plan.mode);
        const samePasswords=f=>f.passwords.length===plan.passwords.length&&f.passwords.every((p,i)=>p===plan.passwords[i]);
        if(!samePasswords(fields)||fields.form!==plan.form||fields.pass!==plan.pass||fields.user!==plan.user||fields.action!==plan.action||
            req.username&&(!fields.user||fields.user.value!==""))throw Error("login_unavailable");
        const set=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,"value").set;
        // No clicks, submit, clipboard, or value echoes. Refuse a replaced form after username input.
        if(req.username){
            set.call(fields.user,req.username);
            fields.user.dispatchEvent(new Event("input",{bubbles:true}));
            fields.user.dispatchEvent(new Event("change",{bubbles:true}));
        }
        const checked=loginFields(plan.mode);
        if(!samePasswords(checked)||location.href!==plan.url||document.body!==plan.body||checked.form!==plan.form||
            checked.pass!==plan.pass||checked.action!==plan.action||checked.user!==plan.user||
            req.username&&checked.user.value!==req.username)throw Error("login_unavailable");
        for(const pass of checked.passwords){
            if(location.href!==plan.url||document.body!==plan.body||!pass.isConnected||pass.form!==plan.form||
                new URL(plan.form.action,location.href).href!==plan.action||plan.form.method.toLowerCase()!=="post"||
                pass.value!==""||pass.disabled||pass.readOnly||hitState(pass)!=="accessible")return {filled:false};
            set.call(pass,req.password);
            pass.dispatchEvent(new Event("input",{bubbles:true}));
            pass.dispatchEvent(new Event("change",{bubbles:true}));
        }
        return {filled:checked.passwords.every(p=>p.isConnected&&p.value===req.password)};
    }
    // Only the locally approved private native path invokes these two commands.
    let keyPlan=null,keyBatch=null;
    const apiKeyNames=el=>[label(el),el.getAttribute("name"),el.id].filter(Boolean).map(v=>clean(v,120));
    const apiKeyDescriptor=el=>{
        const descriptor=apiKeyNames(el).join(" ");
        return /api[ _-]*key|(?:access|auth|api)[ _-]*token|token|secret[ _-]*key/i.test(descriptor)&&
            !/otp|one.time|credit.card|cvv|cvc|pin.code|new-password|current-password/i.test(descriptor+" "+(el.getAttribute("autocomplete")||""));
    };
    function protectedFields(){
        const fields=[],start=performance.now();let scanned=0,limited=false;
        if(location.protocol!=="https:"||!document.body)return {fields,limited};
        const scan=document.createTreeWalker(document.body,NodeFilter.SHOW_ELEMENT);
        while(scan.nextNode()){
            if(++scanned>8000||performance.now()-start>80||fields.length>=12){limited=true;break;}
            const el=scan.currentNode;
            if(!(el instanceof HTMLInputElement)||!["text","password","search"].includes(el.type)||!visible(el,false))continue;
            const kind=apiKeyDescriptor(el)?"api_key":el.type==="password"?"password":null;
            if(!kind)continue;
            const field=apiKeyNames(el)[0]||"Password";
            const hit=hitState(el);
            if(el.disabled||el.readOnly||!["accessible","offscreen"].includes(hit))continue;
            const row={kind,field,rect:layoutRect(geometry(el)),empty:el.value==="",in_viewport:hit==="accessible"};
            if(kind==="password"&&el.getAttribute("autocomplete")==="new-password")row.purpose="registration";
            fields.push(row);
        }
        return {fields,limited};
    }
    function apiKeyField(req,allowOffscreen=false){
        if(location.protocol!=="https:"||req.origin!==location.origin||!document.body||
            document.readyState==="loading"||document.visibilityState!=="visible"||
            typeof req.field!=="string"||!clean(req.field,120))throw Error("api_key_unavailable");
        const name=clean(req.field,120).toLowerCase(),scan=document.createTreeWalker(document.body,NodeFilter.SHOW_ELEMENT),start=performance.now();
        let count=0,found=null;
        while(scan.nextNode()){
            if(++count>8000||performance.now()-start>100)throw Error("api_key_unavailable");
            const el=scan.currentNode;
            if(!(el instanceof HTMLInputElement)||!["text","password","search"].includes(el.type)||!visible(el,!allowOffscreen))continue;
            const names=apiKeyNames(el).map(v=>v.toLowerCase());
            if(!names.includes(name)||!apiKeyDescriptor(el))continue;
            if(el.disabled||el.readOnly||el.closest("[aria-disabled='true'],fieldset[disabled]")||!(allowOffscreen?["accessible","offscreen"].includes(hitState(el)):hitState(el)==="accessible")||el.value!=="")continue;
            if(found)throw Error("api_key_ambiguous");
            found=el;
        }
        if(!found)throw Error("api_key_unavailable");
        const form=found.form;let action=null;
        if(form){
            const target=new URL(form.action,location.href);
            if(target.origin!==location.origin||target.username||target.password||form.method.toLowerCase()!=="post")throw Error("api_key_unavailable");
            action=target.href;
            const controls=Array.from(form.elements);
            if(controls.length>100)throw Error("api_key_unavailable");
            for(const el of controls){
                if(el.hasAttribute("formaction")){
                    const dest=new URL(el.getAttribute("formaction"),location.href);
                    if(dest.origin!==location.origin||dest.username||dest.password)throw Error("api_key_unavailable");
                }
                if(el.hasAttribute("formmethod")&&el.getAttribute("formmethod").toLowerCase()!=="post")throw Error("api_key_unavailable");
            }
        }
        return {el:found,form,action};
    }
    function prepareApiKey(req){
        keyPlan=null;
        const target=apiKeyField(req),id=makeId();
        keyPlan={...target,id,body:document.body,url:location.href,field:req.field,until:Date.now()+15000};
        return {key_id:id};
    }
    function localApiKey(req){
        const p=keyPlan;keyPlan=null;
        if(!p||p.id!==req.key_id||p.body!==document.body||p.url!==location.href||p.field!==req.field||
            Date.now()>p.until||typeof req.secret!=="string"||!req.secret||req.secret.length>2048)throw Error("api_key_unavailable");
        const target=apiKeyField(req);
        if(target.el!==p.el||target.form!==p.form||target.action!==p.action)throw Error("api_key_unavailable");
        Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,"value").set.call(target.el,req.secret);
        target.el.dispatchEvent(new Event("input",{bubbles:true}));
        target.el.dispatchEvent(new Event("change",{bubbles:true}));
        return {filled:target.el.isConnected&&target.el.value===req.secret};
    }

    // A group is preflighted before the first write, then rechecked after
    // each DOM event. No submission, secret values, or replay on partial fill.
    function prepareApiKeys(req){
        keyBatch=null;
        const fields=req.fields;
        if(!Array.isArray(fields)||fields.length<1||fields.length>8||
            fields.some(f=>typeof f!=="string"||!clean(f,120))||
            new Set(fields.map(f=>clean(f,120).toLowerCase())).size!==fields.length)throw Error("api_key_unavailable");
        const targets=fields.map(field=>apiKeyField({...req,field},true));
        if(new Set(targets.map(t=>t.el)).size!==targets.length)throw Error("api_key_ambiguous");
        const id=makeId();
        keyBatch={id,fields:[...fields],targets,body:document.body,url:location.href,until:Date.now()+15000};
        return {key_id:id,count:targets.length};
    }
    function localApiKeys(req){
        const p=keyBatch;keyBatch=null;
        const items=req.items;
        if(!p||p.id!==req.key_id||p.body!==document.body||p.url!==location.href||Date.now()>p.until||
            !Array.isArray(items)||items.length!==p.fields.length||
            items.some((x,i)=>!x||x.field!==p.fields[i]||typeof x.secret!=="string"||!x.secret||x.secret.length>2048))
            throw Error("api_key_unavailable");
        const same=(a,b)=>a.el===b.el&&a.form===b.form&&a.action===b.action;
        if(items.some((x,i)=>!same(apiKeyField({...req,field:x.field},true),p.targets[i])))throw Error("api_key_unavailable");
        const set=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,"value").set;
        let count=0;
        for(let i=0;i<items.length;i++){
            try{
                if(location.href!==p.url||document.body!==p.body||Date.now()>p.until)break;
                const target=apiKeyField({...req,field:items[i].field},true);
                if(!same(target,p.targets[i]))break;
                set.call(target.el,items[i].secret);
                target.el.dispatchEvent(new Event("input",{bubbles:true}));
                target.el.dispatchEvent(new Event("change",{bubbles:true}));
                if(!target.el.isConnected||target.el.value!==items[i].secret)break;
                count++;
            }catch{break;}
        }
        const verified=p.targets.slice(0,count).every((t,i)=>t.el.isConnected&&t.el.value===items[i].secret);
        return {filled:count===items.length&&verified,filled_count:count};
    }

    // Local cosmetic selection: structural selectors, fresh document handles.
    let picker=null;
    const zapped=new Map();
    function pickSelector(el){
        const parts=[];
        for(let node=el;node&&node!==document.body;node=node.parentElement){
            if(parts.length>=12||!node.parentElement||!/^[a-z][a-z0-9-]{0,31}$/.test(node.localName))return null;
            let index=1,visits=0;
            for(let p=node.previousElementSibling;p;p=p.previousElementSibling){
                if(++visits>4096)return null;
                if(p.localName===node.localName&&++index>9999)return null;
            }
            parts.unshift(node.localName+':nth-of-type('+index+')');
        }
        if(!parts.length||!document.body?.contains(el))return null;
        const selector='body > '+parts.join(' > ');
        return selector.length<=512&&document.querySelectorAll(selector).length===1&&document.querySelector(selector)===el?selector:null;
    }
    function pickAllowed(el){
        return el&&el!==document.body&&el!==document.documentElement&&el.isConnected&&
            !el.closest('input,textarea,select,option,form,[contenteditable],script,style,head')&&
            !el.querySelector('input[type=password],input[autocomplete^="cc-"],input[autocomplete="one-time-code"]');
    }
    function pickAt(req){
        picker=null;
        if(!Number.isFinite(req.x)||!Number.isFinite(req.y)||req.x<0||req.x>=1||req.y<0||req.y>=1)
            return {error:'picker_unavailable'};
        let el=document.elementFromPoint(req.x*innerWidth,req.y*innerHeight);
        if(!el||el.matches('iframe,frame')||el.shadowRoot||!pickAllowed(el))return {error:'picker_unavailable'};
        const targets=[];
        for(let i=0;el&&i<6&&pickAllowed(el);i++,el=el.parentElement){
            const selector=pickSelector(el),r=el.getBoundingClientRect();
            if(selector&&r.width>0&&r.height>0)targets.push({el,selector,width:Math.round(r.width),height:Math.round(r.height),tag:el.localName});
        }
        if(!targets.length)return {error:'picker_unavailable'};
        picker={id:makeId(),url:location.href,until:Date.now()+60000,targets};
        return {picker_id:picker.id,document_id:documentId,targets:targets.map(({selector,width,height,tag})=>({selector,width,height,tag}))};
    }
    function pickApply(req){
        const p=picker;picker=null;
        if(!p||p.id!==req.picker_id||p.url!==location.href||Date.now()>p.until||
            !Number.isInteger(req.index)||req.index<0||req.index>=p.targets.length)return {error:'picker_expired'};
        const {el,selector}=p.targets[req.index];
        if(!pickAllowed(el)||pickSelector(el)!==selector||zapped.size>=32)return {error:'picker_changed'};
        if(!zapped.has(el))zapped.set(el,{value:el.style.getPropertyValue('display'),priority:el.style.getPropertyPriority('display')});
        el.style.setProperty('display','none','important');
        return {hidden:getComputedStyle(el).display==='none',selector};
    }
    function pickUndo(){
        let count=0;
        for(const [el,old] of zapped){
            if(el.isConnected&&el.style.getPropertyValue('display')==='none'&&el.style.getPropertyPriority('display')==='important'){
                if(old.value)el.style.setProperty('display',old.value,old.priority);else el.style.removeProperty('display');
                count++;
            }
        }
        zapped.clear();picker=null;return {restored:count};
    }

    // Internal local-only request: never returns page text, URL or raw CSS.
    // Canvas parses CSS color syntax into bounded numeric RGB without attaching
    // any node, fetching resources, evaluating strings or reading page pixels.
    function themeColor(){
        if(document.visibilityState==="hidden")return {rgb:null,status:"hidden"};
        if(document.readyState==="loading"||!document.body)return {rgb:null,status:"not_ready"};
        // CSS computed backgrounds normally have canonical rgb() values.
        // Parse common colors directly; allocate a temporary 1px canvas only
        // when browser CSS parsing is required (named/wide-gamut colors).
        let ctx=null,canvasAttempted=false;
        const memo=new Map();
        function browserRgb(color){
            if(!canvasAttempted){
                canvasAttempted=true;
                const canvas=document.createElement("canvas");
                canvas.width=canvas.height=1;
                ctx=canvas.getContext("2d",{willReadFrequently:true});
            }
            if(!ctx)return null;
            ctx.fillStyle="#010203";ctx.fillStyle=color;const first=ctx.fillStyle;
            ctx.fillStyle="#fafbfc";ctx.fillStyle=color;
            if(first!==ctx.fillStyle)return null;
            ctx.clearRect(0,0,1,1);ctx.fillRect(0,0,1,1);
            const rgba=ctx.getImageData(0,0,1,1).data;
            return rgba[3]===255?(rgba[0]<<16)|(rgba[1]<<8)|rgba[2]:null;
        }
        function opaqueRgb(value){
            if(typeof value!=="string"||value.length>128)return null;
            const color=value.trim();
            if(!color||/^(?:currentcolor|inherit|initial|unset|revert(?:-layer)?|transparent)$/i.test(color))return null;
            const hex=/^#([0-9a-f]{3,4}|[0-9a-f]{6}|[0-9a-f]{8})$/i.exec(color);
            if(hex){
                let value=hex[1];
                if(value.length===3||value.length===4)value=value.split("").map(c=>c+c).join("");
                if(value.length===8&&value.slice(6).toLowerCase()!=="ff")return null;
                return parseInt(value.slice(0,6),16);
            }
            const rgb=/^rgba?\(\s*(\d{1,3})\s*,\s*(\d{1,3})\s*,\s*(\d{1,3})(?:\s*,\s*(\d+(?:\.\d+)?|\.\d+))?\s*\)$/i.exec(color);
            if(rgb){
                if(rgb[4]!==undefined&&Number(rgb[4])!==1)return null;
                if(rgb.slice(1,4).every(v=>Number(v)<=255))return (Number(rgb[1])<<16)|(Number(rgb[2])<<8)|Number(rgb[3]);
            }
            if(!memo.has(color))memo.set(color,browserRgb(color));
            return memo.get(color);
        }
        const ok=(rgb,source)=>({rgb,source,status:"ok"});
        // Prefer the actual document surface (ATBC's default approach).
        // This also avoids all hit-testing on ordinary solid-background pages.
        // A neutral page must remain neutral even when its favicon/meta is vivid.
        for(const [el,source] of [[document.body,"body"],[document.documentElement,"root"]]){
            if(!el)continue;
            const rgb=opaqueRgb(getComputedStyle(el).backgroundColor);
            if(rgb!==null)return ok(rgb,source);
        }
        // Inspect only a few positions in the visible top strip. A candidate
        // must be a broad, shallow, opaque, top-aligned element visible at
        // two or more horizontal positions on the same row. This excludes
        // narrow buttons, stray icons and most full-height content containers.
        // Do not traverse the DOM or sample images; no user page data leaves
        // the document other than a color and the coarse source/status enums.
        const w=window.innerWidth,h=window.innerHeight;
        if(Number.isFinite(w)&&Number.isFinite(h)&&w>=100&&h>=100&&typeof document.elementsFromPoint==="function"){
            const examined=new Map(),styles=new Map();
            function style(el){if(!styles.has(el))styles.set(el,getComputedStyle(el));return styles.get(el);}
            function visibleHeader(el){
                if(el===document.body||el===document.documentElement||!el||typeof el.getBoundingClientRect!=="function")return null;
                if(examined.has(el))return examined.get(el);
                let rgb=null;
                const r=el.getBoundingClientRect();
                const visibleWidth=Math.min(r.right,w)-Math.max(r.left,0);
                if(visibleWidth>=w*.65&&r.top>=-24&&r.top<=Math.min(h*.12,96)&&r.height>=24&&r.height<=Math.min(h*.35,240)){
                    const st=style(el);
                    if(st.display!=="none"&&st.visibility!=="hidden"&&st.visibility!=="collapse"&&Number(st.opacity)===1&&st.backgroundImage==="none"){
                        rgb=opaqueRgb(st.backgroundColor);
                        // A translucent ancestor changes how the candidate
                        // appears. Bounded ancestry checking avoids scanning
                        // large documents and conservatively rejects deep nodes.
                        let parent=el.parentElement,depth=0;
                        while(rgb!==null&&parent&&depth++<8){
                            if(Number(style(parent).opacity)!==1)rgb=null;
                            parent=parent.parentElement;
                        }
                        if(parent)rgb=null;
                    }
                }
                examined.set(el,rgb);
                return rgb;
            }
            // Probe center first; only inspect the sides if a credible band
            // exists. The hard budget is five hit-tests per document sample,
            // including confirmation, with no full-tree search or screenshot.
            let remaining=5;
            function hit(x,y){
                if(remaining<=0)return null;
                remaining--;
                const stack=document.elementsFromPoint(w*x,y);
                for(let i=0;i<Math.min(stack.length,6);i++){
                    const rgb=visibleHeader(stack[i]);
                    if(rgb!==null)return rgb;
                }
                return null;
            }
            for(const y of [Math.min(12,h-1),Math.min(40,h-1),Math.min(80,h-1)]){
                const center=hit(.5,y);
                if(center===null)continue;
                if(hit(.2,y)===center||hit(.8,y)===center)return ok(center,"header");
                if(remaining<=0)break;
            }
        }
        // Last resort only: a valid declaration whose media condition matches.
        // The actual page surface takes priority over site branding.
        const metas=document.head?.querySelectorAll('meta[name="theme-color" i]')||[];
        for(let i=0;i<Math.min(metas.length,32);i++){
            const meta=metas[i],media=meta.getAttribute("media");
            if(media&&(media.length>256||!window.matchMedia(media).matches))continue;
            const rgb=opaqueRgb(meta.getAttribute("content"));
            if(rgb!==null)return ok(rgb,"meta");
        }
        return {rgb:null,status:"no_color"};
    }

    // Smart zoom: request-local geometry only, no content values, CSS edits,
    // scrolling, synthetic interaction, extraction loop or extra renderer.
    let zoomFitPlan=null;
    const zoomFitSelector="form,[role='form'],main,[role='main'],article,[role='article']";
    function zoomFitViewport(){
        const v=window.visualViewport,d=document.documentElement,b=document.body;
        if(!v||!d||!b)return null;
        const p={x:v.pageLeft,y:v.pageTop,w:v.width,h:v.height,scale:v.scale,
            layout_w:d.clientWidth,document_w:Math.max(d.scrollWidth,b.scrollWidth,d.clientWidth),
            document_h:Math.max(d.scrollHeight,b.scrollHeight,d.clientHeight)};
        if(!Object.values(p).every(Number.isFinite)||p.w<32||p.h<32||p.scale<=0||
            p.document_w<p.w-2||p.document_h<p.h-2||p.layout_w<32||
            p.x< -2||p.y< -2||p.x+p.w>p.document_w+2||p.y+p.h>p.document_h+2)return null;
        return p;
    }
    function zoomFitKind(el){return el.matches("form,[role='form']")?"form":"main";}
    function zoomAnchored(root){
        for(let n=root,depth=0;n&&n!==document.documentElement&&depth++<40;n=composedParent(n))
            if(["fixed","sticky"].includes(getComputedStyle(n).position))return true;
        return false;
    }
    function zoomRectVisible(rect,v){return rect[0]>=v.x-2&&rect[1]>=v.y-2&&rect[2]<=v.x+v.w+2&&rect[3]<=v.y+v.h+2;}
    function zoomFitRegion(root,viewport,exact=false,allowAnchored=false){
        if(!geometry(root))return null;
        // Native viewport scrolling cannot move fixed/sticky or independently
        // scrollable panels. Decline rather than falsely claim a full fit.
        for(let n=root,depth=0;n&&n!==document.documentElement&&depth++<40;n=composedParent(n)){
            const style=getComputedStyle(n);
            if(["fixed","sticky"].includes(style.position)&&!allowAnchored)return null;
            if(n!==document.body&&((/auto|scroll|hidden|clip/.test(style.overflowX||"")&&n.scrollWidth>n.clientWidth+2)||
                (/auto|scroll|hidden|clip/.test(style.overflowY||"")&&n.scrollHeight>n.clientHeight+2))){
                // A visible anchored panel may itself scroll; fit its visible
                // box, never claim the hidden content or move an inner scroll.
                if(!allowAnchored||!exact)return null;
                const panel=geometry(n),r=geometry(root);
                if(!panel||!r||r.left<panel.left-2||r.top<panel.top-2||r.right>panel.right+2||r.bottom>panel.bottom+2)return null;
            }
        }
        const sx=window.scrollX,sy=window.scrollY;
        if(!Number.isFinite(sx)||!Number.isFinite(sy))return null;
        if(exact){
            const r=geometry(root),l=r.left+sx,t=r.top+sy,b=r.bottom+sy,right=r.right+sx;
            if(![l,t,right,b].every(Number.isFinite)||l< -2||t< -2||right>viewport.document_w+2||b>viewport.document_h+2)return null;
            return [Math.max(0,l),Math.max(0,t),Math.min(viewport.document_w,right),Math.min(viewport.document_h,b)];
        }
        let bounds=null,seen=0,start=performance.now();
        function include(r){
            if(!r||r.width<=0||r.height<=0||![r.left,r.top,r.right,r.bottom].every(Number.isFinite))return;
            const left=r.left+sx,top=r.top+sy,right=r.right+sx,bottom=r.bottom+sy;
            bounds=bounds?{left:Math.min(bounds.left,left),top:Math.min(bounds.top,top),right:Math.max(bounds.right,right),bottom:Math.max(bounds.bottom,bottom)}:{left,top,right,bottom};
        }
        const roots=[root];
        // A form may have its title outside the form element. Include only its
        // directly adjacent heading, never a whole full-width ancestor/card.
        const heading=root.previousElementSibling;
        if(zoomFitKind(root)==="form"&&heading?.matches("h1,h2,h3,h4,h5,h6,[role='heading']")&&geometry(heading))roots.unshift(heading);
        let controls=0;
        for(const el of roots){
            // Text Range boxes are essential: block labels/headings often
            // span the document's width while their visible words do not.
            const walker=document.createTreeWalker(el,NodeFilter.SHOW_TEXT);
            while(walker.nextNode()){
                if(++seen>360||performance.now()-start>80)return null;
                const node=walker.currentNode,owner=node.parentElement;
                if(!owner||!node.nodeValue?.trim()||!geometry(owner)||closestComposed(owner,
                    "script,style,noscript,template,textarea,input,select,option,[hidden],[aria-hidden='true'],[inert]"))continue;
                const range=document.createRange();
                range.selectNodeContents(node);
                const rects=range.getClientRects();
                if(rects.length>64)return null;
                for(const rect of rects){if(++seen>360)return null;include(rect);}
            }
            for(const child of el.querySelectorAll("input:not([type='hidden']),textarea,select,button,[role='button'],img,svg,video,canvas")){
                if(++seen>360||performance.now()-start>80)return null;
                const rect=geometry(child);
                if(!rect)continue;
                if(child.matches("input,textarea,select,button,[role='button']"))controls++;
                include(rect);
            }
        }
        if(zoomFitKind(root)==="form"&&controls<2)return null;
        if(!bounds||bounds.left< -2||bounds.top< -2||bounds.right>viewport.document_w+2||bounds.bottom>viewport.document_h+2)return null;
        return [Math.max(0,bounds.left),Math.max(0,bounds.top),Math.min(viewport.document_w,bounds.right),Math.min(viewport.document_h,bounds.bottom)];
    }
    // An explicit selection references the actual returned DOM object in the
    // live snapshot, never a caller-supplied selector, coordinate or label.
    function zoomSelectionCurrent(p,compareRect=false){
        const el=p.root;
        if(!el?.isConnected||p.body!==document.body||p.url!==location.href||sensitive(el)||!geometry(el))return false;
        if(p.kind==="region"&&(layoutKind(el)!==p.semanticKind||layoutName(el,p.semanticKind)!==p.label))return false;
        if(p.kind==="element"&&(label(el)!==p.label||(p.href!==null&&el.href!==p.href)))return false;
        if(compareRect){
            const rect=layoutRect(geometry(el));
            if(!p.originalRect||!rect||rect.some((v,i)=>Math.abs(v-p.originalRect[i])>2)||hitState(el)!=="accessible")return false;
        }
        return true;
    }
    function selectedZoomRegion(req,target,viewport,modal){
        if(req.expected_document_id!==documentId)return {error:"page_changed"};
        if(!snapshot||snapshot.id!==req.snapshot_id||snapshot.body!==document.body||snapshot.url!==location.href||
            Date.now()>snapshot.until)return {error:"snapshot_expired"};
        const field=target==="region"?"region_id":"element_id";
        if(!Number.isInteger(req[field])||req[field]<1||req[field]>(target==="region"?48:24)||
            req[target==="region"?"element_id":"region_id"]!==undefined)return {error:"invalid_zoom_target"};
        const ref=(target==="region"?snapshot.regions:snapshot.refs)?.get(req[field]);
        if(!ref)return {error:"element_not_found"};
        const p={root:ref.el,kind:target,semanticKind:ref.kind,label:target==="region"?ref.label:ref.name,
            href:target==="element"?ref.href:null,originalRect:target==="region"?ref.rect:ref.zoomRect,
            body:snapshot.body,url:snapshot.url,token:makeId(),until:performance.now()+7000};
        if(!zoomSelectionCurrent(p,true)||modal.length&&!modal[0].contains(p.root))return {error:"zoom_region_changed"};
        p.anchored=zoomAnchored(p.root);
        const rect=zoomFitRegion(p.root,viewport,true,p.anchored);
        if(!rect||rect[2]-rect[0]<24||rect[3]-rect[1]<16||p.anchored&&!zoomRectVisible(rect,viewport))return {error:"zoom_region_unavailable"};
        zoomFitPlan=p;
        return {document_id:documentId,zoom_token:p.token,region_kind:p.kind,rect,viewport,anchored:p.anchored};
    }
    // A described image is a bounded exact semantic search, not a general
    // selector. Use an actual img node, even when linked or offscreen.
    const imageGroupSelector="figure,[role='figure'],.thumbinner";
    const imageCaptionSelector="figcaption,[role='caption'],.thumbcaption";
    function imageSearchText(value){
        if(typeof value!=="string"||value.length>1200)return "";
        return value.normalize("NFKD").toLowerCase().replace(/\p{M}/gu,"")
            .replace(/ł/g,"l").replace(/ø/g,"o").replace(/đ/g,"d").replace(/ß/g,"ss")
            .replace(/[^\p{L}\p{N}]+/gu," ").trim();
    }
    const partialStop=new Set(["the","of","a","an","to","in","on","and","or","for","with","from","is","by","at","as",
        "na","w","z","i","do","od","po","o","za","dla","oraz","ten","ta","te","site","image","photo","table","page","link","menu"]);
    function informativePhrase(query){
        const words=query.split(" "),meaningful=words.filter(w=>w.length>=2&&!partialStop.has(w));
        return words.length>=2&&meaningful.length>=2&&meaningful.some(w=>w.length>=4)||
            words.length===1&&meaningful.length===1&&meaningful[0].length>=8;
    }
    function describedTextMatch(raw,query){
        const key=imageSearchText(raw);
        if(!query)return {tier:1,key,label:typeof raw==="string"?raw.slice(0,1200):""};
        if(!key)return null;
        if(key===query)return {tier:3,key,label:raw};
        if((" "+key+" ").includes(" "+query+" ")&&informativePhrase(query))
            return {tier:2,key,label:raw};
        return null;
    }
    function bestTextMatch(values,query){
        let best=null;
        for(const raw of values){
            const match=describedTextMatch(raw,query);
            if(match&&(!best||match.tier>best.tier||!best.key&&match.key))best=match;
        }
        return best;
    }
    function imageEligible(el){
        const box=geometry(el);
        return el?.tagName==="IMG"&&!sensitive(el)&&!closestComposed(el,"[contenteditable],input,textarea,select")&&
            box&&box.width>=48&&box.height>=32;
    }
    function imageMatch(el,query,groups){
        const direct=bestTextMatch(["alt","aria-label","title"].map(a=>el.getAttribute(a)),query);
        if(direct?.tier===3)return direct;
        const group=closestComposed(el,imageGroupSelector);
        if(!group)return direct;
        let entry=groups.get(group);
        if(!entry){
            const captions=group.querySelectorAll(imageCaptionSelector);
            if(captions.length>8)return {limited:true};
            let matched=null;
            for(const c of captions){
                const match=describedTextMatch(c.textContent,query);
                if(match&&(!matched||match.tier>matched.tier||!matched.key&&match.key)&&
                    closestComposed(c,imageGroupSelector)===group&&!sensitive(c)&&geometry(c))matched=match;
            }
            const images=matched?group.querySelectorAll("img"):[];
            if(images.length>32)return {limited:true};
            const associated=Array.from(images).filter(i=>closestComposed(i,imageGroupSelector)===group&&imageEligible(i));
            entry={matched,associated};groups.set(group,entry);
        }
        const caption=entry.associated.includes(el)?entry.matched:null;
        // Multiple substantial images with one caption are distinct candidates;
        // the scan will reject the tie rather than select the first.
        if(!caption)return direct;
        return !direct||caption.tier>direct.tier||!direct.key&&caption.key?caption:direct;
    }
    function imageReady(el){
        return el.complete===true&&Number.isFinite(el.naturalWidth)&&el.naturalWidth>0&&
            hitState(el)==="accessible";
    }
    const describedSelectors={
        image:"img",figure:"figure,[role='figure'],.thumbinner",heading:"h1,h2,h3,h4,h5,h6,[role='heading']",
        paragraph:"p,[role='paragraph']",section:"section,[role='region']",article:"article,[role='article']",
        main:"main,[role='main']",header:"header,[role='banner']",footer:"footer,[role='contentinfo']",
        table:"table,[role='table'],[role='grid']",aside:"aside,[role='complementary']",nav:"nav,[role='navigation']",
        form:"form,[role='form']",group:"fieldset,[role='group'],details,[role='toolbar'],ul,ol,[role='list']",
        control:"button,input:not([type='hidden']),select,textarea,summary,a[href],[role='button'],[role='link'],[role='checkbox'],[role='radio']",
        block:"div,[role='region']"
    };
    function describedRole(el,requested){
        if(requested)return el.matches(describedSelectors[requested])?requested:null;
        for(const role of Object.keys(describedSelectors))if(el.matches(describedSelectors[role]))return role;
        return null;
    }
    function describedEligible(el,role){
        if(!el||!role||sensitive(el)||closestComposed(el,"[contenteditable],input[type='password']"))return false;
        if(role==="image")return imageEligible(el);
        const box=geometry(el);
        return !!box&&box.width>=24&&box.height>=16;
    }
    function describedMatch(el,role,query,groups){
        if(role==="image")return imageMatch(el,query,groups);
        const raw=[el.getAttribute("aria-label"),labelledBy(el),el.getAttribute("title")];
        const direct=bestTextMatch(raw,query);
        if(direct?.tier===3)return direct;
        if(["heading","paragraph","control"].includes(role))raw.push(el.innerText||el.textContent,label(el));
        if(role==="figure"){
            const captions=el.querySelectorAll(imageCaptionSelector);
            if(captions.length>8)return {limited:true};
            for(const c of captions)if(closestComposed(c,imageGroupSelector)===el&&!sensitive(c)&&geometry(c))raw.push(c.textContent);
        }
        if(role==="table"){
            const captions=el.querySelectorAll("caption");
            if(captions.length>8)return {limited:true};
            for(const c of captions)if(c.parentElement===el&&!sensitive(c)&&geometry(c))raw.push(c.textContent);
        }
        // A region can have a heading/legend rather than an ARIA label.
        // Never read an entire long article or div just to name it.
        raw.push(layoutName(el,layoutKind(el)||role));
        if(role==="block"){
            const children=el.childNodes||[];
            if(children.length<=16)raw.push(Array.from(children).filter(c=>c.nodeType===3).map(c=>c.nodeValue||"").join(" "));
        }
        return bestTextMatch(raw,query);
    }
    function candidateLabel(raw){
        return clean(String(raw||"").replace(/(?:[a-z][a-z0-9+.-]*:\/\/|www\.|mailto:|data:)[^\s<>"']+/gi,"[link]")
            .replace(/[^\s@<>]+@[^\s@<>]+\.[^\s@<>]+/g,"[email]")
            .replace(/(?:\+?\d[\d .()-]{6,}\d)/g,"[number]")
            .replace(/[\u0000-\u001f\u007f]/g," "),120);
    }
    function candidateSummary(c,v){
        const r=geometry(c.el);
        if(!r)return null;
        const x=r.left+window.scrollX,y=r.top+window.scrollY;
        const rect=[x,y,r.width,r.height].map(Math.round);
        if(rect.some(n=>!Number.isSafeInteger(n)||Math.abs(n)>10000000))return null;
        const onscreen=x+r.width>v.x&&y+r.height>v.y&&x<v.x+v.w&&y<v.y+v.h;
        return {label:candidateLabel(c.match.label),role:c.role,rect,visible:onscreen,match:c.match.tier===3?"exact":c.match.tier===2?"phrase":"position"};
    }
    function describedPosition(rect,v,position){
        if(!position)return true;
        // Spatial qualifiers refer to the visible screen, not an arbitrary
        // half of a very long article. Offscreen lookup uses the exact label.
        if(rect.right<=0||rect.bottom<=0||rect.left>=innerWidth||rect.top>=innerHeight)return false;
        const x=(rect.left+rect.right)/2+window.scrollX,y=(rect.top+rect.bottom)/2+window.scrollY;
        if(x<v.x||x>v.x+v.w||y<v.y||y>v.y+v.h)return false;
        return position==="left"?x<v.x+v.w/2:position==="right"?x>v.x+v.w/2:position==="top"?y<v.y+v.h/2:y>v.y+v.h/2;
    }
    function describedReply(p,rect,viewport){
        const out={document_id:documentId,zoom_token:p.token,region_kind:p.kind,semantic_kind:p.role,rect,viewport,anchored:p.anchored};
        if(p.kind==="image")out.image_ready=imageReady(p.root);
        return out;
    }
    function describedZoom(req,viewport,modal){
        // A fresh URL-guarded described search binds to this exact document
        // in its first probe; every later probe carries its returned ID.
        if(req.expected_document_id!==undefined&&req.expected_document_id!==documentId)return {error:"page_changed"};
        const raw=req.query,role=req.role,position=req.position;
        if(role!==undefined&&!Object.hasOwn(describedSelectors,role)||position!==undefined&&!["left","right","top","bottom"].includes(position)||
            raw!==undefined&&(typeof raw!=="string"||raw.length<2||raw.length>300||raw!==raw.trim()||/[\u0000-\u001f\u007f]/.test(raw))||
            raw===undefined&&(!role||!position))return {error:"invalid_zoom_target"};
        const query=raw===undefined?null:imageSearchText(raw);
        if(raw!==undefined&&query.length<2)return {error:"invalid_zoom_target"};
        const selector=role?describedSelectors[role]:Object.values(describedSelectors).join(",");
        const start=performance.now(),entries=document.querySelectorAll(selector),groups=new Map();
        if(entries.length>(role==="image"?512:1600))return {error:"zoom_search_limited"};
        let bestTier=0,count=0,best=[];
        for(const el of entries){
            if(performance.now()-start>130)return {error:"zoom_search_limited"};
            if(modal.length&&!modal[0].contains(el))continue;
            const r=describedRole(el,role);if(!r)continue;
            const match=describedMatch(el,r,query,groups);
            if(match?.limited)return {error:"zoom_search_limited"};
            if(!match||match.tier<bestTier||!describedEligible(el,r)||!describedPosition(geometry(el),viewport,position))continue;
            if(match.tier>bestTier){bestTier=match.tier;count=0;best=[];}
            count++;
            if(best.length<6)best.push({el,role:r,match});
        }
        if(count===0)return {error:"element_not_found"};
        if(!role&&count===best.length&&count>1){
            // Drop only redundant generic ancestors of a concrete semantic
            // node with the identical matched label. Never rank unrelated
            // candidates or guess between an image and a figure.
            const unique=best.filter(c=>!["block","group"].includes(c.role)||
                !best.some(d=>d!==c&&!["block","group"].includes(d.role)&&c.el.contains(d.el)&&
                    c.match.key&&c.match.key===d.match.key));
            count=unique.length;best=unique;
        }
        if(count!==1)return {error:"zoom_region_ambiguous",candidate_count:count,
            candidates:best.slice(0,5).map(c=>candidateSummary(c,viewport)).filter(Boolean)};
        const chosen=best[0].el,chosenRole=best[0].role,chosenMatch=best[0].match;
        const anchored=zoomAnchored(chosen);
        const exact=anchored||!["form","figure","heading","paragraph"].includes(chosenRole);
        const rect=zoomFitRegion(chosen,viewport,exact,anchored);
        if(!rect||rect[2]-rect[0]<24||rect[3]-rect[1]<16||anchored&&!zoomRectVisible(rect,viewport))return {error:"zoom_region_unavailable"};
        const p={root:chosen,kind:chosenRole==="image"?"image":"described",role:chosenRole,query,matchKey:chosenMatch.key,matchTier:chosenMatch.tier,exact,anchored,
            body:document.body,url:location.href,token:makeId(),until:performance.now()+7000};
        zoomFitPlan=p;
        return describedReply(p,rect,viewport);
    }
    function zoomFitProbe(req){
        const viewport=zoomFitViewport();
        if(!viewport)return {error:"visual_viewport_unavailable"};
        // Never zoom a region behind an active modal. Native pinch/scroll
        // cannot safely reposition a fixed dialog or its independent scroll.
        const modals=document.querySelectorAll("dialog[open],[aria-modal='true']");
        if(modals.length>8)return {error:"zoom_region_ambiguous"};
        const modal=Array.from(modals).filter(el=>geometry(el));
        if(modal.length>1)return {error:"zoom_region_ambiguous"};
        if(req.zoom_token!==undefined){
            const p=zoomFitPlan;
            if(!p||p.token!==req.zoom_token||p.until<performance.now()||!p.root.isConnected||
                p.body!==document.body||p.url!==location.href||modal.length&&!modal[0].contains(p.root))return {error:"zoom_region_changed"};
            if(p.kind==="image"||p.kind==="described"){
                if(!describedEligible(p.root,p.role)||describedRole(p.root,p.role)!==p.role||
                    zoomAnchored(p.root)!==p.anchored)return {error:"zoom_region_changed"};
                const match=describedMatch(p.root,p.role,p.query,new Map());
                if(!match||match.limited||match.tier!==p.matchTier||p.query&&match.key!==p.matchKey)return {error:"zoom_region_changed"};
                const exactRect=zoomFitRegion(p.root,viewport,p.exact,p.anchored);
                return exactRect?describedReply(p,exactRect,viewport):{error:"zoom_region_changed"};
            }
            const exact=p.kind==="region"||p.kind==="element";
            if(exact&&!zoomSelectionCurrent(p))return {error:"zoom_region_changed"};
            if(exact&&zoomAnchored(p.root)!==!!p.anchored)return {error:"zoom_region_changed"};
            const rect=zoomFitRegion(p.root,viewport,exact,!!p.anchored);
            if(!rect)return {error:"zoom_region_changed"};
            return {document_id:documentId,zoom_token:p.token,region_kind:p.kind,rect,viewport,anchored:!!p.anchored};
        }
        zoomFitPlan=null;
        const target=req.zoom_target||"auto";
        if(target==="region"||target==="element")return selectedZoomRegion(req,target,viewport,modal);
        if(target==="described")return describedZoom(req,viewport,modal);
        if(!["auto","form","main"].includes(target)||req.snapshot_id!==undefined||req.region_id!==undefined||req.element_id!==undefined)return {error:"invalid_zoom_target"};
        const active=document.activeElement;
        const candidates=[],start=performance.now();
        // Bound all candidate work. Do not choose from a truncated page.
        const entries=document.querySelectorAll(zoomFitSelector);
        if(entries.length>24)return {error:"zoom_region_ambiguous"};
        for(const root of entries){
            if(modal.length&&!modal[0].contains(root))continue;
            if(performance.now()-start>130)return {error:"zoom_region_ambiguous"};
            const kind=zoomFitKind(root);
            if(target!=="auto"&&kind!==target)continue;
            const rect=zoomFitRegion(root,viewport);
            if(!rect)continue;
            const [l,t,r,b]=rect,w=r-l,h=b-t;
            if(w<48||h<32)continue;
            const visible=Math.max(0,Math.min(r,viewport.x+viewport.w)-Math.max(l,viewport.x))*
                Math.max(0,Math.min(b,viewport.y+viewport.h)-Math.max(t,viewport.y));
            if(visible<=0)continue;
            candidates.push({root,kind,rect,active:!!active&&root.contains(active),visible});
        }
        const forms=candidates.filter(x=>x.kind==="form");
        const eligible=target==="auto"&&forms.length?forms:candidates;
        // Nested main/article duplicates are not separate choices.
        const unique=eligible.filter(x=>!eligible.some(y=>y!==x&&x.kind==="main"&&x.root.contains(y.root)));
        const focused=unique.filter(x=>x.active);
        if(focused.length>1||!focused.length&&unique.length>1)return {error:"zoom_region_ambiguous"};
        const chosen=focused[0]||unique[0];
        if(!chosen)return {error:"zoom_region_unavailable"};
        const token=makeId();
        zoomFitPlan={root:chosen.root,token,kind:chosen.kind,body:document.body,url:location.href,until:performance.now()+7000};
        return {document_id:documentId,zoom_token:token,region_kind:chosen.kind,rect:chosen.rect,viewport};
    }

    function act(req){
        if(req.expected_url!==location.href)return {error:"page_changed",error_stage:"document_url_mismatch",delivery:"not_dispatched"};
        if(req.expected_document_id!==undefined&&req.expected_document_id!==documentId)return {error:"page_changed",error_stage:"document_identity_mismatch",delivery:"not_dispatched"};
        if(req.action==="zoom_fit_probe")return zoomFitProbe(req);
        if(req.action==="inspect"||req.action==="controls"||req.action==="state")return inspect(req);
        if(req.action==="read")return readPage(req);
        if(req.action==="copy_fragment")return copyFragment(req);
        if(req.action==="locate")return locate(req);
        if(req.action==="probe_observation")return probeObservation(req);
        if(req.action==="theme_color")return themeColor();
        if(req.action==="ready")return {ready:!!document.body&&document.readyState!=="loading",document_id:documentId};
        if(req.action==="picker_at")return pickAt(req);
        if(req.action==="picker_apply")return pickApply(req);
        if(req.action==="picker_undo")return pickUndo();
        if(req.action==="reload_guard")return reloadGuard();
        if(req.action==="prepare_api_keys")return prepareApiKeys(req);
        if(req.action==="local_api_keys")return localApiKeys(req);
        if(req.action==="prepare_api_key")return prepareApiKey(req);
        if(req.action==="local_api_key")return localApiKey(req);
        if(req.action==="prepare_login")return prepareLogin(req);
        if(req.action==="local_login")return localLogin(req);
        const snap=snapshot;
        if(!snap||req.snapshot_id!==snap.id)throw Error("snapshot_expired");
        snapshot=null;
        return req.action==="form"?form(snap,req):operate(snap,req);
    }
    communicatePort.onMessage.addListener(message=>{
        if(!message||!message.tvBridgeRequest)return;
        const req=message.tvBridgeRequest;
        let result;try{result=act(req);}
        catch(e){const allowed=["document_not_ready","page_changed","snapshot_expired","element_changed","element_not_supported","cursor_expired","search_limited","ambiguous_element","element_not_found","element_obscured","login_unavailable","login_ambiguous","api_key_unavailable","api_key_ambiguous"];result={error:allowed.includes(e.message)?e.message:"document_action_failed"};}
        send(JSON.stringify({tvBridgeReply:req.request_id,result}));
    });
    const ready=()=>send(JSON.stringify({tvBridgeReady:true}));
    window.addEventListener("pageshow",ready);
    window.addEventListener("pagehide",()=>{stopReading();snapshot=null;pendingObservation=null;loginPlan=null;keyPlan=null;keyBatch=null;picker=null;zoomFitPlan=null;});
    ready();
}
