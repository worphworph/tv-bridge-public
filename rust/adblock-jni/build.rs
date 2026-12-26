use std::{env,fs,path::PathBuf};
fn main() {
    println!("cargo:rerun-if-env-changed=TVBRIDGE_SCRIPTLET_BUNDLE");
    let out=PathBuf::from(env::var_os("OUT_DIR").expect("OUT_DIR")).join("scriptlets.json");
    if let Some(input)=env::var_os("TVBRIDGE_SCRIPTLET_BUNDLE"){
        let path=PathBuf::from(input);
        println!("cargo:rerun-if-changed={}",path.display());
        let data=fs::read(&path).expect("Read pinned scriptlet bundle");
        assert!(data.len()<=2*1024*1024,"Scriptlet bundle exceeds build limit");
        fs::write(out,data).expect("Write resource");
    } else { fs::write(out,b"[]").expect("Write empty resource"); }
}
