package com.phlox.tvwebbrowser.activity.main
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicReference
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
    private fun response(text:String)=ByteArrayInputStream(text.toByteArray(Charsets.ISO_8859_1))
    @Test fun exactWireRequestUsesRealCrlfAndNoSessionCredentials() {
        val target=m.target("https://cdn.example/video.mp4?sig=x%2By")!!
        val request=m.requestBytes(target,300000).toString(Charsets.US_ASCII)
        assertEquals("GET /video.mp4?sig=x%2By HTTP/1.1\r\nHost: cdn.example\r\nRange: bytes=300000-562143\r\nAccept-Encoding: identity\r\nConnection: close\r\n\r\n",request)
        assertFalse(request.contains("\\r"));assertFalse(request.contains("\\n"))
        assertFalse(request.contains("Cookie:"));assertFalse(request.contains("Authorization:"));assertFalse(request.contains("Referer:"))
    }
    @Test fun longRedirectAndIdenticalRepeatedLengthAreAcceptedWithoutReadingBody() {
        val location="https://cdn.example/video.mp4?sig="+"q".repeat(5000)
        val input=response("HTTP/1.1 302 Found\r\nLocation: "+location+"\r\n"+
            "Content-Length: 4\r\ncontent-length: 4, 4\r\nSet-Cookie: synthetic="+"x".repeat(6000)+"\r\n\r\nbody")
        val head=m.readHead(input)
        assertEquals(302,head.status);assertEquals(location,head.headers["location"])
        assertEquals("4",head.headers["content-length"])
        assertEquals(setOf("location","content-length"),head.headers.keys)
        assertEquals(4,input.available())
        val source=m.target("http://media.example/file.mp4")!!
        assertEquals(location,m.redirected(source,head.headers["location"]!!)!!.uri.toString())
    }
    @Test fun repeatedIdenticalRangeLengthValidatesButConflictingOrMalformedDoesNot() {
        val head=m.readHead(response("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 0-262143/900000\r\n"+
            "Content-Length: 262144, 262144\r\ncontent-length: 262144\r\n\r\n"))
        assertEquals(262144 to 900000L,m.validatedRange(head.status,head.headers,0))
        fun reason(headers:String)=runCatching{m.readHead(response("HTTP/1.1 206 Partial Content\r\n"+headers+"\r\n"))}.exceptionOrNull()?.message
        assertEquals("header_conflicting_length",reason("Content-Length: 1\r\nContent-Length: 2\r\n"))
        assertEquals("header_conflicting_length",reason("Content-Length: 1, 2\r\n"))
        assertEquals("header_invalid_length",reason("Content-Length: +5\r\n"))
        assertEquals("header_duplicate_location",reason("Location: /a\r\nLocation: /a\r\n"))
        assertEquals("header_duplicate_range",reason("Content-Range: bytes 0-1/9\r\nContent-Range: bytes 0-1/9\r\n"))
    }
    @Test fun malformedAndOversizedHeadersAreRejectedWithSpecificSanitizedReasons() {
        fun reason(raw:String)=runCatching{m.readHead(response(raw))}.exceptionOrNull()?.message
        val prefix="HTTP/1.1 302 Found\r\n"
        assertEquals("header_crlf",reason("HTTP/1.1 302 Found\nLocation: /a\r\n\r\n"))
        assertEquals("header_name",reason(prefix+" broken: folded\r\n\r\n"))
        assertEquals("header_name",reason(prefix+"Location /broken\r\n\r\n"))
        assertEquals("header_control",reason(prefix+"Location: /a\rX\r\n\r\n"))
        assertEquals("header_location_limit",reason(prefix+"Location: /"+"a".repeat(m.MAX_LOCATION)+"\r\n\r\n"))
        assertEquals("header_line_limit",reason(prefix+"X-Ignored: "+"a".repeat(m.MAX_HEADER_LINE)+"\r\n\r\n"))
        assertEquals("header_total_limit",reason(prefix+("X-Ignored: "+"x".repeat(14000)+"\r\n").repeat(5)+"\r\n"))
        assertEquals("header_eof",reason(prefix+"Location: /a\r\n"))
    }
    @Test fun localSocketFixtureExchangesReal302And206AndReadsMp4Metadata() {
        val body=box("ftyp","isom".toByteArray())+moov()
        val loopback=InetAddress.getLoopbackAddress()
        val requests=ArrayList<String>()
        val failure=AtomicReference<Throwable?>()
        ServerSocket(0,2,loopback).use{server ->
            server.soTimeout=3000
            val worker=Thread{
                try{
                    repeat(2){index ->
                        server.accept().use{peer ->
                            peer.soTimeout=3000
                            val bytes=ByteArrayOutputStream()
                            val delimiter=byteArrayOf(13,10,13,10)
                            var matched=0
                            while(matched<4){
                                val c=peer.getInputStream().read()
                                require(c>=0 && bytes.size()<16384)
                                bytes.write(c)
                                matched=if(c==delimiter[matched].toInt())matched+1 else if(c==13)1 else 0
                            }
                            requests.add(bytes.toString("US-ASCII"))
                            val out=peer.getOutputStream()
                            if(index==0){
                                out.write("HTTP/1.1 302 Found\r\nLocation: /resolved.mp4?sig=x%2By\r\nContent-Length: 0\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                            }else{
                                out.write(("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 0-"+(body.size-1)+"/900000\r\n"+
                                    "Content-Length: "+body.size+"\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII))
                                out.write(body)
                            }
                            out.flush()
                        }
                    }
                }catch(t:Throwable){failure.set(t)}
            }
            worker.start()
            try{
                // A local fixture substitutes only the socket endpoint; production
                // still enforces the public DNS/pin policy and cannot connect here.
                val flow=BridgeNativeMetadata.RedirectFlow(m.target("http://fixture.example/original.mp4")!!)
                val first=flow.range(0){target,offset ->
                    Socket(loopback,server.localPort).use{peer ->
                        peer.soTimeout=3000
                        peer.getOutputStream().apply{write(m.requestBytes(target,offset));flush()}
                        val input=DataInputStream(peer.getInputStream())
                        val head=m.readHead(input)
                        if(m.followable(head.status))BridgeNativeMetadata.Reply.Redirect(head.headers["location"]!!)
                        else {
                            val (length,total)=m.validatedRange(head.status,head.headers,offset)!!
                            val response=ByteArray(length);input.readFully(response)
                            BridgeNativeMetadata.Reply.Data(BridgeNativeMetadata.Range(response,offset,total))
                        }
                    }
                }
                val info=m.parse(first){fail("second metadata range not needed");null}!!
                assertEquals(854,info.width);assertEquals(480,info.height);assertEquals(123.4,info.duration!!,0.001)
                worker.join(3000)
                failure.get()?.let{throw AssertionError(it)}
                assertFalse(worker.isAlive)
                assertEquals(2,requests.size)
                assertTrue(requests[0].startsWith("GET /original.mp4 HTTP/1.1\r\n"))
                assertTrue(requests[1].startsWith("GET /resolved.mp4?sig=x%2By HTTP/1.1\r\n"))
                assertTrue(requests.all{it.contains("\r\nRange: bytes=0-262143\r\n") && !it.contains("Cookie:") && !it.contains("Authorization:")})
            }finally{server.close();worker.join(3000)}
        }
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
        repeat(m.MAX_RANGES-2){flow.range(400000L+it){_,offset->BridgeNativeMetadata.Reply.Data(BridgeNativeMetadata.Range(byteArrayOf(1),offset,900000))}}
        assertEquals("budget",runCatching {flow.range(500000){_,_->fail("range budget");throw Exception()}}.exceptionOrNull()?.message)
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
        assertEquals(9,m.MAX_REQUESTS)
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
    private fun sparseFile(file:ByteArray):Pair<BridgeNativeMetadata.ParseResult,List<Long>> {
        val requests=ArrayList<Long>()
        val first=BridgeNativeMetadata.Range(file.copyOfRange(0,minOf(file.size,m.LIMIT)),0,file.size.toLong())
        val result=m.parseDetailed(first){at->
            requests.add(at)
            val p=at.toInt()
            BridgeNativeMetadata.Range(file.copyOfRange(p,minOf(file.size,p+m.SPARSE_LIMIT)),at,file.size.toLong())
        }
        return result to requests
    }
    private fun wideBox(type:String,payload:ByteArray):ByteArray=
        ByteBuffer.allocate(16+payload.size).putInt(1).put(type.toByteArray(Charsets.US_ASCII)).putLong((16+payload.size).toLong()).put(payload).array()
    private fun bigMovie(encrypted:Boolean=false):ByteArray{
        val mvhd=ByteBuffer.allocate(20).putInt(12,1000).putInt(16,123400).array()
        val tkhd=ByteBuffer.allocate(84).putInt(76,1920*65536).putInt(80,1080*65536).array()
        val hdlr=ByteBuffer.allocate(12).putInt(8,0x76696465).array()
        val stsd=box("stsd",ByteBuffer.allocate(8).putInt(4,1).array(),box(if(encrypted)"encv" else "avc1",ByteArray(8)))
        val samples=box("stsz",ByteArray(480000))
        val table=box("stbl",stsd,samples)
        return wideBox("moov",box("mvhd",mvhd)+box("trak",box("tkhd",tkhd),box("mdia",box("minf",table),box("hdlr",hdlr))))
    }
    @Test fun sparseLargeMoovReadsHeaderAfterSampleTableWithoutDownloadingTable() {
        val file=box("ftyp","isom".toByteArray())+bigMovie()+box("mdat",ByteArray(600000))
        val (result,requests)=sparseFile(file)
        assertEquals("complete",result.reason)
        assertEquals(1920,result.info!!.width);assertEquals(1080,result.info!!.height)
        assertEquals(123.4,result.info!!.duration!!,0.001)
        assertTrue(requests.all{it>480000})
        assertTrue(requests.size<=2)
    }
    @Test fun sparseMoovAtEndWithInterveningWideFreeAnd64BitMdat() {
        val ftyp=box("ftyp","isom".toByteArray())
        val media=wideBox("mdat",ByteArray(620000))
        val pad=wideBox("free",ByteArray(100000))
        val (result,requests)=sparseFile(ftyp+media+pad+bigMovie())
        assertEquals("complete",result.reason)
        assertEquals(1920,result.info!!.width)
        assertEquals((ftyp.size+media.size).toLong(),requests.first())
        assertTrue(requests.any{it>720000})
        assertTrue(requests.size<m.MAX_RANGES)
    }
    @Test fun malformedBoxOverflowNonContainerAndProtectedTracksHaveDistinctReasons() {
        val ftyp=box("ftyp","isom".toByteArray())
        val overflow=ByteBuffer.allocate(16).putInt(1).put("moov".toByteArray()).putLong(-1).array()
        assertEquals("mp4_box_overflow",sparseFile(ftyp+overflow).first.reason)
        assertEquals("mp4_box_size",sparseFile(ftyp+ByteBuffer.allocate(8).putInt(99).put("moov".toByteArray()).array()).first.reason)
        assertEquals("mp4_protected",sparseFile(ftyp+bigMovie(true)).first.reason)
        assertNull(sparseFile("#EXTM3U\n#EXTINF:12".toByteArray()).first.info)
        assertNull(sparseFile("<html>not video</html>".toByteArray()).first.info)
        assertEquals("mp4_no_moov",sparseFile(ftyp+box("mdat",ByteArray(16))).first.reason)
    }
    @Test fun sparseBudgetAndRangeRequestLimitAreBounded() {
        val ftyp=box("ftyp","isom".toByteArray())
        val file=ftyp+(1..9).fold(ByteArray(0)){a,_->a+box("free",ByteArray(300000))}+moov()
        val (result,requests)=sparseFile(file)
        assertEquals("mp4_sparse_budget",result.reason)
        assertEquals(m.MAX_RANGES-1,requests.size)
        val target=m.target("https://cdn.example/fixture")!!
        assertTrue(m.requestBytes(target,1000,m.SPARSE_LIMIT).toString(Charsets.US_ASCII).contains("Range: bytes=1000-33767"))
        val headers=mapOf("content-range" to "bytes 1000-33767/900000","content-length" to "32768")
        assertEquals(m.SPARSE_LIMIT to 900000L,m.validatedRange(206,headers,1000,m.SPARSE_LIMIT))
        assertNull(m.validatedRange(206,headers,1000,m.SPARSE_LIMIT-1))
    }
}
