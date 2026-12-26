//! App-private on-disk assets; bounded resolver and versioned atomic cache.
use std::{collections::BTreeMap, fs::{self,File,OpenOptions}, io::{Read,Write}, path::{Path,Component}};
use adblock::Engine;
use serde_json::{Value,json};
use sha2::{Digest,Sha256};
use crate::{GuardedEngine,preprocess};

const MAX_LIST:usize=64*1024*1024;
const MAX_CACHE:usize=128*1024*1024;
const MAGIC:&[u8]=b"TVBRUST-0.13.7-SNAPSHOT-4\n";
fn read_limited(path:&Path,limit:usize)->Result<Vec<u8>,String>{
    let file=File::open(path).map_err(|_|"asset_open")?;
    if file.metadata().map_err(|_|"asset_metadata")?.len()>limit as u64{return Err("file_limit".into());}
    let mut bytes=Vec::new();file.take(limit as u64+1).read_to_end(&mut bytes).map_err(|_|"asset_read")?;
    if bytes.len()>limit{return Err("file_limit".into());}Ok(bytes)
}
fn private_path(root:&Path,relative:&str)->Result<std::path::PathBuf,String>{
    let path=Path::new(relative);
    if relative.len()>512||path.components().any(|p|!matches!(p,Component::Normal(_))){return Err("invalid_asset_path".into());}
    let actual=root.join(path).canonicalize().map_err(|_|"missing_asset_file")?;
    if !actual.starts_with(root)||!actual.is_file(){return Err("asset_outside_root".into());}Ok(actual)
}
pub fn prepare(root:&Path,manifest:&Value)->Result<(Value,Value),String>{
    let root=root.canonicalize().map_err(|_|"asset_root")?;
    let caps:BTreeMap<String,bool>=serde_json::from_value(manifest["capabilities"].clone()).map_err(|_|"invalid_capabilities")?;
    if caps.len()>64{return Err("capabilities_limit".into());}
    let lists=manifest["lists"].as_array().ok_or("invalid_lists")?;
    if lists.is_empty()||lists.len()>64{return Err("list_count".into());}
    let mut compiled=Vec::new();let mut reports=Vec::new();let mut total=0usize;let mut expanded=0usize;
    let public_names=crate::scriptlets::public_names();
    for list in lists{
        let id=list["id"].as_str().filter(|s|s.len()<=80).ok_or("list_id")?;
        let entry=list["root"].as_str().ok_or("list_root")?;
        let map=list["assets"].as_object().ok_or("asset_map")?;
        if map.len()>128{return Err("asset_count".into());}
        let mut assets=BTreeMap::new();
        for (name,file) in map{
            let path=private_path(&root,file.as_str().ok_or("asset_path")?)?;
            let bytes=read_limited(&path,MAX_LIST-total)?;
            total+=bytes.len();
            let body=String::from_utf8(bytes).map_err(|_|"invalid_utf8")?;
            assets.insert(name.to_owned(),body);
        }
        let (text,report)=preprocess::resolve(entry,&assets,&caps).map_err(|e|format!("list:{id}:{e}"))?;
        expanded=expanded.checked_add(text.len()).ok_or("expanded_limit")?;
        if expanded>MAX_LIST{return Err("expanded_limit".into());}
        reports.push(json!({"id":id,"resolved_lines":text.lines().count(),"included_files":report.includes,
            "inactive_lines":report.inactive,"unknown_capabilities":report.unknown,"unresolved_expressions":report.unresolved,
            "scriptlet_coverage":crate::scriptlets::audit(&text,&public_names),
            "direct_child_compatibility_lines":text.lines().filter(|line|crate::procedural_compat::rewrite(line).is_some()).count()}));
        compiled.push(json!({"format":list["format"],"text":text}));
    }
    Ok((json!(compiled),json!(reports)))
}
fn key(lists:&Value,caps:&Value)->[u8;32]{
    let mut h=Sha256::new();h.update(MAGIC);h.update(caps.to_string());h.update([0]);h.update(lists.to_string());h.finalize().into()
}
fn load(cache:&Path,key:&[u8;32])->Result<Engine,String>{
    let bytes=read_limited(cache,MAX_CACHE)?;
    let payload=bytes.strip_prefix(MAGIC).and_then(|b|b.strip_prefix(key)).ok_or("cache_identity")?;
    let mut engine=Engine::default();engine.deserialize(payload).map_err(|_|"cache_invalid")?;Ok(engine)
}
fn save(cache:&Path,key:&[u8;32],engine:&Engine)->Result<(),String>{
    let data=engine.serialize();
    if MAGIC.len()+32+data.len()>MAX_CACHE{return Err("cache_limit".into());}
    // Single writer enforced by the Kotlin install lock. create_new avoids
    // following an existing temporary symlink; rename never replaces live data until complete.
    let temp=cache.with_extension("tmp");
    if temp.exists(){fs::remove_file(&temp).map_err(|_|"cache_temp")?;}
    let result=(||{
        let mut f=OpenOptions::new().create_new(true).write(true).open(&temp).map_err(|_|"cache_open")?;
        f.write_all(MAGIC).and_then(|_|f.write_all(key)).and_then(|_|f.write_all(&data))
            .and_then(|_|f.sync_all()).map_err(|_|"cache_write")?;
        fs::rename(&temp,cache).map_err(|_|"cache_rename")?;Ok(())
    })();
    if result.is_err(){let _=fs::remove_file(&temp);}result
}
pub fn build(root:&Path,manifest:&Value)->Result<(GuardedEngine,Value),String>{
    let root=root.canonicalize().map_err(|_|"asset_root")?;
    let (raw_lists,reports)=prepare(&root,manifest)?;
    let (lists,guard)=crate::rewrite_guard::apply(&raw_lists);
    let rewrite_guard=guard.report();
    let hash=key(&raw_lists,&manifest["capabilities"]);
    let cache=root.join("rust-engine-v1.bin");
    let (engine,hit,cache_written)=match load(&cache,&hash){
        Ok(e)=>(e,true,true),
        Err(_)=>{let e=crate::compile_guarded(&lists)?;let written=save(&cache,&hash,&e).is_ok();(e,false,written)}
    };
    Ok((GuardedEngine{engine,guard},json!({"cache_hit":hit,"cache_written":cache_written,"rewrite_guard":rewrite_guard,
        "fingerprint":hash.iter().map(|b|format!("{b:02x}")).collect::<String>(),"lists":reports})))
}
#[cfg(test)]
mod tests{
    use super::*;
    #[test]fn real_list_fixture() {
        let Ok(path)=std::env::var("TVBRIDGE_REAL_ASSETS") else {
            eprintln!("Real asset fixture not supplied; run the dedicated CI step");return;
        };
        let root=Path::new(&path);
        for renderer in ["chromium","gecko"] {
            let manifest:Value=serde_json::from_str(&fs::read_to_string(root.join(format!("{renderer}.json"))).unwrap()).unwrap();
            let (_engine,report)=build(root,&manifest).unwrap_or_else(|e|panic!("{renderer}: {e}"));
            println!("{renderer}: {report}");
            let lists=report["lists"].as_array().unwrap();
            assert_eq!(lists.len(),8);
            assert_eq!(report["rewrite_guard"]["all_rewrites_suppressed"],false,"pinned core exceptions should remain scoped");
            assert!(_engine.guard.protects_host("web.archive.org"));
            assert!(!_engine.guard.protects_host("unrelated.test"));
            assert!(lists.iter().all(|r|r["resolved_lines"].as_u64().unwrap_or(0)>0));
            assert!(lists.iter().any(|r|r["included_files"].as_u64().unwrap_or(0)>0));
            assert_eq!(build(root,&manifest).unwrap().1["cache_hit"],true);
            let expanded_path=root.join(format!("{renderer}-expanded.json"));
            if expanded_path.exists(){
                let expanded:Value=serde_json::from_str(&fs::read_to_string(expanded_path).unwrap()).unwrap();
                let (_,full)=build(root,&expanded).unwrap_or_else(|e|panic!("{renderer} expanded: {e}"));
                println!("{renderer} expanded: {full}");
                let rows=full["lists"].as_array().unwrap();
                assert_eq!(rows.len(),15);
                assert!(rows.iter().all(|r|r["resolved_lines"].as_u64().unwrap_or(0)>0));
                assert_eq!(build(root,&expanded).unwrap().1["cache_hit"],true);
                // Disabling optional groups must rebuild the active snapshot.
                assert_eq!(build(root,&manifest).unwrap().1["cache_hit"],false);
            }
        }
    }
    #[test]fn cache_rebuilds_when_contents_or_capabilities_change(){
        let dir=std::env::temp_dir().join(format!("tvbridge-cache-test-{}",std::process::id()));
        let _=fs::remove_dir_all(&dir);fs::create_dir_all(&dir).unwrap();
        fs::write(dir.join("root.txt"),"||ads.test^\n!#include part.txt\n!#if env_chromium\n||chrome.test^\n!#endif").unwrap();
        fs::write(dir.join("part.txt"),"||extra.test^").unwrap();
        let mut manifest=json!({"capabilities":{"env_chromium":true},"lists":[{"id":"test","root":"root.txt","format":"standard","assets":{"root.txt":"root.txt","part.txt":"part.txt"}}]});
        let (e,r)=build(&dir,&manifest).unwrap();assert_eq!(r["cache_hit"],false);
        assert_eq!(crate::decision(&e,"https://extra.test/x","https://example.test/","script","GET")["blocked"],true);
        assert_eq!(build(&dir,&manifest).unwrap().1["cache_hit"],true);
        manifest["capabilities"]["env_chromium"]=json!(false);
        let(e,r)=build(&dir,&manifest).unwrap();assert_eq!(r["cache_hit"],false);
        assert_eq!(crate::decision(&e,"https://chrome.test/x","https://example.test/","script","GET")["blocked"],false);
        fs::write(dir.join("rust-engine-v1.bin"),"corrupt").unwrap();
        assert_eq!(build(&dir,&manifest).unwrap().1["cache_hit"],false);
        fs::write(dir.join("part.txt"),"||new.test^").unwrap();
        assert_eq!(build(&dir,&manifest).unwrap().1["cache_hit"],false);
        manifest["lists"][0]["assets"]["part.txt"]=json!("../outside");
        assert!(build(&dir,&manifest).is_err());
        fs::remove_dir_all(dir).unwrap();
    }
}
