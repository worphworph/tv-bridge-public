//! Build-time pinned scriptlet resources. No runtime executable downloads.
use adblock::{Engine,resources::{Resource,ResourceType,MimeType}};
const BUNDLE:&str=include_str!(concat!(env!("OUT_DIR"),"/scriptlets.json"));
pub fn attach(engine:&mut Engine)->Result<usize,String>{
    let mut resources:Vec<Resource>=serde_json::from_str(BUNDLE).map_err(|_|"invalid_embedded_resources")?;
    if resources.len()>128||resources.iter().any(|r|r.permission.to_bits()!=0||
        !matches!(r.kind,ResourceType::Mime(MimeType::ApplicationJavascript|MimeType::FnJavascript))){
        return Err("invalid_embedded_resource_policy".into());
    }
    let count=resources.iter().filter(|r|matches!(r.kind,ResourceType::Mime(MimeType::ApplicationJavascript))).count();
    resources.extend(crate::redirects::resources());
    engine.use_resources(resources);
    Ok(count)
}
/// Advisory source coverage, not a claim about parser acceptance or matches.
pub fn public_names()->std::collections::BTreeSet<String>{
    let resources:Vec<Resource>=serde_json::from_str(BUNDLE).unwrap_or_default();
    resources.into_iter().filter(|r|matches!(r.kind,ResourceType::Mime(MimeType::ApplicationJavascript)))
        .flat_map(|r|std::iter::once(r.name).chain(r.aliases))
        .map(|name|name.strip_suffix(".js").unwrap_or(&name).to_owned()).collect()
}
pub fn audit(text:&str,names:&std::collections::BTreeSet<String>)->serde_json::Value{
    let (mut known,mut missing,mut malformed,mut nested_candidates,mut exceptions)=(0usize,0usize,0usize,0usize,0usize);
    let mut counts=std::collections::BTreeMap::<String,usize>::new();
    for line in text.lines(){
        let line=line.trim();
        if line.starts_with('!')||line.starts_with('['){continue;}
        if line.contains("#@#+js("){exceptions+=1;continue;}
        if let Some((_,args))=line.split_once("##+js("){
            let name=args.split([',',')']).next().unwrap_or("").trim().trim_end_matches(".js");
            if name.is_empty()||name.len()>80||!name.bytes().all(|b|b.is_ascii_alphanumeric()||b==b'-'||b==b'_'){
                malformed+=1;continue;
            }
            if names.contains(name){known+=1;}else{
                missing+=1;
                if counts.len()<128||counts.contains_key(name){*counts.entry(name.to_owned()).or_default()+=1;}
            }
        }else if let Some((_,selector))=line.split_once("##"){
            if (selector.contains(":has(")||selector.contains(":not("))&&
                [":has-text(",":matches-css(",":matches-css-before(",":matches-css-after(",":matches-attr(",":xpath(",":upward("].iter().any(|op|selector.contains(*op)){
                nested_candidates+=1;
            }
        }
    }
    let mut ranked:Vec<_>=counts.into_iter().collect();
    ranked.sort_by(|a,b|b.1.cmp(&a.1).then(a.0.cmp(&b.0)));
    serde_json::json!({"bundled_name_lines":known,"unbundled_name_lines":missing,"unclassified_lines":malformed,
        "exception_lines":exceptions,"nested_procedural_candidates":nested_candidates,
        "top_unbundled_names":ranked.into_iter().take(8).map(|(name,lines)|serde_json::json!({"name":name,"lines":lines})).collect::<Vec<_>>()})
}
pub fn script(engine:&Engine,url:&str)->String{
    if url.len()>16384||!(url.starts_with("https://")||url.starts_with("http://")){return String::new();}
    let code=engine.url_cosmetic_resources(url).injected_script;
    if code.is_empty()||code.len()>256*1024{return String::new();}
    format!("(()=>{{'use strict';const scriptletGlobals=Object.create(null);\n{code}\n}})();")
}
#[cfg(test)]
mod tests{
    use super::*;
    #[test]fn coverage_audit_counts_without_exposing_rule_bodies(){
        let names=std::collections::BTreeSet::from(["set".to_owned()]);
        let r=audit("! example.test##+js(ignored)\nexample.test##+js(set, secret)\nexample.test##+js(trusted-click-element, .x)\nexample.test#@#+js(set)\nexample.test##div:has(> span:has-text(ad))",&names);
        assert_eq!(r["bundled_name_lines"],1);
        assert_eq!(r["unbundled_name_lines"],1);
        assert_eq!(r["exception_lines"],1);
        assert_eq!(r["nested_procedural_candidates"],1);
        assert_eq!(r["top_unbundled_names"][0]["name"],"trusted-click-element");
        assert!(!r.to_string().contains("example.test"));
        assert!(!r.to_string().contains("secret"));
    }
    #[test]fn embedded_public_resources_and_domain_exceptions(){
        let mut e=crate::compile(&serde_json::json!([{"format":"standard","text":"example.test##+js(set, tvbridgeProbe, true)\nexcept.example.test#@#+js(set, tvbridgeProbe, true)\nexample.test##+js(trusted-set, otherProbe, true)\nprobe.test##+js(json-prune, ads)\nprobe.test##+js(aeld, click, unwantedListener)\nprobe.test##+js(no-xhr-if, url:tracker.test)\nprobe.test##+js(prevent-window-open, /tracker/)\nprobe.test##+js(noeval-if, /tvbridgeBlockedEval/)\nprobe.test##+js(spoof-css, .ad-probe, display, block)"}])).unwrap();
        let n=attach(&mut e).unwrap();
        if std::env::var_os("TVBRIDGE_SCRIPTLET_BUNDLE").is_none(){assert_eq!(n,0);return;}
        assert_eq!(n,19);
        let s=script(&e,"https://example.test/");
        assert!(s.contains("tvbridgeProbe"));
        assert!(!s.contains("otherProbe"));
        assert!(script(&e,"https://except.example.test/").is_empty());
        assert!(script(&e,"https://unrelated.test/").is_empty());
        assert!(script(&e,"file:///etc/passwd").is_empty());
        // All additional resources must compile through their canonical names.
        let mut extra=crate::compile(&serde_json::json!([{"format":"standard","text":"extra.test##+js(adjust-setInterval, tvbIntervalProbe)\nextra.test##+js(adjust-setTimeout, tvbTimeoutProbe)\nextra.test##+js(remove-attr, data-tvb-probe)\nextra.test##+js(call-nothrow, tvbProbeFn)\nextra.test##+js(xml-prune, tvbXmlProbe)"}])).unwrap();
        attach(&mut extra).unwrap();
        let additional=script(&extra,"https://extra.test/");
        for marker in ["tvbIntervalProbe","tvbTimeoutProbe","data-tvb-probe","tvbProbeFn","tvbXmlProbe"] {
            assert!(additional.contains(marker),"missing additional resource: {marker}");
        }
        assert!(script(&extra,"https://unrelated.test/").is_empty());
        let probe=script(&e,"https://probe.test/");
        for marker in ["ads","unwantedListener","tracker.test","tvbridgeBlockedEval",".ad-probe"]{assert!(probe.contains(marker),"missing resource: {marker}");}
        if let Ok(path)=std::env::var("TVBRIDGE_SCRIPTLET_TEST_OUTPUT"){
            std::fs::write(&path,s).unwrap();
            std::fs::write(format!("{path}.extra.js"),probe).unwrap();
        }
    }
}
