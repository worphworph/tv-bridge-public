// Only trusted compiled cosmetic rules; never fetch CSS or insert page-provided arbitrary code.
function tvBridgeCosmeticStyles(doc) {
    let sheet = null, style = null, started = false;
    let report = null, timer = 0, watching = false, attachedOnce = false;
    const win = doc.defaultView;
    function emit(kind,count=1) { if (report && count>0) report(kind,Math.min(5000,count)); }
    function setReport(fn) { report = fn; }
    function watch() {
        // A document without lifecycle/timer APIs still gets cosmetic CSS.
        if (watching || !win || typeof doc.addEventListener !== 'function' ||
            typeof win.addEventListener !== 'function' || typeof win.setInterval !== 'function' ||
            typeof win.clearInterval !== 'function') return;
        watching = true;
        function stop() { if (timer) win.clearInterval(timer); timer=0; }
        function resume() {
            stop();
            if (doc.hidden) return;
            attach();
            timer=win.setInterval(attach,2000);
        }
        doc.addEventListener('visibilitychange',resume);
        win.addEventListener('pageshow',resume);
        win.addEventListener('pagehide',stop);
        resume();
    }
    function attach() {
        if (sheet) {
            // Reuse one sheet, including after SPA code replaces the adopted sheet list.
            const sheets = doc.adoptedStyleSheets;
            if (!sheets.includes(sheet)) {
                try {
                    doc.adoptedStyleSheets = [...sheets, sheet];
                    if (attachedOnce) emit('css_reattached');
                    attachedOnce=true;
                } catch (_) { emit('css_attach_error'); }
            } else attachedOnce=true;
            return;
        }
        if (style) {
            const parent = doc.head || doc.documentElement;
            if (parent && style.parentNode !== parent) {
                try {
                    parent.appendChild(style);
                    if(attachedOnce) emit('css_reattached');
                    attachedOnce=true;
                } catch (_) { emit('css_attach_error'); }
            }
        }
    }
    function add(css) {
        if (!css) return;
        if (!started) {
            started = true;
            try {
                const Ctor = doc.defaultView && doc.defaultView.CSSStyleSheet;
                if (typeof Ctor === 'function' && 'adoptedStyleSheets' in doc) {
                    sheet = new Ctor();
                    sheet.replaceSync(css);
                    emit('css_installed',sheet.cssRules.length);
                    attach();
                    watch();
                    return;
                }
            } catch (_) {
                sheet = null;
            }
        }
        if (sheet) {
            // The native compiler emits one complete CSS rule per line. Isolate invalid rules.
            for (const rule of css.split('\n')) {
                if (rule.trim()) {
                    try { sheet.insertRule(rule, sheet.cssRules.length); emit('css_installed'); }
                    catch (_) { emit('css_parse_error'); }
                }
            }
            attach();
            watch();
            return;
        }
        if (!style) {
            style = doc.createElement('style');
            style.setAttribute('data-tvbro-hiding', '');
        }
        const before=style.sheet?.cssRules.length || 0;
        style.appendChild(doc.createTextNode(css));
        attach();
        try { emit('css_installed',Math.max(0,(style.sheet?.cssRules.length || 0)-before)); }
        catch (_) { emit('css_attach_error'); }
        watch();
    }
    return {add, attach, setReport, owns: node => !!style && (node === style || style.contains(node))};
}
