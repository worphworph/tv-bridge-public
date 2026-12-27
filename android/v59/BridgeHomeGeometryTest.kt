package com.phlox.tvwebbrowser.activity.main
import org.junit.Assert.*
import org.junit.Test

class BridgeHomeGeometryTest {
    private fun item(id:Int,x:Float,y:Float,search:Boolean=false,group:Int=0,open:Boolean=false,link:Boolean=true)=
        BridgeHomeGeometry.Target(id,x,y,x+80,y+40,search,search,link,group,open)
    @Test fun twentyDirectionsUseOneSnapshotAndFirstTile() {
        val search=item(1,90f,0f,true,link=false)
        val left=item(2,0f,80f);val right=item(3,100f,80f)
        var s=BridgeHomeGeometry.Snapshot(listOf(search,left,right),1,1)
        var probes=1;var moved=0
        repeat(20){ i ->
            val action=if(i==0)4 else if(i%2==1)2 else 1
            val n=s.direction(action)!!.target
            if(n.id!=s.selectedId)moved++
            if(i==0)assertEquals(2,n.id)
            s=s.choose(n.id)
        }
        assertEquals(1,probes)
        assertEquals(20,moved)
        assertNull(s.focusedId)
        val edge=s.direction(2)!!.target
        assertEquals(s.selectedId,edge.id)
    }
    @Test fun topGridRowUpSelectsSearchRegardlessOfColumnCount() {
        for(columns in listOf(2,3,5)){
            val search=item(1,140f,0f,true,link=false)
            val engine=item(2,0f,0f,link=false)
            val top=(0 until columns).map{item(10+it,100f*it,80f)}
            val lower=(0 until columns).map{item(30+it,100f*it,160f)}
            val s=BridgeHomeGeometry.Snapshot(listOf(search,engine)+top+lower,1,null)
            assertEquals(top.first().id,s.direction(4)!!.target.id)
            assertEquals(2,s.direction(1)!!.target.id)
            for (t in top)assertEquals(1,s.choose(t.id).direction(3)!!.target.id)
            for (i in lower.indices)assertEquals(top[i].id,s.choose(lower[i].id).direction(3)!!.target.id)
        }
    }
    @Test fun exactOwnedSearchPairSurvivesImeRemeasureAndRepeatedTileNavigation() {
        val chooser=BridgeHomeGeometry.Target(1,136f,111f,179f,150f,false,false,false,3,false,true,2)
        val icon=BridgeHomeGeometry.Target(2,189f,115f,207.25f,146f,false,false,true,0,false)
        val query=BridgeHomeGeometry.Target(3,217f,119f,813f,141f,true,true,false,0,false,false,1)
        val tile1=BridgeHomeGeometry.Target(4,115f,202f,351f,305f,false,false,true,0,false)
        val tile2=tile1.copy(id=5,left=362f,right=598f)
        // Even a legacy/unexpected extra same-row link cannot steal adjacency.
        repeat(3) { i ->
            val targets=listOf(chooser,icon.copy(right=206.75f+i*.5f),query,tile1,tile2)
            var state=BridgeHomeGeometry.Snapshot(targets,query.id,null)
            fun step(action:Int,expected:Int){
                val decision=state.direction(action)!!
                assertEquals(expected,decision.target.id)
                state=state.choose(decision.target.id)
            }
            step(1,chooser.id);step(2,query.id);step(4,tile1.id)
            step(2,tile2.id);step(3,query.id);step(1,chooser.id)
            step(2,query.id)
        }
    }
    @Test fun horizontalTileMovementStaysInTheRow() {
        val search=item(1,140f,0f,true,link=false)
        val engine=item(2,0f,50f,group=9,open=true,link=false).copy(summary=true)
        val left=item(10,0f,100f);val middle=item(11,100f,100f);val right=item(12,200f,100f)
        val lower=item(13,0f,180f)
        val s=BridgeHomeGeometry.Snapshot(listOf(search,engine,left,middle,right,lower),12,null)
        assertEquals(11,s.direction(1)!!.target.id)
        assertEquals(10,s.choose(11).direction(1)!!.target.id)
        assertEquals(10,s.choose(10).direction(1)!!.target.id)
        assertEquals(11,s.choose(10).direction(2)!!.target.id)
    }
    @Test fun detailsScopeAndStaleLocation() {
        val menu=item(5,0f,0f,group=9,open=true,link=false).copy(summary=true)
        val option=item(6,0f,80f,group=9,open=true,link=false)
        val option2=item(8,0f,125f,group=9,open=true,link=false)
        val outside=item(7,0f,190f)
        val s=BridgeHomeGeometry.Snapshot(listOf(menu,option,option2,outside),5,null)
        assertEquals(6,s.direction(4)!!.target.id)
        assertTrue(s.choose(6).direction(3)!!.closeDetails)
        assertTrue(s.choose(6).direction(1)!!.closeDetails)
        assertTrue(s.choose(6).direction(2)!!.closeDetails)
        assertEquals(8,s.choose(6).direction(4)!!.target.id)
        assertFalse(s.choose(6).direction(4)!!.closeDetails)
        assertEquals(6,s.choose(8).direction(3)!!.target.id)
        assertTrue(s.choose(8).direction(4)!!.closeDetails)
        assertTrue(option.nearby(option.copy(top=81f,bottom=121f),4f))
        assertFalse(option.nearby(option.copy(top=130f,bottom=170f),4f))
        assertFalse(option.nearby(outside,10f))
    }
    @Test fun checkedMiddleEngineCanMoveUpAndDownWithoutClosing() {
        val items=(0..3).map{item(10+it,20f,90f+it*50,group=9,open=true,link=false)}
        val s=BridgeHomeGeometry.Snapshot(items,items[1].id,null)
        assertEquals(items[0].id,s.direction(3)!!.target.id)
        assertFalse(s.direction(3)!!.closeDetails)
        assertTrue(s.choose(items[0].id).direction(3)!!.closeDetails)
        assertEquals(items[2].id,s.direction(4)!!.target.id)
        assertTrue(s.choose(items.last().id).direction(4)!!.closeDetails)
    }
    @Test fun onePendingOkNeverSubstitutesRemovedOrMovedSelectionAndOnlyOneRefresh() {
        val search=item(1,0f,0f,true,link=false)
        val tile=item(2,20f,100f)
        val different=item(3,120f,100f)
        val snapshot=BridgeHomeGeometry.Snapshot(listOf(search,tile,different),tile.id,null)
        val pending=BridgeHomeGeometry.PendingOk(tile.id)
        assertEquals(tile,pending.target(snapshot))
        assertNull(pending.target(snapshot.choose(different.id)))
        assertNull(pending.target(snapshot.copy(targets=listOf(search,different))))
        assertEquals(tile.id,pending.refresh()!!.targetId)
        assertNull(pending.refresh()!!.refresh())
        val cold=BridgeHomeGeometry.PendingOk(0)
        assertNull(cold.target(snapshot));assertEquals(search,cold.target(snapshot.choose(search.id)))
    }
}
