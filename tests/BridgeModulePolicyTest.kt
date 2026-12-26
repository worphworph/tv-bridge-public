package com.phlox.tvwebbrowser.activity.main

fun main() {
    var time=1000L
    var persisted=0
    var fail=false
    val p=BridgeModulePolicy({time},15,63) { _, _ -> if(fail) false else { persisted++;true } }
    fun effective(host:String?)=p.effective(p.snapshot(),host)
    fun revision()=p.snapshot().revision
    check(effective("a.test")==15)
    p.configure(revision(),"a.test",31)
    check(effective("a.test")==31 && effective("b.test")==15)
    p.configure(revision(),null,7)
    check(effective("a.test")==31 && effective("b.test")==7)
    val r=revision()
    p.begin(r,"a.test",0,15,"trial-1")
    check(effective("a.test")==0 && effective("b.test")==7)
    check(!p.end(revision(),"trial-1","b.test"))
    check(!p.end(r,"trial-1","a.test"))
    check(persisted==2)
    time+=15001
    check(effective("a.test")==31 && effective("b.test")==7)
    p.begin(revision(),null,63,20,"trial-2")
    check(effective("a.test")==63 && effective("b.test")==63)
    val trialRevision=revision()
    p.configure(revision(),"a.test",null)
    check(!p.end(trialRevision,"trial-2",null))
    check(effective("a.test")==7 && effective("b.test")==7 && persisted==3)
    fail=true
    val before=p.snapshot()
    check(runCatching { p.configure(revision(),null,3) }.isFailure)
    check(p.snapshot()==before)
    check(runCatching { p.begin(revision(),"bad/host",3,15,"bad") }.isFailure)
    check(runCatching { p.configure(revision()-1,null,3) }.isFailure)
    check(runCatching { p.configure(revision(),null,64) }.isFailure)
    p.load(127,mapOf("ok.test" to 1, "bad/host" to 3,"no.test" to 64))
    check(effective("ok.test")==1 && effective("bad/host")==15 && effective("no.test")==15)
    println("Module policy: global/site precedence, expiry, stale revision, reset, save failure, bounds passed")
}
