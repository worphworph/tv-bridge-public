//! Fixed inert redirect resources copied byte-for-byte from pinned GPL-3.0 uBO
//! 0bfe527faaf1a204d893c1431ee18e915055c173/src/web_accessible_resources.
//! No executable code supplied by a filter list or arbitrary remote data URL.
use adblock::resources::Resource;
const BUNDLE:&str=r#"[{"name":"noop.js","aliases":["noopjs","abp-resource:blank-js"],"kind":{"mime":"application/javascript"},"content":"KGZ1bmN0aW9uKCkgewogICAgJ3VzZSBzdHJpY3QnOwp9KSgpOwo=","permission":0},{"name":"noop.css","aliases":[],"kind":{"mime":"text/css"},"content":"LyogKi8K","permission":0},{"name":"noop.json","aliases":["noopjson"],"kind":{"mime":"application/json"},"content":"e30=","permission":0},{"name":"noop.txt","aliases":["nooptext"],"kind":{"mime":"text/plain"},"content":"Cg==","permission":0}]"#;
pub fn resources()->Vec<Resource>{
    serde_json::from_str(BUNDLE).expect("static redirect bundle")
}
pub fn safe_redirect(value:&str,kind:&str)->bool{
    if value.len()>512{return false;}
    let Ok(resources)=serde_json::from_str::<Vec<Resource>>(BUNDLE) else{return false;};
    resources.iter().any(|r|{
        let mime=match r.name.as_str(){
            "noop.js" if kind=="script"=>"application/javascript",
            "noop.css" if kind=="stylesheet"=>"text/css",
            "noop.json" if kind=="xmlhttprequest"=>"application/json",
            "noop.txt" if matches!(kind,"xmlhttprequest"|"ping"|"other")=>"text/plain",
            _=>return false
        };
        value==format!("data:{mime};base64,{}",r.content)
    })
}
#[cfg(test)]
mod tests{
    use super::*;
    #[test]fn only_pinned_inert_bytes_and_matching_resource_type(){
        let r=resources();
        let value=format!("data:application/javascript;base64,{}",r[0].content);
        assert!(safe_redirect(&value,"script"));
        assert!(!safe_redirect(&value,"document"));
        assert!(!safe_redirect("data:application/javascript;base64,YWxlcnQoMSk=","script"));
        assert!(!safe_redirect("https://example.test/noop.js","script"));
    }
}
