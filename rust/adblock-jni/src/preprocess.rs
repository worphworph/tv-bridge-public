//! Resolve only caller-supplied list assets. No network or filesystem traversal.
use std::collections::{BTreeMap, BTreeSet};
const MAX_DEPTH: usize = 12;
const MAX_BYTES: usize = 64*1024*1024;
const MAX_ASSETS: usize = 128;
#[derive(Debug,Clone,Copy,PartialEq,Eq)]
enum Truth { True, False, Unknown }
impl Truth {
    fn not(self)->Self { match self { Self::True=>Self::False,Self::False=>Self::True,Self::Unknown=>Self::Unknown } }
}
#[derive(Default,Debug)]
pub struct Report {
    pub unknown: BTreeSet<String>,
    pub includes: usize,
    pub inactive: usize,
    pub unresolved: usize,
}
// uBO uses named capabilities, optional !, &&, || and parentheses.
// Unknown names cause neither branch to be included unless boolean logic proves it.
fn tokens(s:&str)->Result<Vec<String>,String>{
    let mut out=Vec::new(); let b=s.as_bytes(); let mut i=0;
    while i<b.len() {
        if b[i].is_ascii_whitespace(){i+=1;continue;}
        let start=i;
        if b[i].is_ascii_alphanumeric()||b[i]==b'_'||b[i]==b'-' {
            i+=1;while i<b.len()&&(b[i].is_ascii_alphanumeric()||b[i]==b'_'||b[i]==b'-'){i+=1;}
        } else if matches!(b[i],b'!'|b'('|b')'){i+=1;}
        else if i+1<b.len() && (&b[i..i+2]==b"&&"||&b[i..i+2]==b"||"){i+=2;}
        else {return Err("unsupported_condition_syntax".into());}
        out.push(s[start..i].to_owned());
        if out.len()>128{return Err("condition_limit".into());}
    }
    Ok(out)
}
fn eval(s:&str, caps:&BTreeMap<String,bool>, report:&mut Report)->Result<Truth,String>{
    struct Parser<'a>{ t:Vec<String>,i:usize,c:&'a BTreeMap<String,bool>,r:&'a mut Report }
    impl Parser<'_>{
        fn eat(&mut self,s:&str)->bool{if self.t.get(self.i).is_some_and(|x|x==s){self.i+=1;true}else{false}}
        fn atom(&mut self)->Result<Truth,String>{
            if self.eat("!"){return Ok(self.atom()?.not());}
            if self.eat("("){let v=self.or()?;if !self.eat(")"){return Err("condition_parenthesis".into());}return Ok(v);}
            let name=self.t.get(self.i).ok_or("missing_condition")?.clone();
            if !name.as_bytes().first().is_some_and(|b|b.is_ascii_alphabetic()||*b==b'_'){return Err("invalid_condition".into());}
            self.i+=1;
            Ok(match self.c.get(&name){Some(true)=>Truth::True,Some(false)=>Truth::False,None=>{self.r.unknown.insert(name);Truth::Unknown}})
        }
        fn and(&mut self)->Result<Truth,String>{let mut v=self.atom()?;while self.eat("&&"){let w=self.atom()?;v=match(v,w){(Truth::False,_)|(_,Truth::False)=>Truth::False,(Truth::True,Truth::True)=>Truth::True,_=>Truth::Unknown};}Ok(v)}
        fn or(&mut self)->Result<Truth,String>{let mut v=self.and()?;while self.eat("||"){let w=self.and()?;v=match(v,w){(Truth::True,_)|(_,Truth::True)=>Truth::True,(Truth::False,Truth::False)=>Truth::False,_=>Truth::Unknown};}Ok(v)}
    }
    let mut p=Parser{t:tokens(s)?,i:0,c:caps,r:report};
    let v=p.or()?;if p.i!=p.t.len(){return Err("trailing_condition".into());}Ok(v)
}
fn safe_name(s:&str)->bool{
    !s.is_empty()&&s.len()<=512&&s.split('/').all(|p|!p.is_empty()&&p!="."&&p!=".."&&p.bytes().all(|b|b.is_ascii_alphanumeric()||matches!(b,b'.'|b'_'|b'-')))
}
pub fn resolve(root:&str, assets:&BTreeMap<String,String>,caps:&BTreeMap<String,bool>)->Result<(String,Report),String>{
    if assets.len()>MAX_ASSETS || !safe_name(root){return Err("asset_limit_or_name".into());}
    if assets.values().try_fold(0usize,|n,s|n.checked_add(s.len())).unwrap_or(usize::MAX)>MAX_BYTES{return Err("asset_bytes".into());}
    let mut out=String::new();let mut report=Report::default();let mut stack=Vec::new();
    walk(root,assets,caps,&mut stack,&mut out,&mut report)?;
    Ok((out,report))
}
fn walk(name:&str,assets:&BTreeMap<String,String>,caps:&BTreeMap<String,bool>,stack:&mut Vec<String>,out:&mut String,r:&mut Report)->Result<(),String>{
    if stack.len()>=MAX_DEPTH||stack.iter().any(|x|x==name){return Err("include_cycle_or_depth".into());}
    let body=assets.get(name).ok_or_else(||format!("missing_asset:{name}"))?;
    stack.push(name.to_owned());
    let mut cond:Vec<(Truth,bool)>=Vec::new();
    let mut safari_affinity=false;
    for line in body.lines(){
        let s=line.trim();
        let active=cond.iter().all(|(v,otherwise)|if *otherwise{*v==Truth::False}else{*v==Truth::True});
        if let Some(expr)=s.strip_prefix("!#if "){
            if cond.len()>=MAX_DEPTH{return Err("condition_depth".into());}
            let v=eval(expr,caps,r).unwrap_or_else(|_|{r.unresolved+=1;Truth::Unknown});
            cond.push((v,false));
        } else if s=="!#else" {
            let x=cond.last_mut().ok_or("unmatched_else")?;if x.1{return Err("duplicate_else".into());}x.1=true;
        } else if s=="!#endif" {
            cond.pop().ok_or("unmatched_endif")?;
        } else if let Some(child)=s.strip_prefix("!#include "){
            if !active{r.inactive+=1;continue;}
            let child=child.trim();if !safe_name(child){return Err("unsafe_include".into());}
            let path=match name.rsplit_once('/'){Some((prefix,_))=>format!("{prefix}/{child}"),None=>child.to_owned()};
            r.includes+=1;if r.includes>MAX_ASSETS{return Err("include_limit".into());}
            walk(&path,assets,caps,stack,out,r)?;
        } else if s.starts_with("!##") {
            // Decorative comment headings, not directives.
            continue;
        } else if s=="!#safari_cb_affinity" {
            if !safari_affinity{return Err("unmatched_safari_affinity".into());}
            safari_affinity=false;
        } else if let Some(groups)=s.strip_prefix("!#safari_cb_affinity(").and_then(|v|v.strip_suffix(')')) {
            // This only assigns rules to separate Safari content blockers.
            // Our single engine retains the enclosed rules and exceptions.
            if safari_affinity||!groups.split(',').all(|g|matches!(g.trim(),"general"|"privacy"|"social"|"security"|"other"|"custom"|"all")){
                return Err("invalid_safari_affinity".into());
            }
            safari_affinity=true;
        } else if s.starts_with("!#") {
            // Unknown directives can alter rule meaning: refuse instead of flattening.
            return Err("unsupported_directive".into());
        } else if active {
            if out.len().saturating_add(line.len()+1)>MAX_BYTES{return Err("expanded_limit".into());}
            out.push_str(line);out.push('\n');
        } else {r.inactive+=1;}
    }
    if !cond.is_empty(){return Err("unclosed_condition".into());}
    if safari_affinity{return Err("unclosed_safari_affinity".into());}
    stack.pop();Ok(())
}
#[cfg(test)]
mod tests{
    use super::*;
    #[test]fn nested_and_include(){
        let assets=BTreeMap::from([("filters/root.txt".into(),"a\n!#if env_chromium && !cap_html_filtering\n!#include part.txt\n!#else\nb\n!#endif\nc".into()),("filters/part.txt".into(),"x\n!#if env_mobile\ny\n!#endif".into())]);
        let caps=BTreeMap::from([("env_chromium".into(),true),("cap_html_filtering".into(),false),("env_mobile".into(),true)]);
        let (s,r)=resolve("filters/root.txt",&assets,&caps).unwrap();assert_eq!(s,"a\nx\ny\nc\n");assert_eq!(r.includes,1);
    }
    #[test]fn unknown_never_selects_else(){
        let a=BTreeMap::from([("root".into(),"!#if future_feature\nbad\n!#else\nalso_bad\n!#endif\nok".into())]);
        let(s,r)=resolve("root",&a,&BTreeMap::new()).unwrap();assert_eq!(s,"ok\n");assert!(r.unknown.contains("future_feature"));
    }
    #[test]fn adguard_comments_and_affinity_preserve_rules(){
        let a=BTreeMap::from([("root".into(),"!######## heading ########\n!#safari_cb_affinity(general,privacy)\n||ads.test^\n@@||ads.test/needed^\n!#safari_cb_affinity\n##.ad-slot".into())]);
        let(s,_)=resolve("root",&a,&BTreeMap::new()).unwrap();
        assert_eq!(s,"||ads.test^\n@@||ads.test/needed^\n##.ad-slot\n");
        for input in ["!#safari_cb_affinity","!#safari_cb_affinity(general)\nrule","!#safari_cb_affinity(unknown)","!#safari_cb_affinity()","!#future unknown"]{
            let a=BTreeMap::from([("root".into(),input.into())]);
            assert!(resolve("root",&a,&BTreeMap::new()).is_err());
        }
    }
    #[test]fn malformed_and_cycles(){
        for text in ["!#include ../bad","!#include root","!#else","!#if x\nrule","!#include absent","!#new foo"]{
            let a=BTreeMap::from([("root".into(),text.into())]);assert!(resolve("root",&a,&BTreeMap::new()).is_err());
        }
    }
}
