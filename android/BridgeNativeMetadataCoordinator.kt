package com.phlox.tvwebbrowser.activity.main

import android.content.Context
import com.phlox.tvwebbrowser.webengine.BridgeMetadataDiagnostics
import com.phlox.tvwebbrowser.webengine.BridgeVideoMetadata
import com.phlox.tvwebbrowser.webengine.PageVideo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Separate presentation cache. Never returns modified candidates to selection or playback. */
class BridgeNativeMetadataCoordinator(private val context:Context,private val scope:CoroutineScope){
    private data class Key(val url:String,val frame:String?,val ua:String?)
    private fun key(v:PageVideo)=Key(v.url,v.pageUrl,v.userAgent)
    private var tab:Any?=null
    private var page:String?=null
    private var candidates=emptyList<PageVideo>()
    private val attempts=HashSet<Key>()
    private val result=HashMap<Key,BridgeVideoMetadata>()
    private var active:Job?=null
    private var activeKey:Key?=null
    private var generation=0
    private fun eligible(v:PageVideo)=v.kind==PageVideo.Kind.FILE && v.bridgeDrawerVideo==true &&
        v.bridgeMetadata?.status=="skip_mixed_content" &&
        ((v.width?:0)<=0 || (v.height?:0)<=0 || v.duration==null)
    fun clear(){
        generation++;active?.cancel();active=null;activeKey=null
        attempts.clear();result.clear();candidates=emptyList();tab=null;page=null
    }
    fun update(tab:Any?,page:String?,videos:List<PageVideo>,enabled:Boolean,onChanged:()->Unit){
        if(!enabled || tab==null || page==null){clear();return}
        if(this.tab!==tab || this.page!=page){clear();this.tab=tab;this.page=page}
        candidates=videos.filter(::eligible)
        val keys=candidates.map(::key).toSet()
        result.keys.retainAll(keys)
        if(activeKey?.let{it !in keys}==true){generation++;active?.cancel();active=null;activeKey=null}
        pump(onChanged)
    }
    fun display(videos:List<PageVideo>):List<PageVideo> = videos.map { v ->
        val m=result[key(v)]
        if(m!=null && eligible(v))v.copy(bridgeMetadata=m) else v
    }
    private fun pump(onChanged:()->Unit){
        if(active!=null || attempts.size>=2)return
        val video=candidates.firstOrNull{key(it) !in attempts}?:return
        val k=key(video);attempts.add(k);activeKey=k
        val epoch=generation
        BridgeMetadataDiagnostics.nativeRecord("started",0,0,null,null,null)
        active=scope.launch(start=CoroutineStart.LAZY) {
            val out=runCatching{BridgeNativeMetadata.probe(context,video)}.getOrElse{
                if(it is kotlinx.coroutines.CancellationException)throw it
                BridgeNativeMetadata.Outcome("io",null,0,0)
            }
            if(epoch!=generation || activeKey!=k || candidates.none{key(it)==k})return@launch
            BridgeMetadataDiagnostics.nativeRecord(out.reason,out.requests,out.bytes,out.info?.width,out.info?.height,out.info?.duration)
            out.info?.let{info ->
                result[k]=BridgeVideoMetadata(0,"complete",0,out.bytes,out.requests,info.width,info.height,info.duration,false)
            }
            active=null;activeKey=null
            if(out.info!=null)onChanged()
            pump(onChanged)
        }
        active?.start()
    }
}
