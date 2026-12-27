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
        val rect:BridgeSmartZoomPolicy.Rect,val viewport:BridgeSmartZoomPolicy.Viewport)
    private fun read(json:JSONObject):Sample? {
        val id=json.optString("document_id")
        val token=json.optString("zoom_token")
        if(!id.matches(Regex("[a-f0-9]{32}"))||!token.matches(Regex("[a-f0-9]{32}")))return null
        val kind=json.optString("region_kind")
        if(kind !in setOf("form","main","region","element"))return null
        val r=json.optJSONArray("rect")?:return null
        if(r.length()!=4)return null
        val rect=BridgeSmartZoomPolicy.Rect(r.optDouble(0),r.optDouble(1),r.optDouble(2),r.optDouble(3))
        val v=json.optJSONObject("viewport")?:return null
        val viewport=BridgeSmartZoomPolicy.Viewport(v.optDouble("x"),v.optDouble("y"),v.optDouble("w"),v.optDouble("h"),
            v.optDouble("scale"),v.optDouble("layout_w"),v.optDouble("document_w"),v.optDouble("document_h"))
        if(!BridgeSmartZoomPolicy.valid(rect,viewport))return null
        return Sample(id,token,kind,rect,viewport)
    }
    private fun allowedError(reply:JSONObject)=reply.optString("error").takeIf { it in setOf(
        "visual_viewport_unavailable","zoom_region_changed","zoom_region_ambiguous","zoom_region_unavailable",
        "invalid_zoom_target","snapshot_expired","element_not_found","page_changed","document_unavailable","document_reload_required","unsupported_engine",
        "document_busy","document_timeout","document_dispatch_failed") } ?: "zoom_geometry_unavailable"

    suspend fun fit(view:WebView,expectedUrl:String,target:String,selection:JSONObject?,valid:()->Boolean,
        request:suspend (JSONObject)->JSONObject):JSONObject {
        var mutated=false
        fun fail(reason:String):JSONObject=JSONObject().put("state",if(mutated) "zoom_requested" else "rejected")
            .put("error",reason).put("observation",JSONObject().put("verified",false))
        try {
            if(!valid()||target !in setOf("auto","form","main","region","element"))return fail("zoom_region_unavailable")
            fun position()=listOf(view.scrollX,view.scrollY,view.width,view.height)
            val initialPosition=position()
            val initial=JSONObject().put("expected_url",expectedUrl).put("action","zoom_fit_probe").put("zoom_target",target)
            if(selection!=null)selection.keys().forEach { key->initial.put(key,selection.get(key)) }
            val firstReply=request(initial)
            if(!valid()||position()!=initialPosition)return fail("page_changed")
            val first=read(firstReply)?:return fail(allowedError(firstReply))
            val factor=BridgeSmartZoomPolicy.factor(first.rect,first.viewport)?:return fail("zoom_region_too_large_or_small")
            if(BridgeSmartZoomPolicy.scrollTarget(first.rect,first.viewport,view.width,view.height,view.scrollX,view.scrollY)==null)
                return fail("visual_viewport_unavailable")
            val withinScale=abs(factor-1.0)<0.015
            val nativeAllowed=if(factor>1) view.canZoomIn() else view.canZoomOut()
            if(!withinScale&&nativeAllowed){
                // WebView applies this as pinch zoom, not page zoom/reflow.
                mutated=true
                view.zoomBy(factor.toFloat())
                delay(380)
            }
            suspend fun observe():Sample? {
                if(!valid())return null
                val reply=request(JSONObject().put("expected_url",expectedUrl).put("action","zoom_fit_probe")
                    .put("expected_document_id",first.documentId).put("zoom_token",first.token))
                if(!valid())return null
                return read(reply)?.takeIf { it.documentId==first.documentId&&it.token==first.token&&it.kind==first.kind }
            }
            val afterPosition=position()
            val after=observe()?:return fail("zoom_region_changed")
            if(!valid()||position()!=afterPosition)return fail("page_changed")
            val dest=BridgeSmartZoomPolicy.scrollTarget(after.rect,after.viewport,view.width,view.height,view.scrollX,view.scrollY)
                ?:return fail("visual_viewport_unavailable")
            val final=if(abs(dest.first-view.scrollX)>2||abs(dest.second-view.scrollY)>2){
                mutated=true
                view.scrollTo(dest.first,dest.second)
                delay(140)
                observe()?:return fail("zoom_region_changed")
            } else after
            if(!valid())return fail("page_changed")
            val fit=BridgeSmartZoomPolicy.fullyVisible(final.rect,final.viewport)
            val centered=BridgeSmartZoomPolicy.centered(final.rect,final.viewport)
            val scaleLimited=!withinScale&&abs(final.viewport.width/first.viewport.width*factor-1.0)>0.08
            val out=JSONObject().put("state",if(fit) "completed" else if(mutated) "zoom_requested" else "rejected")
                .put("region_kind",final.kind)
                .put("visual_zoom_percent",BridgeSmartZoomPolicy.visualZoomPercent(final.viewport))
                .put("before_visual_zoom_percent",BridgeSmartZoomPolicy.visualZoomPercent(first.viewport))
                .put("scale_limited",scaleLimited).put("centered",centered)
                .put("region_rect",JSONArray(listOf(final.rect.left,final.rect.top,final.rect.right,final.rect.bottom)))
                .put("visual_viewport",JSONArray(listOf(final.viewport.x,final.viewport.y,final.viewport.width,final.viewport.height)))
                .put("observation",JSONObject().put("verified",fit).put("kind","smart_zoom_fit").put("fully_visible",fit))
            if(!fit)out.put("error","native_zoom_or_scroll_limit")
            return out
        } catch (cancelled:CancellationException) {
            throw cancelled
        } catch (_:Exception) {
            return fail("native_zoom_unconfirmed")
        }
    }
}
