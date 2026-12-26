// Bounded, opt-in procedural literal text hiding. Only compiled domain-scoped rules reach this code.
function tvBridgeTextRule(encoded) {
    if (typeof encoded !== 'string') return null;
    const p = encoded.split('\x1f');
    return p.length === 3 && !p[0] && p[1] && p[2] ? {selector:p[1], text:p[2]} : null;
}
function tvBridgeTextMatches(doc, element, needle) {
    // Never concatenate an arbitrarily large subtree. If truncated, fail open.
    const walker = doc.createTreeWalker(element, 4);
    let text = '', count = 0, node;
    while ((node = walker.nextNode())) {
        if (++count > 128 || node.data.length > 8192 - text.length) return false;
        text += node.data;
    }
    return text.includes(needle);
}
function tvBridgeHideText(doc, encoded) {
    if (!Array.isArray(encoded) || !encoded.length || !doc.defaultView) return;
    const win = doc.defaultView;
    const rules = encoded.slice(0, 32).map(tvBridgeTextRule).filter(Boolean).filter(rule => {
        try { doc.createElement('div').matches(rule.selector); return true; } catch (_) { return false; }
    });
    if (!rules.length) return;
    const marker = 'data-tvbridge-text-' + Math.random().toString(36).slice(2);
    const sink = tvBridgeCosmeticStyles(doc);
    sink.add('[' + marker + ']{display:none!important}');
    // Native selector engine narrows candidate discovery; include old markers for reversible hiding.
    const candidateSelector = rules.map(rule => rule.selector).concat('[' + marker + ']').join(',');
    let pending = [], queued = new Map(), active = null, timer = 0, visits = 0, stopped = false;
    const MAX_VISITS = 40000, MAX_QUEUE = 128;
    const attach = sink.attach;
    function enqueue(element, tree) {
        if (!element || element.nodeType !== 1 || !element.isConnected) return;
        if (queued.has(element)) {
            if (tree) queued.get(element).tree = true;
            return;
        }
        if (pending.length >= MAX_QUEUE) return;
        const task = {element,tree};
        queued.set(element,task);
        pending.push(task);
    }
    function evaluate(element) {
        if (!element.isConnected || element === doc.documentElement || element === doc.body || sink.owns(element)) return;
        let hide = false;
        for (const rule of rules) {
            if (element.matches(rule.selector) && tvBridgeTextMatches(doc,element,rule.text)) {
                hide = true; break;
            }
        }
        if (hide && !element.hasAttribute(marker)) element.setAttribute(marker,'');
        else if (!hide && element.hasAttribute(marker)) element.removeAttribute(marker);
    }
    function schedule() {
        if (!timer && !stopped && !doc.hidden && (active || pending.length)) timer = win.setTimeout(run, 40);
    }
    function run() {
        timer = 0;
        if (stopped || doc.hidden) return;
        attach();
        const start = win.performance.now();
        let steps = 0;
        while ((active || pending.length) && steps++ < 160 && win.performance.now() - start < 8) {
            if (++visits > MAX_VISITS) { pending=[]; queued.clear(); active=null; observer.disconnect(); stopped=true; return; }
            if (!active) {
                const task = pending.shift();
                queued.delete(task.element);
                if (!task.element.isConnected) continue;
                evaluate(task.element);
                if (task.tree) {
                    // Native query is synchronous; bound retained results and processing separately.
                    // If too broad, fail open rather than retain a large static NodeList.
                    const nodes = task.element.querySelectorAll(candidateSelector);
                    if (nodes.length <= 4000) active = {nodes, index:0};
                }
            } else {
                if (active.index < active.nodes.length) evaluate(active.nodes[active.index++]);
                else active = null;
            }
        }
        schedule();
    }
    function ancestors(element) {
        for (let depth=0; element && depth<12; depth++, element=element.parentElement) enqueue(element,false);
    }
    const observer = new win.MutationObserver(records => {
        // Bound mutation processing; never poll or rescan the full page on each change.
        for (let i=0; i<Math.min(records.length,128); i++) {
            const m=records[i];
            if (m.type==='attributes' && m.attributeName===marker) continue;
            const el=m.target.nodeType===1 ? m.target : m.target.parentElement;
            if (el && sink.owns(el)) continue;
            ancestors(el);
            if (m.type==='attributes') enqueue(el,true);
            if (m.type==='childList') for (let k=0;k<Math.min(m.addedNodes.length,64);k++) {
                const node=m.addedNodes[k];
                if (node.nodeType===1 && !sink.owns(node)) enqueue(node,true);
            }
        }
        schedule();
    });
    observer.observe(doc,{subtree:true,childList:true,characterData:true,attributes:true});
    doc.addEventListener('visibilitychange',schedule);
    win.addEventListener('pagehide',event=>{
        if (!event.persisted) {stopped=true;observer.disconnect();if(timer)win.clearTimeout(timer);}
    });
    attach();
    enqueue(doc.documentElement,true);
    schedule();
}
