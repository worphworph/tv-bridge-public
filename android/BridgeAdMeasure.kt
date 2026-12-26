package com.phlox.tvwebbrowser.activity.main

import android.net.Uri
import com.phlox.tvwebbrowser.AppContext
import java.util.concurrent.atomic.AtomicLongArray
import org.json.JSONObject

/**
 * Opt-in, short-lived exact-host sample. No URLs, paths, resource names or DOM
 * are stored. No periodic work. Count model decisions, not "ads removed".
 */
internal object BridgeAdMeasure {
    private val names = arrayOf("network_checked","network_block_decisions","network_allowed_decisions",
        "network_errors","popup_checked","popup_block_decisions","navigation_checked","navigation_block_decisions",
        "css_document_calls_with_rules","css_rule_lines_offered","generic_rule_lines_offered","procedural_rules_offered",
        "scriptlet_payloads_prepared","webview_scriptlet_registered","webview_scriptlet_registration_failed",
        "gecko_scriptlet_payloads_prepared_for_reply","native_cosmetic_errors",
        "renderer_css_selectors_sampled","renderer_css_matching_hidden_unique","renderer_css_sample_limited",
        "renderer_procedural_accepted","renderer_procedural_unsupported","renderer_procedural_limited",
        "renderer_procedural_passes","renderer_procedural_mark_events","renderer_scriptlet_payload_entered","renderer_scriptlet_payload_returned",
        "renderer_css_rules_installed","renderer_css_parse_errors","renderer_css_reattachments","renderer_css_attach_errors","renderer_css_sample_deferred",
        "renderer_documents_ready","renderer_document_css_offered","renderer_document_procedural_offered","renderer_document_readiness_retries")
    const val NETWORK_CHECKED=0
    const val NETWORK_BLOCKED=1
    const val NETWORK_ALLOWED=2
    const val NETWORK_ERROR=3
    const val POPUP_CHECKED=4
    const val POPUP_BLOCKED=5
    const val NAV_CHECKED=6
    const val NAV_BLOCKED=7
    const val CSS_DOCUMENT=8
    const val CSS_RULES=9
    const val GENERIC_RULES=10
    const val PROCEDURAL_RULES=11
    const val SCRIPTLET_PREPARED=12
    const val WEBVIEW_REGISTERED=13
    const val WEBVIEW_REGISTER_FAILED=14
    const val GECKO_SENT=15
    const val COSMETIC_ERROR=16
    // Renderer telemetry is advisory, not a trusted proof of a particular rule's effect.
    fun activeId(page:Uri?):String? {
        val s=sample?:return null
        return s.id.takeIf { s.ended==0L && now()<s.until && !protected() && BridgeAdStats.siteHost(page)==s.host }
    }
    fun rendererReport(page:Uri?,id:String,kind:String,count:Int) {
        if(count !in 1..5000 || activeId(page)!=id)return
        val s=sample?:return
        if(s.id!=id)return
        val index=rendererIndex(kind)
        if(index<0)return
        increment(s.counts,index,count)
    }
    private fun rendererIndex(kind:String):Int=when(kind){
            "css_sampled"->17;"css_hidden"->18;"css_limited"->19
            "proc_accepted"->20;"proc_unsupported"->21;"proc_limited"->22
            "proc_passes"->23;"proc_marks"->24;"scriptlet_enter"->25;"scriptlet_return"->26
            "css_installed"->27;"css_parse_error"->28;"css_reattached"->29;"css_attach_error"->30;"css_deferred"->31
            "doc_ready"->32;"doc_css_offered"->33;"doc_proc_offered"->34;"doc_retry"->35
            else->-1
        }
    private fun increment(counts:AtomicLongArray,index:Int,count:Int) {
        while(true){
            val before=counts.get(index)
            if(before>=100000L)return
            if(counts.compareAndSet(index,before,minOf(100000L,before+count)))return
        }
    }
    fun rendererDocumentReport(page:Uri?,id:String,token:String,frame:String,kind:String,count:Int) {
        if(count !in 1..5000 || activeId(page)!=id ||
            !token.matches(Regex("[a-f0-9]{32}")) ||
            frame !in setOf("main","http_frame","about_frame","other_frame"))return
        val index=rendererIndex(kind)
        if(index<0)return
        val s=sample?:return
        if(s.id!=id)return
        increment(s.counts,index,count)
        synchronized(s.documents){
            val existing=s.documents[token]
            val item=existing ?: if(s.documents.size<16) Document(frame).also{s.documents[token]=it}
                else {s.documentsLimited=true;return}
            if(item.frame==frame)increment(item.counts,index,count)
        }
    }
    private fun now()=android.os.SystemClock.elapsedRealtime()
    private fun protected()=AppContext.kidsProfile||AppContext.provideConfig().incognitoMode
    private class Document(val frame:String){
        val counts=AtomicLongArray(names.size)
    }
    private val timingNames=arrayOf("network","popup","navigation","cosmetic","generic","scriptlet")
    fun <T> timed(page:Uri?,kind:Int,work:()->T):T {
        val s=sample
        if(s==null||kind !in timingNames.indices||activeId(page)!=s.id)return work()
        val start=System.nanoTime()
        try{return work()}finally{
            s.timingNanos.addAndGet(kind,(System.nanoTime()-start).coerceAtLeast(0))
            s.timingCalls.incrementAndGet(kind)
        }
    }
    private class Sample(val id:String,val host:String,val started:Long,val until:Long,
        val revision:Long,val generation:Long,val mask:Int) {
        val counts=AtomicLongArray(names.size)
        val timingNanos=AtomicLongArray(timingNames.size)
        val timingCalls=AtomicLongArray(timingNames.size)
        val documents=LinkedHashMap<String,Document>()
        var documentsLimited=false
        @Volatile var ended:Long=0L
    }
    @Volatile private var sample:Sample?=null
    @Synchronized fun begin(host:String,seconds:Int,revision:Long,generation:Long):String {
        require(!protected()&&seconds in 15..180)
        require(sample?.let{it.ended==0L&&now()<it.until}!=true){"measurement_active"}
        val t=now()
        return java.util.UUID.randomUUID().toString().also{sample=Sample(it,host,t,t+seconds*1000L,revision,generation,BridgeAdStats.moduleMask(host))}
    }
    fun record(page:Uri?,index:Int,count:Int=1) {
        val s=sample?:return
        if(s.ended!=0L||now()>=s.until||count<=0||index !in names.indices||protected())return
        if(BridgeAdStats.siteHost(page)!=s.host)return
        s.counts.addAndGet(index,count.toLong())
    }
    @Synchronized fun end(host:String,id:String):Boolean {
        val s=sample?:return false
        if(protected()||s.host!=host||s.id!=id)return false
        if(s.ended==0L)s.ended=minOf(now(),s.until)
        return true
    }
    fun snapshot(host:String,revision:Long,generation:Long):JSONObject {
        val s=sample
        if(s==null||protected()||s.host!=host)return JSONObject().put("available",false)
        val finish=if(s.ended!=0L)s.ended else minOf(now(),s.until)
        val data=JSONObject()
        for(i in names.indices)data.put(names[i],s.counts.get(i))
        val timing=JSONObject()
        for(i in timingNames.indices){
            val n=s.timingCalls.get(i);val ns=s.timingNanos.get(i)
            timing.put(timingNames[i],JSONObject().put("calls",n).put("total_ms",ns/1_000_000.0)
                .put("mean_us",if(n>0)ns/1000.0/n else 0.0))
        }
        val documents=org.json.JSONArray()
        val limited=synchronized(s.documents){
            for((i,item) in s.documents.values.withIndex()){
                val counters=JSONObject()
                // Keep replies bounded; expose opaque sample-local sequence, not page tokens.
                for(index in 17 until names.size){
                    val value=item.counts.get(index)
                    if(value>0)counters.put(names[index],value)
                }
                documents.put(JSONObject().put("number",i+1).put("frame",item.frame).put("counts",counters))
            }
            s.documentsLimited
        }
        return JSONObject().put("available",true).put("measurement_id",s.id)
            .put("renderer_documents",documents).put("renderer_documents_limited",limited)
            .put("active",s.ended==0L&&now()<s.until).put("elapsed_ms",(finish-s.started).coerceAtLeast(0))
            .put("module_revision_at_start",s.revision).put("generation_at_start",s.generation)
            .put("effective_mask_at_start",s.mask)
            .put("configuration_unchanged_at_readback",revision==s.revision&&generation==s.generation&&BridgeAdStats.moduleMask(host)==s.mask)
            .put("scope","normal_profile_exact_host_all_tabs")
            .put("counts",data).put("native_backend_timing",timing).put("coverage","native_decisions_plus_bounded_chromium_renderer_reports_not_exact_ad_counts")
    }
}
