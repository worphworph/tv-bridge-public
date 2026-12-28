package com.phlox.tvwebbrowser.activity.main

import android.webkit.WebView
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** A single guarded native pinch/scroll operation. Never reload, touch the DOM,
 * submit a form, persist a zoom preference or launch another renderer. */
internal object BridgeSmartZoom {
    private data class Sample(val documentId:String,val token:String,val kind:String,
        val rect:BridgeSmartZoomPolicy.Rect,val viewport:BridgeSmartZoomPolicy.Viewport,val imageReady:Boolean,val anchored:Boolean,val semanticKind:String)
    private fun read(json:JSONObject):Sample? {
        val id=json.optString("document_id")
        val token=json.optString("zoom_token")
        if(!id.matches(Regex("[a-f0-9]{32}"))||!token.matches(Regex("[a-f0-9]{32}")))return null
        val kind=json.optString("region_kind")
        if(kind !in setOf("form","main","region","element","image","described"))return null
        val r=json.optJSONArray("rect")?:return null
        if(r.length()!=4)return null
        val rect=BridgeSmartZoomPolicy.Rect(r.optDouble(0),r.optDouble(1),r.optDouble(2),r.optDouble(3))
        val v=json.optJSONObject("viewport")?:return null
        val viewport=BridgeSmartZoomPolicy.Viewport(v.optDouble("x"),v.optDouble("y"),v.optDouble("w"),v.optDouble("h"),
            v.optDouble("scale"),v.optDouble("layout_w"),v.optDouble("document_w"),v.optDouble("document_h"))
        if(!BridgeSmartZoomPolicy.valid(rect,viewport))return null
        val semantic=json.optString("semantic_kind")
        if(kind in setOf("described","image")&&semantic !in setOf("image","figure","heading","paragraph","section","article","main","header","footer","table","aside","nav","form","group","control","block"))return null
        return Sample(id,token,kind,rect,viewport,kind!="image"||json.optBoolean("image_ready",false),json.optBoolean("anchored"),semantic)
    }
    private fun allowedError(reply:JSONObject)=reply.optString("error").takeIf { it in setOf(
        "visual_viewport_unavailable","zoom_region_changed","zoom_region_ambiguous","zoom_region_unavailable",
        "invalid_zoom_target","snapshot_expired","element_not_found","page_changed","document_unavailable","document_reload_required","unsupported_engine",
        "document_busy","document_timeout","document_dispatch_failed","zoom_search_limited") } ?: "zoom_geometry_unavailable"

