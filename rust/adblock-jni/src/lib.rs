//! Shared native engine, no Chromium/Gecko dependency, no networking or page execution.
use adblock::{Engine, FilterSet, lists::{FilterFormat, ParseOptions}, request::Request};
use jni::{JNIEnv, objects::{JClass, JString}, sys::{jboolean, jstring}};
use serde_json::{Value, json};
use std::{panic::{AssertUnwindSafe, catch_unwind}, sync::{Arc, RwLock}};

mod preprocess;
mod snapshot;
mod procedural_compat;
mod scriptlets;
mod redirects;
mod rewrite_guard;

const MAX_LIST_BYTES: usize = 64 * 1024 * 1024;
const MAX_URL: usize = 16384;
pub(crate) struct GuardedEngine { engine:Engine, guard:rewrite_guard::Guard }
impl std::ops::Deref for GuardedEngine {
    type Target=Engine;
    fn deref(&self)->&Engine{&self.engine}
}
impl std::ops::DerefMut for GuardedEngine {
    fn deref_mut(&mut self)->&mut Engine{&mut self.engine}
}
static ACTIVE: RwLock<Option<Arc<GuardedEngine>>> = RwLock::new(None);

fn compile(lists: &Value) -> Result<GuardedEngine, String> {
    let (resolved,guard)=rewrite_guard::apply(lists);
    Ok(GuardedEngine{engine:compile_guarded(&resolved)?,guard})
}
fn compile_guarded(lists: &Value) -> Result<Engine, String> {
    let lists = lists.as_array().ok_or("invalid_lists")?;
    if lists.is_empty() || lists.len() > 64 { return Err("invalid_list_count".into()); }
    let mut total = 0usize;
    let mut set = FilterSet::new(false);
    for list in lists {
        let body = list["text"].as_str().ok_or("invalid_text")?;
        total = total.checked_add(body.len()).ok_or("list_limit")?;
        if total > MAX_LIST_BYTES { return Err("list_limit".into()); }
        // Do not let unprocessed branches silently change exceptions or blocking.
        if body.lines().any(|l| {
            let s = l.trim_start();
            s.starts_with("!#if") || s.starts_with("!#else") ||
            s.starts_with("!#endif") || s.starts_with("!#include")
        }) { return Err("unresolved_directive".into()); }
        let format = match list["format"].as_str() {
            Some("standard") => FilterFormat::Standard,
            Some("hosts") => FilterFormat::Hosts,
            _ => return Err("invalid_format".into()),
        };
        let input=if matches!(format,FilterFormat::Standard){procedural_compat::normalize(body).0}else{body.to_owned()};
        set.add_filter_list(input, ParseOptions { format, ..Default::default() });
    }
    Ok(Engine::new_with_filter_set(set))
}

fn active() -> Option<Arc<GuardedEngine>> {
    ACTIVE.read().ok().and_then(|g| g.clone())
}

fn install(engine: GuardedEngine) -> bool {
    let Ok(mut lock) = ACTIVE.write() else { return false; };
    // Queries clone Arc and release lock before matching. Old engine remains alive
    // only for in-flight requests; no use-after-free, no lock during compilation.
    *lock = Some(Arc::new(engine));
    true
}

fn decision(engine: &GuardedEngine, url: &str, source: &str, kind: &str, method: &str) -> Value {
    if url.len() > MAX_URL || source.len() > MAX_URL || kind.len() > 32 || method.len() > 16 {
        return json!({"error":"input_limit"});
    }
    let Ok(req) = Request::new(url, source, kind, method) else {
        return json!({"error":"invalid_request"});
    };
    let result = engine.check_network_request(&req);
    json!({
        "blocked": result.should_block(),
        "exception": result.exception.is_some(),
        "important": result.important,
        "redirect": result.redirect.as_ref().filter(|v| redirects::safe_redirect(v,kind)),
        "rewritten_url": result.rewritten_url.filter(|_| !engine.guard.protects_host(&req.hostname))
    })
}

