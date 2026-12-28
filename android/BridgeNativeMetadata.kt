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
import java.io.EOFException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.URI
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume

/** Only bounded MP4 metadata ranges from the exact already detected public HTTP file. */
object BridgeNativeMetadata {
    const val LIMIT = 256 * 1024
    private const val TIMEOUT = 6500L
    data class Target(val host: String, val path: String, val uri: URI)
    data class Range(val bytes: ByteArray, val offset: Long, val total: Long)
    data class Info(val width: Int, val height: Int, val duration: Double?)
    data class Outcome(val reason: String, val info: Info?, val bytes: Int, val requests: Int)
    private class Refused(val reason: String) : Exception()
    private fun refuse(reason: String): Nothing = throw Refused(reason)

    fun target(url: String): Target? = runCatching {
        val u = URI(url)
        val host = u.host?.lowercase(Locale.ROOT) ?: return null
        if (u.scheme != "http" || u.userInfo != null || u.fragment != null ||
            (u.port != -1 && u.port != 80) || !host.contains('.') || host.length > 253 ||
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
    fun validatedRange(status: Int, headers: Map<String,String>, start: Long): Pair<Int,Long>? {
        if(status!=206 || headers["transfer-encoding"]!=null ||
            headers["content-encoding"]?.lowercase(Locale.ROOT)?.let { it!="identity" }==true) return null
        val m=Regex("bytes (\\d+)-(\\d+)/(\\d+)",RegexOption.IGNORE_CASE).matchEntire(headers["content-range"] ?: return null) ?: return null
        val off=m.groupValues[1].toLongOrNull() ?: return null
        val end=m.groupValues[2].toLongOrNull() ?: return null
        val total=m.groupValues[3].toLongOrNull() ?: return null
        if (off!=start || off<0 || end<off || end>=total || end-off>=LIMIT ||
            (off==0L && end==total-1)) return null
        val length=(end-off+1).toInt()
        if(headers["content-length"]?.toLongOrNull()!=length.toLong()) return null
        return length to total
    }

    private data class Box(val type: Int,val start: Int,val data: Int,val end: Long)
    private fun int(b:ByteArray,p:Int)=((b[p].toInt() and 255) shl 24) or ((b[p+1].toInt() and 255) shl 16) or ((b[p+2].toInt() and 255) shl 8) or (b[p+3].toInt() and 255)
    private fun u32(b:ByteArray,p:Int)=int(b,p).toLong() and 0xffffffffL
    private fun u64(b:ByteArray,p:Int):Long? {
        val hi=u32(b,p);val lo=u32(b,p+4)
        if(hi>0x7fffffffL)return null
        return (hi shl 32) or lo
    }
    private fun code(s:String):Int=s.fold(0){a,c -> (a shl 8) or c.code}
    private fun box(b:ByteArray,p:Int,limit:Int):Box? {
        if(p<0 || limit-p<8)return null
        val type=int(b,p+4)
        var size=u32(b,p);var head=8
        if(size==1L){if(limit-p<16)return null;size=u64(b,p+8)?:return null;head=16}
        if(size==0L || size<head || size>Long.MAX_VALUE-p)return null
        return Box(type,p,p+head,p.toLong()+size)
    }
    private fun children(b:ByteArray,start:Int,end:Int):List<Box>? {
        val out=ArrayList<Box>();var p=start
        while(p<end && out.size<1024){
            val item=box(b,p,end)?:return null
            if(item.end>end)return null
            out.add(item);p=item.end.toInt()
        }
        return out.takeIf{p==end}
    }
    private fun duration(b:ByteArray,m:Box?):Double? {
        if(m==null || m.end-m.data<4)return null
        val v=b[m.data].toInt() and 255
        val p=m.data+if(v==1)20 else 12
        if(v !in 0..1 || p.toLong()+(if(v==1)12 else 8)>m.end)return null
        val scale=u32(b,p)
        val value=if(v==1)u64(b,p+4)?:return null else u32(b,p+4)
        if(scale==0L || value==0xffffffffL)return null
        return (value.toDouble()/scale).takeIf{it.isFinite() && it>0 && it<=604800}
    }
    private fun moov(b:ByteArray,m:Box):Info? {
        if(m.end>b.size)return null
        // Do not inspect DRM metadata or media samples; refuse encrypted tracks.
        val encrypted=setOf(code("pssh"),code("encv"),code("enca"))
        for(p in m.data..(m.end.toInt()-4)){
            if(int(b,p) in encrypted)return null
        }
        val items=children(b,m.data,m.end.toInt())?:return null
        val time=duration(b,items.firstOrNull{it.type==code("mvhd")})
        var best:Info?=null
        for(track in items.filter{it.type==code("trak")}) {
            val t=children(b,track.data,track.end.toInt())?:continue
            val md=t.firstOrNull{it.type==code("mdia")}?:continue
            val th=t.firstOrNull{it.type==code("tkhd")}?:continue
            val handler=children(b,md.data,md.end.toInt())?.firstOrNull{it.type==code("hdlr")}?:continue
            if(handler.end-handler.data<12 || int(b,handler.data+8)!=code("vide") || th.end-th.data<12)continue
            val w=(u32(b,th.end.toInt()-8)/65536.0+.5).toInt()
            val h=(u32(b,th.end.toInt()-4)/65536.0+.5).toInt()
            if(w in 1..16384 && h in 1..16384 && (best==null || w.toLong()*h>best.width.toLong()*best.height))best=Info(w,h,time)
        }
        return best
    }
    fun parse(first:Range, readSecond:(Long)->Range?):Info? {
        if(first.offset!=0L || first.bytes.size>LIMIT)return null
        val b=first.bytes;var p=0;var seenFtyp=false
        repeat(256){
            val m=box(b,p,b.size)?:return null
            if(m.type==code("ftyp"))seenFtyp=true
            if(!seenFtyp && m.type !in listOf(code("free"),code("skip"),code("wide")))return null
            if(m.type==code("moov") && m.end<=b.size)return moov(b,m)
            if(m.end>b.size){
                if(!seenFtyp || m.end>first.total || (m.end==first.total && m.type!=code("moov")))return null
                val at=if(m.type==code("moov"))p.toLong() else m.end
                if(at<=0 || at>=first.total)return null
                val second=readSecond(at)?:return null
                if(second.offset!=at || second.total!=first.total || second.bytes.size>LIMIT)return null
                val n=box(second.bytes,0,second.bytes.size)?:return null
                return if(n.type==code("moov") && n.end<=second.bytes.size)moov(second.bytes,n) else null
            }
            p=m.end.toInt()
        }
        return null
    }
    private suspend fun resolve(network:Network,host:String):List<InetAddress> = suspendCancellableCoroutine { done ->
        val signal=CancellationSignal()
        done.invokeOnCancellation { signal.cancel() }
        DnsResolver.getInstance().query(network,host,DnsResolver.TYPE_A,DnsResolver.FLAG_NO_RETRY,
            Executor { it.run() },signal,object:DnsResolver.Callback<List<InetAddress>>{
                override fun onAnswer(answer:List<InetAddress>,rcode:Int){if(done.isActive)done.resume(if(rcode==0)answer else emptyList())}
                override fun onError(error:DnsResolver.DnsException){if(done.isActive)done.resume(emptyList())}
            })
    }
    fun remainingMs(cancelled:Boolean,deadlineNanos:Long,nowNanos:Long):Int? {
        if(cancelled)return null
        val left=(deadlineNanos-nowNanos)/1_000_000
        if(left<=0)return null
        return minOf(left,2000).toInt().coerceAtLeast(1)
    }
    private class Session(val network:Network,val target:Target,val address:InetAddress,
                          val socket:AtomicReference<Socket?>,val deadline:Long,val cancelled:AtomicBoolean,
                          val requests:AtomicInteger,val bytes:AtomicInteger){
        private fun remaining():Int {
            return remainingMs(cancelled.get(),deadline,System.nanoTime()) ?: refuse(if(cancelled.get())"cancelled" else "timeout")
        }
        fun range(start:Long):Range {
            if(requests.get()>=2 || start<0 || start>Long.MAX_VALUE-LIMIT)refuse("budget")
            remaining()
            requests.incrementAndGet()
            val sock=network.socketFactory.createSocket()
            socket.set(sock)
            try{
                remaining()
                sock.connect(InetSocketAddress(address,80),remaining())
                sock.soTimeout=remaining()
                val request="GET "+target.path+" HTTP/1.1\r\nHost: "+target.host+"\r\nRange: bytes="+start+"-"+(start+LIMIT-1)+"\r\nAccept-Encoding: identity\r\nConnection: close\r\n\r\n"
                sock.getOutputStream().apply{write(request.toByteArray(Charsets.US_ASCII));flush()}
                val input=BufferedInputStream(sock.getInputStream())
                var headerBytes=0
                fun line():String{
                    val out=ByteArrayOutputStream()
                    while(true){
                        sock.soTimeout=remaining()
                        val c=input.read()
                        if(c<0)throw EOFException()
                        if(++headerBytes>16384 || out.size()>4096)refuse("headers")
                        if(c==10)break
                        out.write(c)
                    }
                    val text=out.toString("US-ASCII")
                    if(!text.endsWith("\r"))refuse("headers")
                    return text.dropLast(1)
                }
                val status=Regex("HTTP/1\\.[01] (\\d{3})(?: .*)?").matchEntire(line())?.groupValues?.get(1)?.toInt()?:refuse("http")
                if(status in 300..399)refuse("redirect")
                if(status!=206)refuse("range_refused")
                val headers=HashMap<String,String>()
                while(true){
                    val line=line();if(line.isEmpty())break
                    val colon=line.indexOf(':');if(colon<=0)refuse("headers")
                    val key=line.substring(0,colon).lowercase(Locale.ROOT)
                    val value=line.substring(colon+1).trim()
                    if(key in setOf("content-range","content-length","content-encoding","transfer-encoding")){
                        if(headers.put(key,value)!=null)refuse("headers")
                    }
                }
                val (length,total)=validatedRange(status,headers,start)?:refuse("range_unverified")
                val data=ByteArray(length);var n=0
                while(n<length){
                    sock.soTimeout=remaining()
                    val got=input.read(data,n,length-n)
                    if(got<=0)refuse("range_truncated")
                    n+=got;bytes.addAndGet(got)
                }
                return Range(data,start,total)
            }finally{socket.compareAndSet(sock,null);runCatching{sock.close()}}
        }
    }
    private suspend fun read(network:Network,target:Target,address:InetAddress,deadline:Long,requests:AtomicInteger,bytes:AtomicInteger):Outcome=
        suspendCancellableCoroutine { done ->
            val socket=AtomicReference<Socket?>()
            val cancelled=AtomicBoolean(false)
            done.invokeOnCancellation { cancelled.set(true); runCatching { socket.getAndSet(null)?.close() } }
            Dispatchers.IO.dispatch(EmptyCoroutineContext,Runnable{
                val session=Session(network,target,address,socket,deadline,cancelled,requests,bytes)
                if(!done.isActive)return@Runnable
                val result=try{
                    val first=session.range(0);val info=parse(first){ offset -> if(!done.isActive)null else session.range(offset) }
                    Outcome(if(info!=null)"complete" else "unavailable",info,bytes.get(),requests.get())
                }catch(e:Refused){Outcome(e.reason,null,bytes.get(),requests.get())}
                 catch(_:Exception){Outcome("io",null,bytes.get(),requests.get())}
                if(done.isActive)done.resume(result)
            })
        }
    suspend fun probe(context:Context,video:PageVideo):Outcome{
        val target=target(video.url)?:return Outcome("source_ineligible",null,0,0)
        if(video.kind!=PageVideo.Kind.FILE || video.bridgeDrawerVideo!=true ||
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
            val addresses=resolve(network,target.host)
            if(addresses.isEmpty() || addresses.any{!publicIpv4(it)})Outcome("address_rejected",null,0,0)
            else if(manager.activeNetwork!=network)Outcome("network_changed",null,0,0)
            else read(network,target,addresses.first(),deadline,requests,bytes)
        }?:Outcome("timeout",null,bytes.get(),requests.get())
    }
}