    suspend fun fit(view:WebView,expectedUrl:String,target:String,selection:JSONObject?,valid:()->Boolean,
        request:suspend (JSONObject)->JSONObject):JSONObject {
        var mutated=false
        fun fail(reason:String):JSONObject=JSONObject().put("state",if(mutated) "zoom_requested" else "rejected")
            .put("error",reason).put("observation",JSONObject().put("verified",false))
        try {
            if(!valid()||target !in setOf("auto","form","main","region","element","described"))return fail("zoom_region_unavailable")
            fun position()=listOf(view.scrollX,view.scrollY,view.width,view.height)
            val initialPosition=position()
            val initial=JSONObject().put("expected_url",expectedUrl).put("action","zoom_fit_probe").put("zoom_target",target)
            if(selection!=null)selection.keys().forEach { key->initial.put(key,selection.get(key)) }
            val firstReply=request(initial)
            if(!valid()||position()!=initialPosition)return fail("page_changed")
            val first=read(firstReply)?:return fail(allowedError(firstReply))
            suspend fun observe():Sample? {
                if(!valid())return null
                val reply=request(JSONObject().put("expected_url",expectedUrl).put("action","zoom_fit_probe")
                    .put("expected_document_id",first.documentId).put("zoom_token",first.token))
                if(!valid())return null
                return read(reply)?.takeIf { it.documentId==first.documentId&&it.token==first.token&&it.kind==first.kind&&it.semanticKind==first.semanticKind&&it.anchored==first.anchored }
            }
            // Reject geometry before movement. An offscreen image may be
            // lazy-loaded: first scroll once, then remeasure the exact node.
            BridgeSmartZoomPolicy.factor(first.rect,first.viewport)?:return fail("zoom_region_too_large_or_small")
            val initialDest=if(first.anchored)Pair(view.scrollX,view.scrollY) else
                BridgeSmartZoomPolicy.scrollTarget(first.rect,first.viewport,view.width,view.height,view.scrollX,view.scrollY)
                    ?:return fail("visual_viewport_unavailable")
            val working=if(first.kind in setOf("image","described")&&!first.anchored&&!BridgeSmartZoomPolicy.fullyVisible(first.rect,first.viewport)){
                if(abs(initialDest.first-view.scrollX)>2||abs(initialDest.second-view.scrollY)>2){
                    mutated=true
                    view.scrollTo(initialDest.first,initialDest.second)
                    delay(220)
                }
                val settled=position()
                val observed=observe()?:return fail("zoom_region_changed")
                if(!valid()||position()!=settled)return fail("page_changed")
                observed
            }else first
            val factor=(if(working.anchored)BridgeSmartZoomPolicy.anchoredFactor(working.rect,working.viewport) else BridgeSmartZoomPolicy.factor(working.rect,working.viewport))
                ?:return fail("zoom_region_too_large_or_small")
            val capped=(BridgeSmartZoomPolicy.desiredFactor(working.rect,working.viewport)?:factor)>factor
            val withinScale=abs(factor-1.0)<0.015
            val nativeAllowed=if(factor>1) view.canZoomIn() else view.canZoomOut()
            if(!withinScale&&nativeAllowed){
                mutated=true
                view.zoomBy(factor.toFloat())
                delay(380)
            }
            val afterPosition=position()
            val after=observe()?:return fail("zoom_region_changed")
            if(!valid()||position()!=afterPosition)return fail("page_changed")
            val dest=if(after.anchored)Pair(view.scrollX,view.scrollY) else
                BridgeSmartZoomPolicy.scrollTarget(after.rect,after.viewport,view.width,view.height,view.scrollX,view.scrollY)
                    ?:return fail("visual_viewport_unavailable")
            val final=if(abs(dest.first-view.scrollX)>2||abs(dest.second-view.scrollY)>2){
                mutated=true
                view.scrollTo(dest.first,dest.second)
                delay(140)
                observe()?:return fail("zoom_region_changed")
            } else after
            if(!valid())return fail("page_changed")
            val fit=BridgeSmartZoomPolicy.fullyVisible(final.rect,final.viewport)&&final.imageReady
            val centered=BridgeSmartZoomPolicy.centered(final.rect,final.viewport)
            val scaleLimited=capped||!withinScale&&abs(final.viewport.width/working.viewport.width*factor-1.0)>0.08
            val out=JSONObject().put("state",if(fit) "completed" else if(mutated) "zoom_requested" else "rejected")
                .put("region_kind",final.kind)
                .put("visual_zoom_percent",BridgeSmartZoomPolicy.visualZoomPercent(final.viewport))
                .put("before_visual_zoom_percent",BridgeSmartZoomPolicy.visualZoomPercent(first.viewport))
                .put("scale_limited",scaleLimited).put("centered",centered)
                .put("region_rect",JSONArray(listOf(final.rect.left,final.rect.top,final.rect.right,final.rect.bottom)))
                .put("visual_viewport",JSONArray(listOf(final.viewport.x,final.viewport.y,final.viewport.width,final.viewport.height)))
                .put("observation",JSONObject().put("verified",fit).put("kind","smart_zoom_fit").put("fully_visible",fit))
            if(final.semanticKind.isNotEmpty())out.put("semantic_kind",final.semanticKind)
            if(final.anchored)out.put("anchored",true)
            if(!fit)out.put("error","native_zoom_or_scroll_limit")
            return out
        } catch (cancelled:CancellationException) {
            throw cancelled
        } catch (_:Exception) {
            return fail("native_zoom_unconfirmed")
        }
    }
}
