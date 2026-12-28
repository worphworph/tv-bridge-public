package com.phlox.tvwebbrowser.activity.main

import android.content.Context
import android.net.ConnectivityManager
import android.net.DnsResolver
import android.net.Network
import android.os.Build
import android.os.CancellationSignal
import android.security.NetworkSecurityPolicy
import com.phlox.tvwebbrowser.net.AppProxy
import com.phlox.tvwebbrowser.webengine.BridgeVideoMetadata
import com.phlox.tvwebbrowser.webengine.PageVideo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.URI
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.SNIHostName
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume

/** Only bounded MP4 metadata ranges from the exact already detected public HTTP file. */
object BridgeNativeMetadata {
    const val LIMIT = 256 * 1024
    private const val TIMEOUT = 8500L
    const val MAX_REDIRECTS = 3
    const val MAX_RANGES = 6
    const val SPARSE_LIMIT = 32 * 1024
    const val MAX_REQUESTS = MAX_RANGES + MAX_REDIRECTS
    const val MAX_HEADER_BYTES = 64 * 1024
    const val MAX_HEADER_LINE = 16 * 1024
    const val MAX_LOCATION = 8192
    data class Target(val host: String, val path: String, val uri: URI) {
        val secure get() = uri.scheme == "https"
        val port get() = if(secure)443 else 80
    }
    data class Range(val bytes: ByteArray, val offset: Long, val total: Long)
    data class Info(val width: Int, val height: Int, val duration: Double?)
    data class Outcome(val reason: String, val info: Info?, val bytes: Int, val requests: Int)
    private class Refused(val reason: String) : Exception(reason)
    private fun refuse(reason: String): Nothing = throw Refused(reason)

    fun target(url: String): Target? = runCatching {
        val u = URI(url)
        val host = u.host?.lowercase(Locale.ROOT) ?: return null
        if (u.scheme !in setOf("http","https") || u.userInfo != null || u.fragment != null ||
            (u.port != -1 && u.port != (if(u.scheme=="https")443 else 80)) || !host.contains('.') || host.length > 253 ||
            host.endsWith(".local") || host.endsWith(".localhost") || host.endsWith(".internal") ||
            host.endsWith(".home.arpa") || !host.matches(Regex("[a-z0-9.-]+"))) return null
        val path = u.rawPath.orEmpty().ifEmpty { "/" } + (u.rawQuery?.let { "?"+it } ?: "")
        if (path.length > 8192 || !path.startsWith('/') || path.any { it.code !in 33..126 }) return null
        Target(host,path,u)
    }.getOrNull()
    fun publicIpv4(address: InetAddress): Boolean {
        if (address !is Inet4Address) return false
        val b=address.address.map { it.toInt() and 255 }
        val a=b[0]; val c=b[1]; val d=b[2]
        return a in 1..223 && a != 10 && a != 127 &&
            !(a==100 && c in 64..127) && !(a==169 && c==254) &&
            !(a==172 && c in 16..31) && !(a==192 && (c==168 || c==0 || c==88 && d==99)) &&
            !(a==198 && (c in 18..19 || c==51 && d==100)) && !(a==203 && c==0 && d==113)
    }
    fun validatedRange(status: Int, headers: Map<String,String>, start: Long, requested:Int=LIMIT): Pair<Int,Long>? {
        if(requested !in 1..LIMIT || status!=206 || headers["transfer-encoding"]!=null ||
            headers["content-encoding"]?.lowercase(Locale.ROOT)?.let { it!="identity" }==true) return null
        val m=Regex("bytes (\\d+)-(\\d+)/(\\d+)",RegexOption.IGNORE_CASE).matchEntire(headers["content-range"] ?: return null) ?: return null
        val off=m.groupValues[1].toLongOrNull() ?: return null
        val end=m.groupValues[2].toLongOrNull() ?: return null
        val total=m.groupValues[3].toLongOrNull() ?: return null
        if (off!=start || off<0 || end<off || end>=total || end-off>=requested ||
            (off==0L && end==total-1)) return null
        val length=(end-off+1).toInt()
        if(headers["content-length"]?.toLongOrNull()!=length.toLong()) return null
        return length to total
    }

