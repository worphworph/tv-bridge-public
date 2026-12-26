    // Local user long-press only. Read the actual live range; no synthetic clicks, inputs or frame traversal.
    let localCopyGesture=null;
    function selectionPrepareLocal(req){
        if(typeof req.copy_token!=="string"||!/^[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}$/.test(req.copy_token))return {state:"unavailable"};
        const selection=window.getSelection();
        if(!selection)return {state:"unavailable"};
        // Explicit new-selection command, only in the top authorized isolated document.
        // Remove an older selection so a site that prevents the new drag cannot be copied accidentally.
        selection.removeAllRanges();
        localCopyGesture={token:req.copy_token,until:Date.now()+180000};
        return {state:"armed",document_id:documentId};
    }
    // Copy only an explicit browser selection. A non-text/hidden decorative node
    // may intersect the DOM Range without contributing a single copied character.
    const copyMaxTextUnits=16384,copyMaxReplyBytes=24000,
        copyMaxVisited=12000,copyMaxContributors=2000,copyMaxRects=2000;
    const copyWhitespaceFree=s=>s.replace(/\s/gu,"");
    const copyFail=reason=>({state:"unavailable",reason});
    function copyHiddenOrUnselectable(parent){
        let p=parent,depth=0;
        for(;p&&depth<64;p=p.parentElement,depth++){
            const st=getComputedStyle(p);
            if(p.hidden||st.display==="none"||st.visibility!=="visible"||Number(st.opacity)===0||p===parent&&st.userSelect==="none")return true;
        }
        return p!==null;
    }
    function copyContributors(range,root){
        const fragments=[],rects=[];
        let visited=0,contributors=0,rawUnits=0;
        const cap=()=>{if(++visited>copyMaxVisited)throw Error("scan_limit");};
        function consume(node){
            const first=node===range.startContainer?range.startOffset:0,
                last=node===range.endContainer?range.endOffset:node.length;
            if(last<=first)return;
            // Check the ACTUAL selected slice, not the rest of the text node.
            const selected=String(node.nodeValue||"").slice(first,last);
            if(!selected.trim())return;
            const parent=node.parentElement;
            if(!parent||node.getRootNode()!==document)throw Error("blocked_selection");
            const part=document.createRange();part.setStart(node,first);part.setEnd(node,last);
            const partRects=part.getClientRects();if(partRects.length>copyMaxRects)throw Error("scan_limit");
            const real=Array.from(partRects).filter(r=>r.width>0&&r.height>0);
            // Hidden text/opaque decorations are not contributors. Later exact
            // non-whitespace comparison means they cannot leak via toString().
            if(!real.length||copyHiddenOrUnselectable(parent))return;
            if(obsPrivate(parent)||parent.shadowRoot)throw Error("blocked_selection");
            if(++contributors>copyMaxContributors||rects.length+real.length>copyMaxRects)throw Error("scan_limit");
            rawUnits+=selected.length;if(rawUnits>copyMaxTextUnits*2)throw Error("too_long");
            fragments.push(selected);for(const r of real)rects.push({r,parent});
        }
        try{
            const common=range.commonAncestorContainer;
            if(common.nodeType===Node.TEXT_NODE){cap();consume(common);}
            else{
                const filter={acceptNode(node){cap();
                    if(!range.intersectsNode(node))return NodeFilter.FILTER_REJECT; // prune unrelated branch
                    return node.nodeType===Node.TEXT_NODE?NodeFilter.FILTER_ACCEPT:NodeFilter.FILTER_SKIP;
                }};
                const walker=document.createTreeWalker(root,NodeFilter.SHOW_ELEMENT|NodeFilter.SHOW_TEXT,filter);
                for(let node=walker.nextNode();node;node=walker.nextNode())consume(node);
            }
        }catch(e){return copyFail(["scan_limit","blocked_selection","too_long"].includes(e?.message)?e.message:"range_changed");}
        return {fragments,rects};
    }
    function selectionAtLocal(req){
        const gesture=localCopyGesture;localCopyGesture=null;
        if(!gesture||gesture.token!==req.copy_token||gesture.until<Date.now())return copyFail("gesture_expired");
        if(!Number.isFinite(req.x)||!Number.isFinite(req.y)||req.x<0||req.x>=1||req.y<0||req.y>=1)return copyFail("invalid_point");
        const selection=window.getSelection();
        if(!selection||selection.isCollapsed||selection.rangeCount!==1)return {state:"outside",reason:"no_selection"};
        const range=selection.getRangeAt(0),vp=window.visualViewport;
        const ancestor=range.commonAncestorContainer,root=ancestor.nodeType===Node.ELEMENT_NODE?ancestor:ancestor.parentElement;
        if(!root||root.getRootNode()!==document)return copyFail("blocked_selection");
        const contributions=copyContributors(range,root);
        if(!contributions.fragments)return contributions;
        if(!contributions.fragments.length)return {state:"outside",reason:"no_visible_text"};
        // Preserve the browser's actual selection including whitespace/newlines. Never
        // assemble replacement text. Prove every non-whitespace char comes from exact,
        // ordinary rendered selected text; hidden/unselectable nodes cannot leak.
        const text=selection.toString();
        if(!text.trim())return {state:"outside",reason:"no_visible_text"};
        if(text.length>copyMaxTextUnits)return copyFail("too_long");
        if(copyWhitespaceFree(text)!==copyWhitespaceFree(contributions.fragments.join("")))return copyFail("blocked_selection");
        const unsafeUrl=/(?:https?:\/\/[^\s/?#]*@|[?&#](?:token|access_token|api_key|key|secret|password|session|session_id|auth|signature|sig|code)=)/i;
        if(authMarker.test(text)||unsafeUrl.test(text)||obsSecretPattern.test(text.replace(/https?:\/\//gi,"")))return copyFail("blocked_selection");
        const left=vp?.offsetLeft||0,top=vp?.offsetTop||0,right=left+(vp?.width||innerWidth),bottom=top+(vp?.height||innerHeight);
        const x=left+req.x*(right-left),y=top+req.y*(bottom-top);
        const inView=r=>r.width>0&&r.height>0&&r.right>left&&r.left<right&&r.bottom>top&&r.top<bottom;
        const rangeRects=range.getClientRects();if(rangeRects.length>copyMaxRects)return copyFail("scan_limit");
        const selected=Array.from(rangeRects).filter(inView);
        const rendered=contributions.rects.filter(q=>inView(q.r));
        if(!selected.length||!rendered.length)return {state:"outside",reason:"no_visible_selection"};
        const reversed=selection.focusNode===range.startContainer&&selection.focusOffset===range.startOffset;
        let line=null,focusX=null;
        try{
            if(selection.focusNode){const at=document.createRange();at.setStart(selection.focusNode,selection.focusOffset);at.collapse(true);
                const caret=Array.from(at.getClientRects()).find(r=>r.height>0&&r.bottom>top&&r.top<bottom);
                if(caret){line=caret;focusX=caret.left;}}
        }catch(_){}
        if(!line){line=rendered[reversed?0:rendered.length-1].r;focusX=reversed?line.left:line.right;}
        const rowKnown=line.height>0&&line.height<=Math.min(96,(bottom-top)*.35),slop=Math.min(12,Math.max(3,line.height*.35));
        const direct=selected.some(r=>x>=r.left-4&&x<=r.right+4&&y>=r.top-4&&y<=r.bottom+4);
        const focusRow=rowKnown&&y>=line.top-slop&&y<=line.bottom+slop;
        // A drag can end in the blank gap between genuinely selected paragraphs.
        // Only bridge a bounded gap between actual visible text rectangles, on
        // the horizontal span of those rows, or close to the actual focus caret.
        let above=null,below=null;
        for(const {r} of rendered){
            if(r.bottom<=y&&(!above||r.bottom>above.bottom))above=r;
            if(r.top>=y&&(!below||r.top<below.top))below=r;
        }
        const gapLimit=Math.min(120,Math.max(24,Math.min(40,line.height)*3),(bottom-top)*.3);
        const gap=above&&below&&below.top-above.bottom<=gapLimit&&x>=Math.min(above.left,below.left)-32&&x<=Math.max(above.right,below.right)+32;
        const nearFocus=rowKnown&&y>=line.top-gapLimit&&y<=line.bottom+gapLimit&&Math.abs(x-focusX)<=Math.min(64,gapLimit);
        if(!direct&&!focusRow&&!gap&&!nearFocus)return {state:"outside",reason:"drag_endpoint_outside"};
        // Validate a point on actual selected, visible ordinary text, not the
        // decorative image/icon on which the mouse may have ended. Check three
        // nearest text rectangles only; no hidden/overlay extraction.
        const sampleX=focusRow?focusX:x,sampleY=focusRow?(line.top+line.bottom)/2:y;
        const ranked=rendered.map(q=>{
            const r=q.r,rl=Math.max(left,r.left),rr=Math.min(right,r.right),rt=Math.max(top,r.top),rb=Math.min(bottom,r.bottom);
            const px=Math.max(rl+Math.min(.5,(rr-rl)/2),Math.min(sampleX,rr-Math.min(.5,(rr-rl)/2))),
                py=Math.max(rt+Math.min(.5,(rb-rt)/2),Math.min(sampleY,rb-Math.min(.5,(rb-rt)/2)));
            return {...q,px,py,distance:Math.hypot(px-sampleX,py-sampleY)};
        }).sort((a,b)=>a.distance-b.distance).slice(0,3);
        if(!ranked.some(q=>{const hit=document.elementFromPoint(q.px,q.py);return hit&&!obsPrivate(hit)&&!hit.shadowRoot&&visible(hit,true)&&
            (hit===q.parent||q.parent.contains(hit)||hit.contains(q.parent))&&range.intersectsNode(hit);} ))return copyFail("blocked_hit");
        const result={state:"selected",text,document_id:documentId};
        // No IPC cap changes: conservative serialized size including slash escapes
        // leaves margin under the existing 28k response / 32k message limits.
        if(new TextEncoder().encode(JSON.stringify(result).replace(/\//g,"\\/")).length>copyMaxReplyBytes)return copyFail("too_long");
        return result;
    }
