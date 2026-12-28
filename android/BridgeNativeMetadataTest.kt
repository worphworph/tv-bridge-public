package com.phlox.tvwebbrowser.activity.main
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.nio.ByteBuffer

class BridgeNativeMetadataTest {
    private val m=BridgeNativeMetadata
    private fun box(type:String,vararg parts:ByteArray):ByteArray {
        val n=8+parts.sumOf{it.size}
        return ByteBuffer.allocate(n).putInt(n).put(type.toByteArray(Charsets.US_ASCII)).apply{parts.forEach{put(it)}}.array()
    }
    private fun moov(encrypted:Boolean=false):ByteArray {
        val mvhd=ByteBuffer.allocate(20).putInt(12,1000).putInt(16,123400).array()
        val tkhd=ByteBuffer.allocate(84).putInt(76,854*65536).putInt(80,480*65536).array()
        val hdlr=ByteBuffer.allocate(12).putInt(8,0x76696465).array()
        val track=box("trak",box("tkhd",tkhd),box("mdia",box("hdlr",hdlr)))
        return if(encrypted)box("moov",box("pssh",ByteArray(8)),box("mvhd",mvhd),track)
            else box("moov",box("mvhd",mvhd),track)
    }
    @Test fun parsesFirstRangeWithNoSecondRequest() {
        val bytes=box("ftyp","isom".toByteArray())+moov()
        val result=m.parse(BridgeNativeMetadata.Range(bytes,0,1000000)){fail("no second read");null}!!
        assertEquals(854,result.width);assertEquals(480,result.height);assertEquals(123.4,result.duration!!,0.001)
    }
    @Test fun skipsLargeMediaBoxAndReadsExactMoovOffsetOnly() {
        val ftyp=box("ftyp","isom".toByteArray())
        val mdat=ByteBuffer.allocate(8).putInt(600000).put("mdat".toByteArray()).array()
        val bytes=ftyp+mdat
        val expected=ftyp.size.toLong()+600000
        var count=0
        val result=m.parse(BridgeNativeMetadata.Range(bytes,0,1000000)){offset ->
            assertEquals(expected,offset);count++
            BridgeNativeMetadata.Range(moov(),offset,1000000)
        }!!
        assertEquals(1,count);assertEquals(854,result.width);assertEquals(480,result.height)
        assertNull(m.parse(BridgeNativeMetadata.Range(bytes,0,1000000)){offset->BridgeNativeMetadata.Range(moov(),offset+1,1000000)})
    }
    @Test fun encryptedOrMalformedMetadataDoesNotDisplay() {
        val prefix=box("ftyp","isom".toByteArray())
        assertNull(m.parse(BridgeNativeMetadata.Range(prefix+moov(true),0,1000000)){null})
        assertNull(m.parse(BridgeNativeMetadata.Range(byteArrayOf(1,2,3),0,1000000)){null})
    }
    @Test fun validatesOnlyBoundedPartialResponseAndRejectsRedirectAsData() {
        val headers=mapOf("content-range" to "bytes 0-262143/900000","content-length" to "262144")
        assertEquals(262144 to 900000L,m.validatedRange(206,headers,0))
        assertNull(m.validatedRange(200,headers,0));assertNull(m.validatedRange(302,headers,0))
        assertNull(m.validatedRange(206,headers,1))
        assertNull(m.validatedRange(206,headers+("content-length" to "262145"),0))
        assertNull(m.validatedRange(206,headers+("content-range" to "bytes 0-262144/900000"),0))
        assertNull(m.validatedRange(206,headers+("content-range" to "bytes 0-262143/262144"),0))
        assertNull(m.validatedRange(206,headers+("transfer-encoding" to "chunked"),0))
        assertNull(m.validatedRange(206,headers+("content-encoding" to "gzip"),0))
    }
    @Test fun ordinaryRedirectsResolveExactLocationAndRejectDowngradeOrCredentials() {
        val base=m.target("http://media.example/a/movie.mp4?old=1")!!
        val next=m.redirected(base,"https://cdn.example/v.mp4?token=x%2Bz")!!
        assertTrue(next.secure);assertEquals(443,next.port)
        assertEquals("/v.mp4?token=x%2Bz",next.path)
        assertEquals("/a/next.mp4",m.redirected(base,"next.mp4")!!.path)
        assertEquals("/a/movie.mp4?new=2",m.redirected(base,"?new=2")!!.path)
        assertEquals("cdn.example",m.redirected(base,"//cdn.example/next")!!.host)
        assertNull(m.redirected(next,"http://cdn.example/v.mp4"))
        assertNull(m.redirected(base,"https://user@cdn.example/v.mp4"))
        assertNull(m.redirected(base,"http://example.local/v.mp4"))
        assertNull(m.redirected(base,"https://cdn.example:8443/v.mp4"))
        assertNull(m.redirected(base,"file:///private/data"))
        for(status in listOf(301,302,303,307,308))assertTrue(m.followable(status))
        for(status in listOf(200,206,300,304,305,309))assertFalse(m.followable(status))
    }
    @Test fun redirectFlowReusesVerifiedFinalTargetForSecondRangeAndPreservesOffsets() {
        val initial=m.target("http://media.example/possibly.mp4")!!
        val flow=BridgeNativeMetadata.RedirectFlow(initial)
        val calls=ArrayList<Pair<String,Long>>()
        val first=flow.range(0){target,offset ->
            calls.add(target.uri.toString() to offset)
            if(calls.size==1)BridgeNativeMetadata.Reply.Redirect("https://cdn.example/video.mp4?q=a%2Bb")
            else BridgeNativeMetadata.Reply.Data(BridgeNativeMetadata.Range(byteArrayOf(1),offset,900000))
        }
        val second=flow.range(300000){target,offset ->
            calls.add(target.uri.toString() to offset)
            BridgeNativeMetadata.Reply.Data(BridgeNativeMetadata.Range(byteArrayOf(2),offset,900000))
        }
        assertEquals(0L,first.offset);assertEquals(300000L,second.offset)
        assertEquals(listOf("http://media.example/possibly.mp4" to 0L,
            "https://cdn.example/video.mp4?q=a%2Bb" to 0L,
            "https://cdn.example/video.mp4?q=a%2Bb" to 300000L),calls)
        assertEquals("budget",runCatching {flow.range(400000){_,_->fail("third request");throw Exception()}}.exceptionOrNull()?.message)
    }
    @Test fun redirectBudgetIsSharedAcrossBothRangesAndLoopsRefused() {
        val start=m.target("http://media.example/1")!!
        val two=m.target("https://media.example/2")!!
        val three=m.target("https://media.example/3")!!
        val four=m.target("https://media.example/4")!!
        val five=m.target("https://media.example/5")!!
        val tracker=BridgeNativeMetadata.RedirectTracker()
        tracker.begin(start);assertNull(tracker.accept(two))
        assertEquals("redirect_loop",tracker.accept(two))
        assertNull(tracker.accept(three))
        tracker.begin(three) // second range starts from the verified final URL
        assertNull(tracker.accept(four))
        assertEquals("redirect_limit",tracker.accept(five))
        assertEquals(5,m.MAX_REQUESTS)
    }
    @Test fun exactTargetPublicAddressAndCancellationGates() {
        assertEquals("/movie.mp4?token=abc%2Bxyz",m.target("http://media.example/movie.mp4?token=abc%2Bxyz")!!.path)
        assertTrue(m.target("https://media.example/movie.mp4")!!.secure)
        assertNull(m.target("http://user@media.example/movie.mp4"))
        assertNull(m.target("http://media.example:8080/movie.mp4"))
        assertNull(m.target("http://media.local/movie.mp4"))
        assertTrue(m.publicIpv4(InetAddress.getByAddress(byteArrayOf(8,8,8,8))))
        for(s in listOf("127.0.0.1","10.1.2.3","169.254.1.1","192.168.1.1","100.64.1.1","203.0.113.2","224.0.0.1")){
            val b=s.split('.').map{it.toInt().toByte()}.toByteArray()
            assertFalse(m.publicIpv4(InetAddress.getByAddress(b)))
        }
        assertEquals(2000,m.remainingMs(false,3_000_000_000,0))
        assertNull(m.remainingMs(true,3_000_000_000,0))
        assertNull(m.remainingMs(false,3_000_000_000,3_000_000_000))
    }
}
