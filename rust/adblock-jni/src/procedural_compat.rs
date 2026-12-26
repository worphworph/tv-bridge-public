//! Narrow equivalence rewrite for the pinned engine's nested procedural gap.
//! A:has(> B:predicate(x)) selects exactly the same parent as
//! A > B:predicate(x):upward(1). No descendant, negation, selector list,
//! sibling, multiple predicates or destructive-action rewrites.
fn compound(s:&str)->bool{
    if s.is_empty()||s.len()>128{return false;}
    let mut parts=s.split(['.','#']);
    let tag=parts.next().unwrap_or("");
    fn ident(s:&str)->bool{
        !s.is_empty()&&s.as_bytes()[0].is_ascii_alphabetic()&&
            s.bytes().all(|b|b.is_ascii_alphanumeric()||b==b'-'||b==b'_')
    }
    if !tag.is_empty()&&!ident(tag){return false;}
    let rest:Vec<_>=parts.collect();
    if tag.is_empty()&&rest.is_empty(){return false;}
    rest.into_iter().all(ident)
}
pub fn rewrite(line:&str)->Option<String>{
    if line.len()>1024||line.starts_with('!'){return None;}
    let (domain,marker,selector)=if let Some((d,s))=line.split_once("#@#"){(d,"#@#",s)}
        else {let(d,s)=line.split_once("##")?;(d,"##",s)};
    // Domain-scoped only; retain domain restriction and exception marker verbatim.
    if domain.is_empty()||!domain.bytes().all(|b|b.is_ascii_alphanumeric()||matches!(b,b'.'|b'-'|b','|b'~'|b'_')){return None;}
    let (parent,inner)=selector.split_once(":has(")?;
    if !compound(parent){return None;}
    let inner=inner.strip_suffix(')')?.trim_start().strip_prefix('>')?.trim_start();
    let (child,expr)=inner.split_once(':')?;
    if !compound(child){return None;}
    let (op,args)=expr.split_once('(')?;
    if !matches!(op,"has-text"|"matches-css"|"matches-css-before"|"matches-css-after"|"matches-attr"|"min-text-length"){return None;}
    let arg=args.strip_suffix(')')?;
    if arg.is_empty()||arg.len()>256||arg.chars().any(|c|c.is_control()||matches!(c,'('|')'|'\\'|'{'|'}'|'\''|'"')){return None;}
    Some(format!("{domain}{marker}{parent} > {child}:{op}({arg}):upward(1)"))
}
pub fn normalize(body:&str)->(String,usize){
    let mut out=String::with_capacity(body.len());
    let mut n=0;
    for line in body.lines(){
        if let Some(rewritten)=rewrite(line){out.push_str(&rewritten);n+=1;}
        else{out.push_str(line);}
        out.push('\n');
    }
    (out,n)
}
#[cfg(test)]
mod tests{
    use super::*;
    #[test]fn direct_child_and_exception(){
        assert_eq!(rewrite("example.test##.slot:has(> div.label:has-text(Sponsored))").as_deref(),Some("example.test##.slot > div.label:has-text(Sponsored):upward(1)"));
        assert_eq!(rewrite("example.test,~sub.example.test#@#div.slot:has(> .badge:matches-css(before, content: /reklama/))").as_deref(),Some("example.test,~sub.example.test#@#div.slot > .badge:matches-css(before, content: /reklama/):upward(1)"));
    }
    #[test]fn no_broadening(){
        for line in ["##.slot:has(> .label:has-text(ad))","example.test##.slot:has(.label:has-text(ad))",
            "example.test##.slot:has(+ .label:has-text(ad))","example.test##.slot:has(> .label:has-text(ad)):remove()",
            "example.test##.slot:has(> .label:has-text(ad),.other)","example.test##.slot:not(:has(> .label:has-text(ad)))",
            "example.test##.slot:has(> .label:has-text(/a(b)/))","example.test##.slot:has(> .label:has-text(ad):has-text(extra))",
            "example.test##.slot,.other:has(> .label:has-text(ad))"]{assert!(rewrite(line).is_none(),"{line}");}
    }
}
