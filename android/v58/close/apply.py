from pathlib import Path
import sys,shutil
root=Path(sys.argv[1]);here=Path(__file__).parent
base='app/src/main/java/com/phlox/tvwebbrowser/activity/main/'
shutil.copyfile(here/'BridgeCloseBatch.kt',root/(base+'BridgeCloseBatch.kt'))
p=root/(base+'MainActivity.kt');s=p.read_text()
a='''            if (action == "browser.screenshot" || action == "page.dom_read")
                return executeSafeObservationBridge(first, steps.length() == 1)
'''
assert s.count(a)==1
s=s.replace(a,a+'''            if (steps.length() > 1 && (0 until steps.length()).any {
                    steps.optJSONObject(it)?.optString("action") == "tabs.close" }) {
                if (steps.length() !in 2..8 || !(0 until steps.length()).all {
                        steps.optJSONObject(it)?.optString("action") == "tabs.close" })
                    return org.json.JSONObject().put("error", "invalid_close_batch")
                return executeBridgeTabCloseBatch(steps)
            }
''')
a='    private suspend fun executeBridgeLegacy(command: org.json.JSONObject): org.json.JSONObject {'
assert s.count(a)==1
s=s.replace(a,(here/'batch_handler.kt').read_text()+'\n'+a)
p.write_text(s)