fn cosmetics(engine: &Engine, url: &str) -> Value {
    if url.len() > MAX_URL { return json!({"error":"input_limit"}); }
    let res = engine.url_cosmetic_resources(url);
    let mut selectors: Vec<_> = res.hide_selectors.into_iter().collect();
    selectors.sort_unstable();
    let mut procedural: Vec<_> = res.procedural_actions.into_iter().collect();
    procedural.sort_unstable();
    let mut exceptions: Vec<_> = res.exceptions.into_iter().collect();
    exceptions.sort_unstable();
    json!({"selectors":selectors,"procedural":procedural,
        "exceptions":exceptions,"generichide":res.generichide,
        "scriptlets_ready":false})
}

fn generic(engine: &Engine, url: &str, input: &Value) -> Value {
    if url.len() > MAX_URL { return json!({"error":"input_limit"}); }
    let strings = |key: &str| -> Option<Vec<String>> {
        let a = input[key].as_array()?;
        if a.len() > 256 { return None; }
        a.iter().map(|v| v.as_str().filter(|s| s.len() <= 256).map(str::to_owned)).collect()
    };
    let (Some(classes), Some(ids)) = (strings("classes"), strings("ids")) else {
        return json!({"error":"input_limit"});
    };
    let res = engine.url_cosmetic_resources(url);
    if res.generichide { return json!({"selectors":[]}); }
    let mut selectors = engine.hidden_class_id_selectors(classes, ids, &res.exceptions);
    selectors.sort_unstable();
    selectors.dedup();
    json!({"selectors":selectors})
}

fn read(env: &mut JNIEnv, value: &JString) -> Result<String, String> {
    env.get_string(value).map(|v| v.into()).map_err(|_| "jni_string".into())
}

