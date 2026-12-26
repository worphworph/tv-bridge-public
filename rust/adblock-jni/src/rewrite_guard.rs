//! Conservative compatibility for Brave 0.13.7, which rejects removeparam exceptions.
//! Recognized destination-host exceptions protect the entire host, not just a
//! matching path, parameter or source. Unrecognized scopes retain global fallback.
use serde_json::{Value,json};
use std::collections::BTreeSet;

#[derive(Default)]
pub struct Guard {
    names:BTreeSet<String>,
    hosts:BTreeSet<String>,
    prefixes:BTreeSet<String>,
    all:bool,
    exceptions:usize,
    suppressed:usize,
}
fn simple(s:&str)->bool{
    !s.is_empty() && s.len()<=256 && s.bytes().all(|c|c.is_ascii_alphanumeric()||c==b'_'||c==b'-')
}
fn modifiers(line:&str)->Vec<&str>{
    line.rsplit_once('$').map(|(_,s)|s.split(',').map(str::trim).filter(|x|{
        *x=="removeparam"||x.starts_with("removeparam=")||x.starts_with("~removeparam")
    }).collect()).unwrap_or_default()
}
fn dns_labels(s:&str)->bool{
    !s.is_empty() && s.len()<=253 && s.split('.').all(|label|
        !label.is_empty() && label.len()<=63 && !label.starts_with('-') && !label.ends_with('-') &&
        label.bytes().all(|b| b.is_ascii_alphanumeric()||b==b'-'))
}
enum Scope{Host(String),Prefix(String)}
// Only accept a hostname anchor with an explicit boundary. For the special
// host.* form, conservatively protect every hostname containing that label prefix.
// Never use request-path or source constraints to narrow an exception.
fn destination_scope(line:&str)->Option<Scope>{
    let (pattern,_)=line.rsplit_once('$')?;
    let anchor=pattern.strip_prefix("@@||")?;
    let end=anchor.find(['^','/',':','?'])?;
    let host=&anchor[..end];
    if let Some(prefix)=host.strip_suffix(".*"){
        if dns_labels(prefix){return Some(Scope::Prefix(format!("{}.",prefix.to_ascii_lowercase())));}
        return None;
    }
    if host.contains('.') && dns_labels(host){return Some(Scope::Host(host.to_ascii_lowercase()));}
    None
}
impl Guard {
    pub fn from_lists(lists:&Value)->Self{
        let mut g=Self::default();
        if let Some(rows)=lists.as_array(){
            for row in rows{
                if row["format"]!="standard"{continue;}
                for line in row["text"].as_str().unwrap_or("").lines(){
                    let s=line.trim().trim_start_matches('\u{feff}');
                    if !s.starts_with("@@")||!s.contains('$')||!s.to_ascii_lowercase().contains("removeparam"){continue;}
                    g.exceptions+=1;
                    let mods=modifiers(s);
                    if mods.is_empty(){g.all=true;continue;}
                    match destination_scope(s){
                        Some(Scope::Host(h))=>{g.hosts.insert(h);continue;}
                        Some(Scope::Prefix(p))=>{g.prefixes.insert(p);continue;}
                        None=>{}
                    }
                    for m in mods{
                        match m.strip_prefix("removeparam="){
                            Some(name) if simple(name)=>{g.names.insert(name.to_owned());}
                            _=>g.all=true
                        }
                    }
                }
            }
        }
        g
    }
    pub fn protects_host(&self,host:&str)->bool{
        if self.all{return true;}
        if self.hosts.is_empty() && self.prefixes.is_empty(){return false;}
        let host=host.trim_end_matches('.').to_ascii_lowercase();
        if host.is_empty(){return true;}
        self.hosts.iter().any(|h|host==*h||
            host.strip_suffix(h.as_str()).is_some_and(|p|p.ends_with('.'))) ||
        self.prefixes.iter().any(|p|host.starts_with(p.as_str())||
            host.match_indices(p.as_str()).any(|(i,_)|i>0 && host.as_bytes()[i-1]==b'.'))
    }
    pub fn filter(&mut self,body:&str)->String{
        let mut out=String::with_capacity(body.len());
        for line in body.lines(){
            let s=line.trim().trim_start_matches('\u{feff}');
            let m=if s.starts_with('!')||s.starts_with('[')||s.contains("##")||s.contains("#@#") {Vec::new()}else{modifiers(s)};
            // Upstream cannot parse these exceptions. The guard retains them
            // separately, so don't pass them to the ordinary filter engine.
            if s.starts_with("@@") && !m.is_empty(){continue;}
            let drop=!m.is_empty()&&(self.all||m.iter().any(|m|
                m.strip_prefix("removeparam=").is_some_and(|name|self.names.contains(name))));
            if drop{self.suppressed+=1;}else{out.push_str(line);out.push('\n');}
        }
        out
    }
    pub fn report(&self)->Value{
        json!({"policy":"conservative_destination_host_with_global_fallback",
               "all_rewrites_suppressed":self.all,"exception_rules_seen":self.exceptions,
               "protected_parameter_count":self.names.len(),"protected_host_count":self.hosts.len(),
               "protected_prefix_count":self.prefixes.len(),"suppressed_rules":self.suppressed})
    }
}
pub fn apply(lists:&Value)->(Value,Guard){
    let mut g=Guard::from_lists(lists);
    let mut resolved=lists.clone();
    if let Some(rows)=resolved.as_array_mut(){
        for row in rows{
            if row["format"]!="standard"{continue;}
            if let Some(body)=row["text"].as_str(){
                row["text"]=json!(g.filter(body));
            }
        }
    }
    (resolved,g)
}
#[cfg(test)]
mod tests{
    use super::*;
    #[test]fn broad_exception_disables_rewrites_only(){
        let l=json!([{"format":"standard","text":"||ads.test^\n||a.test^$removeparam=x\n@@/unknown/$removeparam"}]);
        let mut g=Guard::from_lists(&l);
        assert_eq!(g.filter(l[0]["text"].as_str().unwrap()),"||ads.test^\n");
        assert_eq!(g.report()["all_rewrites_suppressed"],true);
    }
    #[test]fn exact_and_wildcard_destination_scopes_are_conservative(){
        let l=json!([{"format":"standard","text":"@@||example.test/keep$removeparam=x\n@@||archive.*/http$removeparam,doc,to=archive.is|archive.ph"}]);
        let g=Guard::from_lists(&l);
        assert_eq!(g.report()["all_rewrites_suppressed"],false);
        for host in ["example.test","sub.example.test","EXAMPLE.TEST.","archive.is","www.archive.ph","archive.any.test"]{
            assert!(g.protects_host(host),"{host}");
        }
        for host in ["notexample.test","example.test.evil","myarchive.is","other.test"]{
            assert!(!g.protects_host(host),"{host}");
        }
    }
    #[test]fn unrecognized_parameter_scope_keeps_global_parameter_fallback(){
        let l=json!([{"format":"standard","text":"||a.test^$removeparam=x\n||a.test^$removeparam=y\n@@/some-path/$removeparam=x"}]);
        let (filtered,g)=apply(&l);
        assert_eq!(filtered[0]["text"],"||a.test^$removeparam=y\n");
        assert_eq!(g.report()["protected_parameter_count"],1);
    }
}
