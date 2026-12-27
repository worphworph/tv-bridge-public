package com.phlox.tvwebbrowser.activity.main

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** CSS page coordinates, derived from the actual visual viewport, not screen or layout guessing. */
internal object BridgeSmartZoomPolicy {
    data class Rect(val left: Double, val top: Double, val right: Double, val bottom: Double) {
        val width get() = right-left
        val height get() = bottom-top
        val centerX get() = (left+right)/2
        val centerY get() = (top+bottom)/2
    }
    data class Viewport(val x: Double, val y: Double, val width: Double, val height: Double,
        val scale: Double, val layoutWidth: Double, val documentWidth: Double, val documentHeight: Double)
    data class Origin(val x: Double, val y: Double)
    fun valid(rect: Rect, v: Viewport): Boolean {
        if (!listOf(rect.left,rect.top,rect.right,rect.bottom,v.x,v.y,v.width,v.height,
            v.scale,v.layoutWidth,v.documentWidth,v.documentHeight).all { it.isFinite() }) return false
        return rect.width>=24 && rect.height>=16 && v.width>=32 && v.height>=32 && v.scale>0 &&
            v.layoutWidth>=32 && v.documentWidth>=v.width-2 && v.documentHeight>=v.height-2 &&
            v.documentWidth<=10_000_000 && v.documentHeight<=10_000_000 && v.x>= -2 && v.y>= -2 &&
            v.x+v.width<=v.documentWidth+2 && v.y+v.height<=v.documentHeight+2 &&
            rect.left>=0 && rect.top>=0 && rect.right<=v.documentWidth+2 && rect.bottom<=v.documentHeight+2
    }
    // Keep a small, proportional breathing space around the full region.
    // Pinch zoom may clamp to the provider's permitted scale; verify after it.
    fun factor(rect: Rect, v: Viewport): Double? {
        if(!valid(rect,v)) return null
        val ratio=desiredFactor(rect,v)?:return null
        return ratio.takeIf { it>=0.25 }?.coerceAtMost(3.5)
    }
    fun desiredFactor(rect: Rect,v:Viewport):Double? =
        if(valid(rect,v))min(v.width/rect.width,v.height/rect.height)*0.92 else null
    // Fixed/sticky targets cannot be centered by document scrolling.
    // Limit a viewport-center pinch to a factor that retains the whole
    // initially visible box; native geometry is verified afterwards.
    fun anchoredFactor(rect:Rect,v:Viewport):Double? {
        val desired=factor(rect,v)?:return null
        if(!fullyVisible(rect,v))return null
        val x=v.x+v.width/2;val y=v.y+v.height/2
        val dx=maxOf(abs(rect.left-x),abs(rect.right-x));val dy=maxOf(abs(rect.top-y),abs(rect.bottom-y))
        val safe=min(v.width/(2*dx),v.height/(2*dy))
        return min(desired,maxOf(1.0,safe*0.99))
    }
    fun center(rect: Rect, v: Viewport): Origin? {
        if(!valid(rect,v))return null
        return Origin((rect.centerX-v.width/2).coerceIn(0.0,(v.documentWidth-v.width).coerceAtLeast(0.0)),
            (rect.centerY-v.height/2).coerceIn(0.0,(v.documentHeight-v.height).coerceAtLeast(0.0)))
    }
    /** Native scroll offsets are in view pixels. Use the observed current origin,
     * not a previous layout viewport or global display dimensions. */
    fun scrollTarget(rect: Rect,v: Viewport,viewWidth:Int,viewHeight:Int,scrollX:Int,scrollY:Int):Pair<Int,Int>? {
        val center=center(rect,v)?:return null
        if(viewWidth<=0||viewHeight<=0)return null
        val pxX=viewWidth/v.width
        val pxY=viewHeight/v.height
        if(abs(pxX/pxY-1)>0.08)return null
        val x=scrollX+(center.x-v.x)*pxX
        val y=scrollY+(center.y-v.y)*pxY
        if(!x.isFinite()||!y.isFinite()||x>Int.MAX_VALUE||y>Int.MAX_VALUE)return null
        return Pair(x.roundToInt().coerceAtLeast(0),y.roundToInt().coerceAtLeast(0))
    }
    fun fullyVisible(rect:Rect,v:Viewport):Boolean = valid(rect,v)&&rect.left>=v.x-2&&rect.top>=v.y-2&&
        rect.right<=v.x+v.width+2&&rect.bottom<=v.y+v.height+2
    fun centered(rect:Rect,v:Viewport):Boolean=fullyVisible(rect,v)&&
        abs(rect.centerX-v.x-v.width/2)<=v.width*0.04&&abs(rect.centerY-v.y-v.height/2)<=v.height*0.04
    fun visualZoomPercent(v:Viewport):Int=(100*v.layoutWidth/v.width).roundToInt()
}