fn output(env: &mut JNIEnv, f: impl FnOnce(&mut JNIEnv) -> Result<Value,String>) -> jstring {
    let value = match catch_unwind(AssertUnwindSafe(|| f(env))) {
        Ok(Ok(value)) => value,
        Ok(Err(error)) => json!({"error":error}),
        Err(_) => json!({"error":"native_panic"}),
    };
    env.new_string(value.to_string()).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_phlox_tvwebbrowser_browser_adblock_BridgeRustNative_nativeInstall(
    mut env: JNIEnv, _class: JClass, input: JString,
) -> jstring {
    output(&mut env, |env| {
        let text = read(env, &input)?;
        if text.len() > MAX_LIST_BYTES + 8*1024*1024 { return Err("list_limit".into()); }
        let lists = serde_json::from_str(&text).map_err(|_| "invalid_json")?;
        let mut engine = compile(&lists)?;
        let resources = scriptlets::attach(&mut engine)?;
        Ok(json!({"ready":install(engine),"scriptlet_resources":resources}))
    })
}

// Only the private list service calls this; never expose arbitrary filesystem
// paths or manifests through the remote API.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_phlox_tvwebbrowser_browser_adblock_BridgeRustNative_nativeInstallSnapshot(
    mut env: JNIEnv, _class: JClass, root: JString, input: JString,
) -> jstring {
    output(&mut env, |env| {
        let root = read(env,&root)?;
        let data = read(env,&input)?;
        if root.len()>4096 || data.len()>256*1024 { return Err("manifest_limit".into()); }
        let manifest = serde_json::from_str(&data).map_err(|_|"invalid_manifest")?;
        let (mut engine,mut report)=snapshot::build(std::path::Path::new(&root),&manifest)?;
        report["scriptlet_resources"]=json!(scriptlets::attach(&mut engine)?);
        report["inert_redirect_resources"]=json!(redirects::resources().len());
        report["ready"]=json!(install(engine));
        Ok(report)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_phlox_tvwebbrowser_browser_adblock_BridgeRustNative_nativeClear(
    _env: JNIEnv, _class: JClass,
) -> jboolean {
    catch_unwind(AssertUnwindSafe(|| {
        let Ok(mut guard)=ACTIVE.write() else{return false;};
        *guard=None;true
    })).unwrap_or(false) as jboolean
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_phlox_tvwebbrowser_browser_adblock_BridgeRustNative_nativeCheck(
    mut env: JNIEnv, _class: JClass, url: JString, source: JString, kind: JString, method: JString,
) -> jboolean {
    // Hot path has no JSON encoding and returns only a boolean. Redirects and
    // rewritten URLs are not claimed supported by this fast path.
    catch_unwind(AssertUnwindSafe(|| {
        let Some(engine) = active() else { return false; };
        let (Ok(url), Ok(source), Ok(kind), Ok(method)) =
            (read(&mut env,&url),read(&mut env,&source),read(&mut env,&kind),read(&mut env,&method))
            else { return false; };
        if url.len()>MAX_URL || source.len()>MAX_URL || kind.len()>32 || method.len()>16 {return false;}
        Request::new(&url,&source,&kind,&method).ok()
            .is_some_and(|r| engine.check_network_request(&r).should_block())
    })).unwrap_or(false) as jboolean
}

// WebView may only tell us a set of plausible resource types. Do not block
// on one guessed type when another plausible type has an exception.
fn check_types(engine:&Engine,url:&str,source:&str,mask:i32,method:&str)->bool {
    const TYPES:[&str;12]=["other","script","image","stylesheet","object","subdocument",
        "xmlhttprequest","ping","media","font","websocket","document"];
    if mask<=0 || mask & !4095 != 0 || url.len()>MAX_URL || source.len()>MAX_URL || method.len()>16 {return false;}
    TYPES.iter().enumerate().filter(|(i,_)|mask & (1<<i)!=0).all(|(_,kind)|
        Request::new(url,source,kind,method).ok().is_some_and(|r|engine.check_network_request(&r).should_block()))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_phlox_tvwebbrowser_browser_adblock_BridgeRustNative_nativeCheckTypes(
    mut env:JNIEnv,_class:JClass,url:JString,source:JString,mask:jni::sys::jint,method:JString,
)->jboolean{
    catch_unwind(AssertUnwindSafe(||{
        let Some(engine)=active() else{return false;};
        let(Ok(url),Ok(source),Ok(method))=(read(&mut env,&url),read(&mut env,&source),read(&mut env,&method))
            else{return false;};
        check_types(&engine,&url,&source,mask,&method)
    })).unwrap_or(false) as jboolean
}

// -1 means the decision is unavailable; callers fail open and can distinguish
// this from a deliberate allow. No per-request JSON on the hot path.
fn outcome(engine:&Engine,url:&str,source:&str,kind:&str,method:&str)->i32{
    if url.len()>MAX_URL||source.len()>MAX_URL||kind.len()>32||method.len()>16{return -1;}
    match Request::new(url,source,kind,method){
        Ok(r)=>i32::from(engine.check_network_request(&r).should_block()),
        Err(_)=>-1
    }
}
fn types_outcome(engine:&Engine,url:&str,source:&str,mask:i32,method:&str)->i32{
    const TYPES:[&str;12]=["other","script","image","stylesheet","object","subdocument",
        "xmlhttprequest","ping","media","font","websocket","document"];
    if mask<=0||mask & !4095 !=0{return -1;}
    for (i,kind) in TYPES.iter().enumerate(){
        if mask & (1<<i)==0{continue;}
        let result=outcome(engine,url,source,kind,method);
        if result!=1{return result;}
    }
    1
}
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_phlox_tvwebbrowser_browser_adblock_BridgeRustNative_nativeCheckOutcome(
    mut env:JNIEnv,_class:JClass,url:JString,source:JString,kind:JString,method:JString,
)->jni::sys::jint{
    catch_unwind(AssertUnwindSafe(||{
        let Some(engine)=active() else{return -1;};
        let(Ok(url),Ok(source),Ok(kind),Ok(method))=(read(&mut env,&url),read(&mut env,&source),read(&mut env,&kind),read(&mut env,&method))
            else{return -1;};
        outcome(&engine,&url,&source,&kind,&method)
    })).unwrap_or(-1)
}
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_phlox_tvwebbrowser_browser_adblock_BridgeRustNative_nativeCheckTypesOutcome(
    mut env:JNIEnv,_class:JClass,url:JString,source:JString,mask:jni::sys::jint,method:JString,
)->jni::sys::jint{
    catch_unwind(AssertUnwindSafe(||{
        let Some(engine)=active() else{return -1;};
        let(Ok(url),Ok(source),Ok(method))=(read(&mut env,&url),read(&mut env,&source),read(&mut env,&method))
            else{return -1;};
        types_outcome(&engine,&url,&source,mask,&method)
    })).unwrap_or(-1)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_phlox_tvwebbrowser_browser_adblock_BridgeRustNative_nativeExplain(
    mut env: JNIEnv, _class: JClass, url: JString, source: JString, kind: JString, method: JString,
) -> jstring {
    output(&mut env, |env| {
        let engine = active().ok_or("not_ready")?;
        Ok(decision(&engine,&read(env,&url)?,&read(env,&source)?,&read(env,&kind)?,&read(env,&method)?))
    })
}

// Separate from diagnostic output. Future renderer adapters may invoke only
// for their actual document; no remote caller can request executable script.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_phlox_tvwebbrowser_browser_adblock_BridgeRustNative_nativeScriptlet(
    mut env: JNIEnv, _class: JClass, url: JString,
) -> jstring {
    output(&mut env, |env| {
        let engine = active().ok_or("not_ready")?;
        Ok(json!({"script":scriptlets::script(&engine,&read(env,&url)?)}))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_phlox_tvwebbrowser_browser_adblock_BridgeRustNative_nativeCosmetic(
    mut env: JNIEnv, _class: JClass, url: JString,
) -> jstring {
    output(&mut env, |env| {
        let engine = active().ok_or("not_ready")?;
        Ok(cosmetics(&engine,&read(env,&url)?))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_phlox_tvwebbrowser_browser_adblock_BridgeRustNative_nativeGeneric(
    mut env: JNIEnv, _class: JClass, url: JString, input: JString,
) -> jstring {
    output(&mut env, |env| {
        let engine = active().ok_or("not_ready")?;
        let text = read(env,&input)?;
        if text.len()>150000 { return Err("input_limit".into()); }
        let data = serde_json::from_str(&text).map_err(|_|"invalid_json")?;
        Ok(generic(&engine,&read(env,&url)?,&data))
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    fn engine(rules: &str) -> GuardedEngine {
        compile(&json!([{"text":rules,"format":"standard"}])).unwrap()
    }
    #[test]
    fn network_and_exceptions() {
        let e = engine("||ads.test^\n@@||ads.test/allowed.js$script\n||example.test/promos/$image\n");
        assert_eq!(decision(&e,"https://ads.test/a.js","https://example.test/","script","GET")["blocked"],true);
        assert_eq!(decision(&e,"https://ads.test/allowed.js","https://example.test/","script","GET")["blocked"],false);
        assert_eq!(decision(&e,"https://example.test/promos/banner.png","https://example.test/","image","GET")["blocked"],true);
    }
    #[test]
    fn ambiguous_type_keeps_exception_and_uses_actual_method(){
        let e=engine("||ads.test^\n@@||ads.test/a$xmlhttprequest\n||script.test^$script");
        assert!(check_types(&e,"https://ads.test/b","https://example.test",2|64|1,"GET"));
        assert!(!check_types(&e,"https://ads.test/a","https://example.test",2|64|1,"GET"));
        assert!(!check_types(&e,"https://script.test/x","https://example.test",2|64,"GET"));
        assert!(check_types(&e,"https://script.test/x","https://example.test",2,"GET"));
    }
    #[test]
    fn inert_redirect_and_exception(){
        let mut e=engine("||ads.test^$script,redirect=noopjs\n@@||ads.test/allowed.js$script");
        scriptlets::attach(&mut e).unwrap();
        let a=decision(&e,"https://ads.test/a.js","https://example.test/","script","GET");
        assert_eq!(a["blocked"],true);
        assert!(redirects::safe_redirect(a["redirect"].as_str().unwrap(),"script"));
        let b=decision(&e,"https://ads.test/allowed.js","https://example.test/","script","GET");
        assert_eq!(b["blocked"],false);
    }
    #[test]
    fn removeparam_preserves_other_values_and_exceptions(){
        let e=engine("||example.test^$removeparam=utm_source\n||example.test^$removeparam=other_tracker");
        let a=decision(&e,"https://example.test/a?keep=1&utm_source=x&keep=2","https://example.test/","document","GET");
        assert_eq!(a["blocked"],false);
        assert_eq!(a["rewritten_url"],"https://example.test/a?keep=1&keep=2");
        // The entire exception host is protected, including all parameters.
        // A different host is still cleaned.
        let e=engine("*$removeparam=utm_source\n@@||example.test/keep$removeparam=utm_source\n*$removeparam=other_tracker");
        let b=decision(&e,"https://example.test/keep?utm_source=x","https://example.test/","document","GET");
        assert!(b["rewritten_url"].is_null());
        let c=decision(&e,"https://sub.example.test/a?utm_source=x&other_tracker=y","https://example.test/","document","GET");
        assert!(c["rewritten_url"].is_null());
        let d=decision(&e,"https://other.test/a?keep=1&utm_source=x&other_tracker=y","https://example.test/","document","GET");
        assert_eq!(d["rewritten_url"],"https://other.test/a?keep=1");
    }
    #[test]
    fn native_outcomes_distinguish_error_allow_and_block(){
        let e=engine("||ads.test^\n@@||ads.test/a$xmlhttprequest");
        assert_eq!(types_outcome(&e,"https://ads.test/b","https://example.test",2|64,"GET"),1);
        assert_eq!(types_outcome(&e,"https://ads.test/a","https://example.test",2|64,"GET"),0);
        assert_eq!(types_outcome(&e,"https://ads.test/a","https://example.test",0,"GET"),-1);
        assert_eq!(outcome(&e,&"a".repeat(MAX_URL+1),"https://example.test","script","GET"),-1);
    }
    #[test]
    fn cosmetic_and_generic() {
        let e=engine("example.test##.local-ad\n##.global-ad\nexample.test#@#.global-ad\nexample.test##div:has-text(Sponsorowane)\n");
        let result=cosmetics(&e,"https://example.test/");
        assert!(result["selectors"].as_array().unwrap().iter().any(|s|s==".local-ad"));
        assert!(!result["procedural"].as_array().unwrap().is_empty());
        assert_eq!(generic(&e,"https://example.test/",&json!({"classes":["global-ad"],"ids":[]}))["selectors"],json!([]));
        assert_eq!(generic(&e,"https://other.test/",&json!({"classes":["global-ad"],"ids":[]}))["selectors"],json!([".global-ad"]));
    }
    #[test]
    fn native_procedural_chain_serialization(){
        let e=engine("example.test##.chain:has-text(Sponsored) > .target\nexample.test##.label:has-text(Sponsored):xpath(ancestor::section[1])");
        let r=cosmetics(&e,"https://example.test/");
        let rules=r["procedural"].as_array().unwrap();
        let parsed:Vec<Value>=rules.iter().map(|x|serde_json::from_str(x.as_str().unwrap()).unwrap()).collect();
        println!("native procedural chain: {:?}",parsed);
        assert!(parsed.iter().any(|x|x["selector"].as_array().unwrap().iter().any(|op|op["type"]=="css-selector" && op["arg"].as_str().unwrap_or("").contains("> .target"))));
        assert!(parsed.iter().any(|x|x["selector"].as_array().unwrap().iter().any(|op|op["type"]=="xpath")));
    }
    #[test]
    fn nested_direct_child_compatibility_and_exception(){
        let e=engine("example.test##.slot:has(> .label:has-text(Sponsored))\nexcept.example.test#@#.slot:has(> .label:has-text(Sponsored))");
        let r=cosmetics(&e,"https://example.test/");
        let rules=r["procedural"].as_array().unwrap();
        assert!(rules.iter().any(|x|{
            let parsed:Value=serde_json::from_str(x.as_str().unwrap()).unwrap();
            parsed["selector"].as_array().is_some_and(|ops|
                ops.iter().any(|op|op["type"]=="has-text")&&ops.iter().any(|op|op["type"]=="upward"&&op["arg"]=="1"))
        }));
        assert!(cosmetics(&e,"https://except.example.test/")["procedural"].as_array().unwrap().is_empty());
    }
    #[test]
    fn hosts_and_unresolved_branches() {
        let e=compile(&json!([{"text":"0.0.0.0 tracker.test\n","format":"hosts"}])).unwrap();
        assert_eq!(decision(&e,"https://tracker.test/x","https://site.test/","script","GET")["blocked"],true);
        assert!(compile(&json!([{"text":"!#if env_firefox\n||test^\n!#endif","format":"standard"}])).is_err());
    }
    #[test]
    fn concurrent_swap_keeps_inflight_engine_alive() {
        install(engine("||first.test^"));
        let old=active().unwrap();
        install(engine("||second.test^"));
        let new=active().unwrap();
        let t=std::thread::spawn(move||decision(&old,"https://first.test/x","https://site.test","script","GET"));
        assert_eq!(t.join().unwrap()["blocked"],true);
        assert_eq!(decision(&new,"https://first.test/x","https://site.test","script","GET")["blocked"],false);
    }
}
