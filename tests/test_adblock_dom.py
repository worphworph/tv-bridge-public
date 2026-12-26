"""Real browser smoke test (desktop Chromium, not Android/Shield performance evidence)."""
import os, shutil, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

ROOT=Path(__file__).resolve().parents[1]
SCRIPTS=(ROOT/"android/BridgeCosmeticStyles.js").read_text()+"\n"+(ROOT/"android/BridgeRustProcedural.js").read_text()
HTML="""<!doctype html><html><head><meta charset=utf-8><script src="/block.js"></script></head>
<body><div class="banner">ordinary ad</div><article class="card">Sponsored</article>
<article id="pl" class="card">Sponsorowane</article><article id="legit" class="card">Article</article>
<div class="wrapper" id="sponsor-parent"><span class="label">REKLAMA</span></div>
<div class="wrapper" id="ordinary-parent"><span class="label">Article</span></div>
<div class="pseudo" id="pseudo-ad"></div><div class="resize" id="resize-ad">Resize me</div>
<div id="unsupported">Do not remove</div><div id="dynamic"></div>
<div class="chain" id="chain-ad">Sponsored<span class="target">Hide child</span><span class="target">Hide second</span><span class="other">Keep child</span></div>
<div class="chain" id="chain-ok">Article<span class="target">Keep this child</span></div>
<div class="sibling-anchor">Sponsored</div><div id="adjacent" class="target">Hide adjacent</div><div id="sibling-keep">Keep sibling</div>
<section id="xpath-ad"><div><span class="xpath-label">Sponsored</span></div></section>
<section id="xpath-ok"><span class="xpath-label">Article</span></section>
<div class="suffix flagged" id="suffix-ad">Sponsored</div><div class="suffix" id="suffix-ok">Sponsored</div><iframe src="/frame"></iframe></body></html>"""
class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path=="/block.js":
            body=SCRIPTS+"""
document.addEventListener('DOMContentLoaded',()=>{
 const sink=tvBridgeCosmeticStyles(document);
 sink.add('.banner{display:none!important}\\n.pseudo::after{content:"R E K L A M A"}\\n.resize{height:100px}');
 const op=(type,arg)=>({type,arg});
 const rule=(selector,action=null)=>JSON.stringify({selector,action});
 if(location.search!=='?off') window.fixtureStats=tvBridgeRustProcedural(document,[
 rule([op('css-selector','.card'),op('has-text','Sponsored')]),
 rule([op('css-selector','.card'),op('has-text','Sponsorowane')]),
 rule([op('css-selector','.label'),op('has-text','/^REKLAMA$/'),op('upward','.wrapper')]),
 rule([op('css-selector','.pseudo'),op('matches-css-after','content: /R.*E.*K.*L.*A.*M.*A/')]),
 rule([op('css-selector','.resize'),op('min-text-length','5')],op('style','height: 20px')),
 rule([op('css-selector','.chain'),op('has-text','Sponsored'),op('css-selector',' > .target')]),
 rule([op('css-selector','.sibling-anchor'),op('has-text','Sponsored'),op('css-selector',' + .target')]),
 rule([op('css-selector','.xpath-label'),op('has-text','Sponsored'),op('xpath','ancestor::section[1]')]),
 rule([op('css-selector','.suffix'),op('has-text','Sponsored'),op('css-selector','.flagged')]),
 rule([op('css-selector','#unsupported')],{type:'remove'}),
 rule([op('css-selector','#unsupported'),op('xpath','//body')])
 ]);
});
"""
            mime="application/javascript"
        elif self.path=="/frame":
            body='<!doctype html><script src="/block.js"></script><div class="banner">frame ad</div>';mime="text/html"
        else:
            body=HTML;mime="text/html"
        self.send_response(200);self.send_header("Content-Type",mime+"; charset=utf-8")
        self.send_header("Content-Security-Policy","default-src 'self'; style-src 'none'; script-src 'self'")
        self.end_headers();self.wfile.write(body.encode())
    def log_message(self,*args): pass

def main():
    from playwright.sync_api import sync_playwright
    server=ThreadingHTTPServer(("127.0.0.1",0),Handler)
    threading.Thread(target=server.serve_forever,daemon=True).start()
    url=f"http://127.0.0.1:{server.server_port}/"
    binary=os.environ.get("CHROME_BIN") or next((p for n in ("chromium","google-chrome","chromium-browser") if (p:=shutil.which(n))),None)
    if not binary: raise RuntimeError("System Chromium not found")
    try:
        with sync_playwright() as p:
            browser=p.chromium.launch(executable_path=binary,args=["--no-sandbox"])
            page=browser.new_page()
            errors=[];page.on("pageerror",lambda e:errors.append(str(e)))
            page.goto(url);page.locator(".banner").wait_for(state="hidden")
            page.locator(".card").first.wait_for(state="hidden")
            page.locator("#pl").wait_for(state="hidden")
            assert page.locator("#legit").is_visible()
            page.locator("#sponsor-parent").wait_for(state="hidden")
            assert page.locator("#ordinary-parent").is_visible()
            page.locator("#pseudo-ad").wait_for(state="hidden")
            page.wait_for_function("getComputedStyle(document.querySelector('#resize-ad')).height==='20px'")
            assert page.locator("#unsupported").is_visible()
            assert page.evaluate("fixtureStats.accepted") == 9
            assert page.evaluate("fixtureStats.unsupported") == 2
            for target in page.locator("#chain-ad .target").all(): target.wait_for(state="hidden")
            assert page.locator("#chain-ad .other").is_visible()
            assert page.locator("#chain-ok .target").is_visible()
            page.locator("#adjacent").wait_for(state="hidden")
            assert page.locator("#sibling-keep").is_visible()
            page.locator("#xpath-ad").wait_for(state="hidden")
            assert page.locator("#xpath-ok").is_visible()
            page.locator("#suffix-ad").wait_for(state="hidden")
            assert page.locator("#suffix-ok").is_visible()
            page.locator("#chain-ad").evaluate("(el)=>el.firstChild.data='Article'")
            for target in page.locator("#chain-ad .target").all(): target.wait_for(state="visible")
            page.locator("#sponsor-parent .label").evaluate("(el)=>el.textContent='REKLAMAREKLAMA'")
            page.locator("#sponsor-parent").wait_for(state="visible")
            page.frame_locator("iframe").locator(".banner").wait_for(state="hidden")
            page.locator("#dynamic").evaluate("(el)=>{el.innerHTML='<article class=card>Sponsored</article>'}")
            ad=page.locator("#dynamic .card");ad.wait_for(state="hidden")
            ad.evaluate("(el)=>{el.textContent='Article'}");ad.wait_for(state="visible")
            ad.evaluate("(el)=>{el.textContent='Sponsorowane'}");ad.wait_for(state="hidden")
            ad.evaluate("(el)=>{el.className='ordinary'}");page.locator("#dynamic .ordinary").wait_for(state="visible")
            page.goto(url+"?off")
            assert page.locator(".card").first.is_visible()
            assert page.locator("#pl").is_visible()
            assert not page.locator(".banner").is_visible()
            assert not errors, errors
            print(f"Chromium {browser.version}: strict CSP, English/Polish, frame, dynamic changes and independent switch PASS")
            browser.close()
    finally: server.shutdown()
if __name__=="__main__": main()
