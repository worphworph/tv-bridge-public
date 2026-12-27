package com.phlox.tvwebbrowser.activity.main

import kotlin.math.abs

/** Only geometry and ephemeral integers of the current owned document; no text/URLs. */
internal object BridgeHomeGeometry {
    data class Target(val id: Int, val left: Float, val top: Float, val right: Float, val bottom: Float,
        val search: Boolean, val editable: Boolean, val link: Boolean, val details: Int, val detailsOpen: Boolean, val summary:Boolean=false, val searchPart:Int=0) {
        val x get() = (left + right) / 2
        val y get() = (top + bottom) / 2
        fun nearby(other: Target, tolerance: Float): Boolean = id == other.id &&
            abs(x-other.x)<=tolerance && abs(y-other.y)<=tolerance &&
            abs((right-left)-(other.right-other.left))<=tolerance*2 &&
            abs((bottom-top)-(other.bottom-other.top))<=tolerance*2
    }
    data class Snapshot(val targets: List<Target>, val selectedId: Int, val focusedId: Int?) {
        val selected get() = targets.firstOrNull { it.id==selectedId }
        data class Decision(val target:Target,val closeDetails:Boolean=false)
        fun direction(action: Int): Decision? {
            val cur=selected ?: return null
            if(action !in 1..4)return Decision(cur)
            if(cur.detailsOpen){
                if(action==1||action==2)return Decision(cur,true)
                val options=targets.filter { it.details==cur.details&&it.detailsOpen&&!it.summary }
                    .sortedWith(compareBy<Target>{it.top}.thenBy{it.left})
                val index=options.indexOfFirst { it.id==cur.id }
                if(cur.summary) return if(action==4&&options.isNotEmpty())Decision(options.first()) else Decision(cur,true)
                val next=index+if(action==3)-1 else 1
                return if(index>=0&&next in options.indices)Decision(options[next]) else Decision(cur,true)
            }
            // Exact recognized authored Home pair: semantic adjacency, not
            // subpixel geometry or an intervening provider icon.
            if(cur.searchPart==1&&action==1)
                return Decision(targets.singleOrNull { it.searchPart==2 } ?: cur)
            if(cur.searchPart==2&&action==2)
                return Decision(targets.singleOrNull { it.searchPart==1 } ?: cur)
            if(action==4&&cur.search){
                val below=targets.filter { !it.editable && it.top>=cur.bottom-4 && it.id!=cur.id }
                val links=below.filter { it.link }
                val firstRow=(links.ifEmpty { below }).sortedWith(compareBy<Target>{it.top}.thenBy{it.left})
                val first=firstRow.firstOrNull() ?: return Decision(cur)
                return Decision(firstRow.filter { it.top<first.bottom&&it.bottom>first.top }
                    .minWithOrNull(compareBy<Target>{it.left}.thenBy{it.top}) ?: first)
            }
            // The entire first visible tile row goes UP to the unique search field,
            // never sideways to the engine selector based on mere x proximity.
            if(action==3&&cur.link&&!cur.detailsOpen){
                val search=targets.singleOrNull { it.search }
                if(search!=null){
                    val links=targets.filter { it.link && it.top>=search.bottom-4 }.sortedBy { it.top }
                    val first=links.firstOrNull()
                    if(first!=null&&links.any { it.id==cur.id&&it.top<first.bottom&&it.bottom>first.top })
                        return Decision(search)
                }
            }
            val dx=if(action==1)-1 else if(action==2)1 else 0
            val dy=if(action==3)-1 else if(action==4)1 else 0
            var best=cur
            var score=Float.POSITIVE_INFINITY
            for(p in targets){
                if(p.id==cur.id || cur.detailsOpen&&(p.details!=cur.details || !cur.summary&&p.summary))continue
                // Horizontal tile focus must stay in the same visible row.
                if(cur.link&&!cur.detailsOpen&&(action==1||action==2)&&
                    (!p.link||p.detailsOpen||p.top>=cur.bottom||p.bottom<=cur.top))continue
                val vx=p.x-cur.x;val vy=p.y-cur.y
                val forward=vx*dx+vy*dy
                if(forward<=4)continue
                val cross=abs(vx*dy-vy*dx)
                val cost=forward+cross*2.5f+if(cross>forward*2)cross*3 else 0f
                if(cost<score){score=cost;best=p}
            }
            return Decision(best,cur.detailsOpen&&best.id==cur.id)
        }
        fun choose(id:Int): Snapshot = copy(selectedId=id,focusedId=if(focusedId==selectedId&&id!=selectedId)null else focusedId)
    }
    /** One released physical OK bound to an exact logical target. Zero is
     * only the initial unambiguous search field, never a substitute tile. */
    data class PendingOk(val targetId:Int,val retry:Boolean=false) {
        fun target(snapshot:Snapshot):Target? = snapshot.selected?.takeIf {
            if(targetId==0)it.search else it.id==targetId
        }
        fun refresh():PendingOk? = if(retry||targetId<=0)null else copy(retry=true)
    }
    data class Probe(val target:Target,val snapshot:Snapshot?,val prefMarked:Boolean=false,val prefToken:String?=null,val restoreFound:Boolean=false,val restoreAck:Boolean=false)
}
