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
    @Test fun validatesOnlyBoundedPartialResponseAndNeverFollowsRedirects() {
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
    @Test fun exactTargetPublicAddressAndCancellationGates() {
        assertEquals("/movie.mp4?token=abc%2Bxyz",m.target("http://media.example/movie.mp4?token=abc%2Bxyz")!!.path)
        assertNull(m.target("https://media.example/movie.mp4"))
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