    fun requestBytes(target:Target,start:Long,requested:Int=LIMIT):ByteArray {
        require(requested in 1..LIMIT && start>=0 && start<=Long.MAX_VALUE-requested)
        return ("GET "+target.path+" HTTP/1.1\r\nHost: "+target.host+"\r\nRange: bytes="+start+"-"+(start+requested-1)+"\r\nAccept-Encoding: identity\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII)
    }

    data class ResponseHead(val status:Int,val headers:Map<String,String>)
    /**
     * Parse only the bounded HTTP/1 header section. Ignore unrelated values
     * (including Set-Cookie), retain only required range/redirect fields,
     * and emit fixed diagnostic tokens, never actual header text.
     */
    fun readHead(input:InputStream,beforeRead:()->Unit={}):ResponseHead {
        var total=0
        fun line():String {
            val out=ByteArrayOutputStream()
            while(true){
                if(total%256==0)beforeRead()
                val c=input.read()
                if(c<0)refuse("header_eof")
                if(++total>MAX_HEADER_BYTES)refuse("header_total_limit")
                if(c==10)break
                if(out.size()>=MAX_HEADER_LINE)refuse("header_line_limit")
                out.write(c)
            }
            val value=out.toString("ISO-8859-1")
            if(!value.endsWith("\r"))refuse("header_crlf")
            val text=value.dropLast(1)
            if(text.any{(it.code<32 && it.code!=9) || it.code==127})refuse("header_control")
            return text
        }
        val status=Regex("HTTP/1\\.[01] (\\d{3})(?: .*)?").matchEntire(line())
            ?.groupValues?.get(1)?.toInt()?:refuse("http_status")
        val headers=HashMap<String,String>()
        val retained=setOf("location","content-range","content-length","content-encoding","transfer-encoding")
        fun length(value:String):String {
            val parts=value.split(',').map{it.trim()}
            if(parts.isEmpty() || parts.any{!it.matches(Regex("[0-9]+"))})refuse("header_invalid_length")
            val parsed=parts.map{it.toLongOrNull()?:refuse("header_invalid_length")}
            if(parsed.any{it!=parsed.first()})refuse("header_conflicting_length")
            return parsed.first().toString()
        }
        while(true){
            val text=line()
            if(text.isEmpty())break
            val colon=text.indexOf(':')
            if(colon<=0)refuse("header_name")
            val name=text.substring(0,colon)
            if(name.any{it !in 'a'..'z' && it !in 'A'..'Z' && it !in '0'..'9' && it !in "!#$%&'*+-.^_`|~"})
                refuse("header_name")
            val key=name.lowercase(Locale.ROOT)
            if(key !in retained)continue
            val value=text.substring(colon+1).trim(' ','\t')
            if(key=="content-length"){
                val normal=length(value)
                val previous=headers[key]
                if(previous!=null && previous!=normal)refuse("header_conflicting_length")
                headers[key]=normal
            }else{
                if(key=="location" && value.length>MAX_LOCATION)refuse("header_location_limit")
                if(headers.put(key,value)!=null)refuse(when(key){
                    "location" -> "header_duplicate_location"
                    "content-range" -> "header_duplicate_range"
                    "content-encoding" -> "header_duplicate_encoding"
                    else -> "header_duplicate_transfer"
                })
            }
        }
        return ResponseHead(status,headers)
    }

    private data class Box(val type:Int,val start:Long,val data:Long,val end:Long)
    private fun int(b:ByteArray,p:Int)=((b[p].toInt() and 255) shl 24) or ((b[p+1].toInt() and 255) shl 16) or ((b[p+2].toInt() and 255) shl 8) or (b[p+3].toInt() and 255)
    private fun u32(b:ByteArray,p:Int)=int(b,p).toLong() and 0xffffffffL
    private fun u64(b:ByteArray,p:Int):Long? {
        val hi=u32(b,p);val lo=u32(b,p+4)
        if(hi>0x7fffffffL)return null
        return (hi shl 32) or lo
    }
    private fun code(s:String):Int=s.fold(0){a,c -> (a shl 8) or c.code}
    data class ParseResult(val reason:String,val info:Info?)
    private class ParseRefused(val reason:String):Exception(reason)
    private fun bad(reason:String):Nothing=throw ParseRefused(reason)
    /** Sparse ISO BMFF walker: read headers and fixed fields only; skip sample tables by declared size. */
    private class Sparse(first:Range,private val next:(Long)->Range?) {
        private val total=first.total
        private val windows=ArrayList<Range>().apply{add(first)}
        private var visited=0
        init{
            if(first.offset!=0L || total<=0L || first.bytes.isEmpty() || first.bytes.size>LIMIT || first.bytes.size.toLong()>total)
                bad("mp4_first_range")
        }
        private fun read(at:Long,n:Int):ByteArray {
            if(n<=0 || at<0 || at>total-n)bad("mp4_bounds")
            var w=windows.firstOrNull{at>=it.offset && at-it.offset<=it.bytes.size-n}
            if(w==null){
                if(windows.size>=MAX_RANGES)bad("mp4_sparse_budget")
                val r=next(at)?:bad("mp4_sparse_unavailable")
                if(r.offset!=at || r.total!=total || r.bytes.size>LIMIT || r.bytes.size.toLong()>total-at || r.bytes.size<n)
                    bad("mp4_sparse_range")
                windows.add(r);w=r
            }
            val i=(at-w.offset).toInt()
            return w.bytes.copyOfRange(i,i+n)
        }
        private fun box(at:Long,parentEnd:Long):Box {
            if(++visited>4096)bad("mp4_box_budget")
            if(at<0 || parentEnd>total || at>parentEnd-8)bad("mp4_box_header")
            val h=read(at,8)
            var size=u32(h,0)
            val type=int(h,4)
            var header=8L
            if(size==1L){
                if(at>parentEnd-16)bad("mp4_box_header")
                size=u64(read(at+8,8),0)?:bad("mp4_box_overflow")
                header=16L
            }
            if(size==0L)size=parentEnd-at
            if(size<header || size>parentEnd-at)bad("mp4_box_size")
            return Box(type,at,at+header,at+size)
        }
        private fun children(parent:Box,each:(Box)->Unit){
            var p=parent.data
            while(p<parent.end){
                val b=box(p,parent.end)
                if(b.type==code("pssh"))bad("mp4_protected")
                each(b);p=b.end
            }
        }
        private fun duration(m:Box):Double?{
            if(m.end-m.data<20)return null
            val v=read(m.data,1)[0].toInt() and 255
            val size=if(v==1)12 else 8
            val p=if(v==1)20 else 12
            if(v !in 0..1 || m.end-m.data<p+size)return null
            val bytes=read(m.data+p,size)
            val scale=u32(bytes,0)
            val value=if(v==1)u64(bytes,4)?:return null else u32(bytes,4)
            if(scale==0L || value==0xffffffffL)return null
            return (value.toDouble()/scale).takeIf{it.isFinite() && it>0 && it<=604800}
        }
        private fun inspectDescriptions(stsd:Box){
            if(stsd.end-stsd.data<8)bad("mp4_sample_description")
            val count=u32(read(stsd.data+4,4),0)
            if(count>1024)bad("mp4_box_budget")
            var p=stsd.data+8
            repeat(count.toInt()){
                val b=box(p,stsd.end)
                if(b.type in setOf(code("encv"),code("enca"),code("encs"),code("enct"),code("drmi"),code("drms")))bad("mp4_protected")
                p=b.end
            }
            if(p!=stsd.end)bad("mp4_sample_description")
        }
        private fun inspectMedia(mdia:Box):Boolean {
            var video=false
            children(mdia){m ->
                when(m.type){
                    code("hdlr")->{
                        if(m.end-m.data>=12)video=int(read(m.data+8,4),0)==code("vide")
                    }
                    code("minf")->children(m){m2->
                        if(m2.type==code("stbl"))children(m2){m3->
                            if(m3.type==code("stsd"))inspectDescriptions(m3)
                        }
                    }
                }
            }
            return video
        }
        private fun track(t:Box):Pair<Int,Int>?{
            var h:Box?=null
            var video=false
            children(t){c->
                when(c.type){
                    code("tkhd")->h=c
                    code("mdia")->video=inspectMedia(c)
                }
            }
            val th=h?:return null
            if(!video || th.end-th.data<12)return null
            val dim=read(th.end-8,8)
            val w=(u32(dim,0)/65536.0+.5).toInt()
            val height=(u32(dim,4)/65536.0+.5).toInt()
            return if(w in 1..16384 && height in 1..16384)w to height else null
        }
        private fun movie(m:Box):Info{
            var time:Double?=null
            var best:Pair<Int,Int>?=null
            children(m){c->
                when(c.type){
                    code("mvhd")->time=duration(c)
                    code("trak")->track(c)?.let{candidate->
                        val before=best
                        if(before==null || candidate.first.toLong()*candidate.second>before.first.toLong()*before.second)
                            best=candidate
                    }
                }
            }
            val dim=best?:bad("mp4_no_video_dimensions")
            return Info(dim.first,dim.second,time)
        }
        fun parse():Info {
            var p=0L
            var ftyp=false
            while(p<total){
                val b=box(p,total)
                if(b.type==code("pssh"))bad("mp4_protected")
                if(b.type==code("ftyp")){
                    if(b.end-b.data<4)bad("mp4_ftyp")
                    ftyp=true
                }
                if(!ftyp && b.type !in listOf(code("free"),code("skip"),code("wide")))bad("mp4_not_container")
                if(b.type==code("moov"))return movie(b)
                p=b.end
            }
            bad("mp4_no_moov")
        }
    }
    fun parseDetailed(first:Range,readNext:(Long)->Range?):ParseResult =
        try{ParseResult("complete",Sparse(first,readNext).parse())}
        catch(e:ParseRefused){ParseResult(e.reason,null)}
    fun parse(first:Range,readSecond:(Long)->Range?):Info?=parseDetailed(first,readSecond).info
    fun redirected(current:Target,location:String):Target? = runCatching {
        if(location.length>MAX_LOCATION || location.any{it.code !in 33..126})return null
        val resolved=if(location.startsWith('?')) current.uri.scheme+"://"+current.uri.rawAuthority+
            current.uri.rawPath.orEmpty().ifEmpty{"/"}+location else current.uri.resolve(URI(location)).toString()
        val next=target(resolved)?:return null
        if(current.secure && !next.secure)return null
        next
    }.getOrNull()
    fun followable(status:Int)=status in setOf(301,302,303,307,308)
    class RedirectTracker {
        private var hops=0
        private val visited=HashSet<URI>()
        fun begin(at:Target){visited.clear();visited.add(at.uri.normalize())}
        fun accept(next:Target):String? {
            if(hops>=MAX_REDIRECTS)return "redirect_limit"
            if(!visited.add(next.uri.normalize()))return "redirect_loop"
            hops++
            return null
        }
    }
    fun remainingMs(cancelled:Boolean,deadlineNanos:Long,nowNanos:Long):Int? {
        if(cancelled)return null
        val left=(deadlineNanos-nowNanos)/1_000_000
        if(left<=0)return null
        return minOf(left,2000).toInt().coerceAtLeast(1)
    }
    sealed interface Reply {
        data class Data(val range:Range):Reply
        data class Redirect(val location:String):Reply
    }
    class RedirectFlow(initial:Target) {
        private var current=initial
        private val tracker=RedirectTracker()
        private var ranges=0
        fun range(start:Long,request:(Target,Long)->Reply):Range {
            if(ranges++>=MAX_RANGES || start<0 || start>Long.MAX_VALUE-LIMIT)refuse("budget")
            tracker.begin(current)
            while(true){
                when(val reply=request(current,start)){
                    is Reply.Data -> return reply.range
                    is Reply.Redirect -> {
                        val next=redirected(current,reply.location)?:refuse("redirect_target")
                        tracker.accept(next)?.let(::refuse)
                        current=next
                    }
                }
            }
        }
    }
    private class Session(val manager:ConnectivityManager,val network:Network,initial:Target,
                          val socket:AtomicReference<Socket?>,val deadline:Long,val cancelled:AtomicBoolean,
                          val requests:AtomicInteger,val bytes:AtomicInteger,
                          val dnsSignal:AtomicReference<CancellationSignal?>,val dnsLatch:AtomicReference<CountDownLatch?>){
        private val flow=RedirectFlow(initial)
        private fun remaining():Int =
            remainingMs(cancelled.get(),deadline,System.nanoTime()) ?: refuse(if(cancelled.get())"cancelled" else "timeout")
        private fun resolve(target:Target):InetAddress{
            remaining()
            if(manager.activeNetwork!=network)refuse("network_changed")
            if(!target.secure && !NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted(target.host))refuse("cleartext_blocked")
            if(AppProxy.current!=null || runCatching{ProxySelector.getDefault()?.select(target.uri)?.any{it.type()!=Proxy.Type.DIRECT}==true}.getOrDefault(true))refuse("proxy")
            // Validate every DNS answer and pin the actual socket connect to one public address.
            val signal=CancellationSignal();val latch=CountDownLatch(1)
            val addresses=AtomicReference<List<InetAddress>>(emptyList())
            dnsSignal.set(signal);dnsLatch.set(latch)
            try{
                remaining()
                DnsResolver.getInstance().query(network,target.host,DnsResolver.TYPE_A,DnsResolver.FLAG_NO_RETRY,
                    Executor{it.run()},signal,object:DnsResolver.Callback<List<InetAddress>>{
                        override fun onAnswer(answer:List<InetAddress>,rcode:Int){
                            if(rcode==0)addresses.set(answer);latch.countDown()
                        }
                        override fun onError(error:DnsResolver.DnsException){latch.countDown()}
                    })
                if(!latch.await(remaining().toLong(),TimeUnit.MILLISECONDS))refuse("dns_timeout")
                remaining()
                val result=addresses.get()
                if(result.isEmpty() || result.any{!publicIpv4(it)})refuse("address_rejected")
                if(manager.activeNetwork!=network)refuse("network_changed")
                return result.first()
            }finally{
                dnsSignal.compareAndSet(signal,null);dnsLatch.compareAndSet(latch,null)
                runCatching{signal.cancel()}
            }
        }
        fun range(start:Long,requested:Int=LIMIT):Range = flow.range(start){target,offset ->
            if(requests.get()>=MAX_REQUESTS)refuse("budget")
            val address=resolve(target)
            request(target,address,offset,requested)
        }
        private fun request(target:Target,address:InetAddress,start:Long,requested:Int):Reply {
            remaining();requests.incrementAndGet()
            val raw=network.socketFactory.createSocket()
            var sock:Socket=raw
            socket.set(raw)
            try{
                remaining()
                raw.connect(InetSocketAddress(address,target.port),remaining())
                raw.soTimeout=remaining()
                if(target.secure){
                    // Platform trust, hostname verification, and SNI on the pinned connection.
                    // No trust-manager override and no unverified fallback.
                    val tls=(SSLSocketFactory.getDefault() as SSLSocketFactory)
                        .createSocket(raw,target.host,target.port,true) as SSLSocket
                    sock=tls;socket.set(tls)
                    tls.useClientMode=true
                    val params=tls.sslParameters
                    params.endpointIdentificationAlgorithm="HTTPS"
                    if(!target.host.matches(Regex("[0-9.]+")))params.serverNames=listOf(SNIHostName(target.host))
                    tls.sslParameters=params
                    tls.soTimeout=remaining();tls.startHandshake()
                }
                sock.getOutputStream().apply{write(requestBytes(target,start,requested));flush()}
                val input=BufferedInputStream(sock.getInputStream())
                val head=readHead(input){sock.soTimeout=remaining()}
                val status=head.status
                val headers=head.headers
                if(followable(status))return Reply.Redirect(headers["location"]?:refuse("redirect_location"))
                if(status in 300..399)refuse("redirect_status")
                if(status!=206)refuse("range_refused")
                val (length,total)=validatedRange(status,headers,start,requested)?:refuse("range_unverified")
                val data=ByteArray(length);var n=0
                while(n<length){
                    sock.soTimeout=remaining()
                    val got=input.read(data,n,length-n)
                    if(got<=0)refuse("range_truncated")
                    n+=got;bytes.addAndGet(got)
                }
                return Reply.Data(Range(data,start,total))
            }catch(e:javax.net.ssl.SSLException){refuse("tls_denied")}
            finally{socket.compareAndSet(sock,null);runCatching{sock.close()};runCatching{raw.close()}}
        }
    }
    private suspend fun read(manager:ConnectivityManager,network:Network,target:Target,deadline:Long,requests:AtomicInteger,bytes:AtomicInteger):Outcome=
        suspendCancellableCoroutine { done ->
            val socket=AtomicReference<Socket?>()
            val dnsSignal=AtomicReference<CancellationSignal?>()
            val dnsLatch=AtomicReference<CountDownLatch?>()
            val cancelled=AtomicBoolean(false)
            done.invokeOnCancellation {
                cancelled.set(true)
                runCatching{dnsSignal.getAndSet(null)?.cancel()}
                dnsLatch.getAndSet(null)?.countDown()
                runCatching{socket.getAndSet(null)?.close()}
            }
            Dispatchers.IO.dispatch(EmptyCoroutineContext,Runnable{
                val session=Session(manager,network,target,socket,deadline,cancelled,requests,bytes,dnsSignal,dnsLatch)
                if(!done.isActive)return@Runnable
                val result=try{
                    val first=session.range(0);val parsed=parseDetailed(first){ offset -> if(!done.isActive)null else session.range(offset,SPARSE_LIMIT) }
                    Outcome(parsed.reason,parsed.info,bytes.get(),requests.get())
                }catch(e:Refused){Outcome(e.reason,null,bytes.get(),requests.get())}
                 catch(_:Exception){Outcome("io",null,bytes.get(),requests.get())}
                if(done.isActive)done.resume(result)
            })
        }
    suspend fun probe(context:Context,video:PageVideo):Outcome{
        val target=target(video.url)?:return Outcome("source_ineligible",null,0,0)
        if(target.secure || video.kind!=PageVideo.Kind.FILE || video.bridgeDrawerVideo!=true ||
            video.bridgeMetadata?.status!="skip_mixed_content")return Outcome("source_ineligible",null,0,0)
        if(Build.VERSION.SDK_INT<29)return Outcome("dns_unsupported",null,0,0)
        if(!NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted(target.host))return Outcome("cleartext_blocked",null,0,0)
        if(AppProxy.current!=null || runCatching{ProxySelector.getDefault()?.select(target.uri)?.any{it.type()!=Proxy.Type.DIRECT}==true}.getOrDefault(true))
            return Outcome("proxy",null,0,0)
        val manager=context.getSystemService(ConnectivityManager::class.java)?:return Outcome("network",null,0,0)
        val network=manager.activeNetwork?:return Outcome("network",null,0,0)
        val deadline=System.nanoTime()+TIMEOUT*1_000_000
        val requests=AtomicInteger(0);val bytes=AtomicInteger(0)
        return withTimeoutOrNull(TIMEOUT){
            read(manager,network,target,deadline,requests,bytes)
        }?:Outcome("timeout",null,bytes.get(),requests.get())
    }
}
