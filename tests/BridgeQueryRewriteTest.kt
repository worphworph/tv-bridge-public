package com.phlox.tvwebbrowser.browser.adblock

fun main() {
    fun checkRewrite(a:String,b:String,ok:Boolean) {
        check((BridgeQueryRewrite.validate(a,b)!=null)==ok) { "unexpected rewrite: $a -> $b" }
    }
    val a="https://example.test/a?keep=1&utm_source=x&keep=2#frag"
    checkRewrite(a,"https://example.test/a?keep=1&keep=2#frag",true)
    checkRewrite(a,"https://example.test/a#frag",true)
    checkRewrite(a,"https://example.test/a?keep=2&keep=1#frag",false)
    checkRewrite(a,"https://example.test/a?keep=1&keep=1#frag",false)
    checkRewrite(a,"https://example.test/a?keep=3#frag",false)
    checkRewrite(a,"https://example.test/a?keep=1",false)
    checkRewrite(a,"http://example.test/a?keep=1#frag",false)
    checkRewrite(a,"https://other.test/a?keep=1#frag",false)
    checkRewrite(a,"https://example.test/b?keep=1#frag",false)
    checkRewrite(a,a,false)
    checkRewrite("https://example.test/a?x=%2f&ad=1","https://example.test/a?x=%2F",false)
    checkRewrite("https://user@example.test/a?ad=1","https://user@example.test/a",false)
    checkRewrite("https://example.test/a?ad=1","https://example.test/a",true)
    println("Strict query deletion checks passed")
}
