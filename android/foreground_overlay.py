"""Compile-time removal of temporary P0 telemetry, not functional engine recovery."""
def select(flag, engine, activity, webview):
    if flag not in ("0", "1"):
        raise SystemExit("Invalid TV_BRIDGE_FOREGROUND_DIAGNOSTICS flag")
    if flag == "1":
        return engine, activity, webview
    def one(text, old, new=""):
        if text.count(old) != 1:
            raise SystemExit("Foreground diagnostics anchor changed: " + old[:100])
        return text.replace(old, new, 1)
    def block(text, start, end):
        if text.count(start) != 1 or text.count(end) != 1:
            raise SystemExit("Foreground diagnostics block changed: " + start)
        i=text.index(start)
        j=text.index(end,i)
        return text[:i]+text[j:]
    engine=block(engine,"    private var diagnosticContext:","    fun label(engine:")
    engine=one(engine,'    fun label(engine:', '    fun panelCheckpoint(stage: String) {}\n    fun label(engine:')
    engine=block(engine,"    @Synchronized fun logLifecycle(","    fun showNotice(")
    for line in ('        initializeDiagnostics(context)\n',
                 '        logLifecycle("engine_selected")\n',
                 '        logLifecycle("webview_initialization_recovery")\n'):
        engine=one(engine,line)
    activity=one(activity,'            BridgeEngineSelection.logTestAction(action, "start")\n')
    activity=one(activity,'''                    "page.current" -> {
                        val tab = current()
                        out.put("page", page(tab))
                        if (!tab.incognito && !com.phlox.tvwebbrowser.AppContext.kidsProfile)
                            out.put("lifecycle_diagnostics", BridgeEngineSelection.lifecycleDiagnostics())
                    }''','                    "page.current" -> out.put("page", page(current()))')
    activity=one(activity,'''            } finally {
                BridgeEngineSelection.logTestAction(action, out.optString("state", "interrupted"))
            }''','            }')
    for event in ('pause finishing=$isFinishing changing=$isChangingConfigurations',
                  'focus=$hasFocus','trimMemory=$level',
                  'stop finishing=$isFinishing changing=$isChangingConfigurations',
                  'destroy finishing=$isFinishing changing=$isChangingConfigurations','resume'):
        activity=one(activity,'        BridgeEngineSelection.logLifecycle("'+event+'")\n')
    webview=one(webview,'            com.phlox.tvwebbrowser.activity.main.BridgeEngineSelection.logLifecycle("renderer_gone crash=$didCrash")\n')
    forbidden=("logLifecycle(", "logTestAction(", "lifecycleDiagnostics(", "tv_bridge_lifecycle_v1",
               "TVBridgeLifecycle", "getHistoricalProcessExitReasons", "lifecycle_diagnostics")
    for source in (engine,activity,webview):
        if any(marker in source for marker in forbidden):
            raise SystemExit("Foreground diagnostics residue; inspect new call sites")
    return engine,activity,webview
