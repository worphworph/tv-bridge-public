package com.phlox.tvwebbrowser.activity.main

import android.util.Base64
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.security.MessageDigest
import java.util.UUID

/**
 * Only a bounded, well-formed XHTML fragment is accepted. No caller JavaScript,
 * remote styles, arbitrary images, links, forms, frames or privileged origin.
 * The generated page is an ordinary opaque-origin Gecko tab.
 */
internal object BridgeGeneratedPage {
    const val PREFIX="data:text/html;charset=utf-8;tvbridge=1;base64,"
    private const val MAX_BYTES=8192
    private val tags=setOf("section","div","span","p","h1","h2","h3","h4","strong","b","em","i","u",
        "ul","ol","li","table","thead","tbody","tfoot","tr","th","td","caption","br","hr","details","summary","code","pre","audio")
    private val voids=setOf("br","hr")
    private fun escape(s:String)=s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;")
    fun isPage(url:String?)=url?.startsWith(PREFIX)==true
    // Local-only reading of our bounded opaque HTML. Never expose text via remote page commands.
    fun localReaderText(url: String): String {
        require(isPage(url) && !com.phlox.tvwebbrowser.BridgeGeneratedPreview.isUrl(url) && url.length <= 66000) { "generated_markup_invalid" }
        val bytes = Base64.decode(url.removePrefix(PREFIX), Base64.DEFAULT)
        require(bytes.size <= 49152) { "generated_output_limit" }
        val html = String(bytes, Charsets.UTF_8)
        val body = html.substringAfter("<body>", "").substringBefore("<script")
            .substringBefore("</body>")
        require(body.isNotBlank()) { "no_readable_text" }
        val text = android.text.Html.fromHtml(body, android.text.Html.FROM_HTML_MODE_LEGACY)
            .toString().trim()
        require(text.isNotBlank() && text.length <= 60000) { "no_readable_text" }
        return text
    }
    fun publicUrl(url:String):String {
        if(!isPage(url))return url.take(2048)
        val hash=MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
            .take(12).joinToString(""){"%02x".format(it.toInt() and 255)}
        return "about:blank#tvbridge-"+hash
    }
    private fun validAudio(src:String):Boolean{
        val start="https://docs.cloud.google.com/static/text-to-speech/docs/audio/"
        if(!src.startsWith(start)||!src.endsWith(".wav"))return false
        return BridgeChirp.isVoice(src.removePrefix(start).removeSuffix(".wav"))
    }
    fun render(title:String,fragment:String):String{
        require(title.isNotBlank() && title.length<=120 && title.none{it.code<32||it.code==127}){"generated_title_invalid"}
        require(fragment.isNotBlank() && fragment.toByteArray(Charsets.UTF_8).size<=MAX_BYTES &&
            !fragment.contains("<!")&&!fragment.contains("<?")){"generated_markup_invalid"}
        val parser=Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false)
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES,false)
        parser.setInput(StringReader("<tvb-root>"+fragment+"</tvb-root>"))
        val body=StringBuilder()
        var nodes=0
        var audioDepth=-1
        var audioCount=0
        while(true){
            when(parser.next()){
                XmlPullParser.END_DOCUMENT->break
                XmlPullParser.START_TAG->{
                    val name=parser.name
                    if(parser.depth==1){require(name=="tvb-root");continue}
                    require(++nodes<=500 && parser.depth<=16 && name in tags && audioDepth<0){"generated_markup_invalid"}
                    if(name=="audio"){
                        require(++audioCount<=30){"generated_media_limit"}
                        val src=parser.getAttributeValue(null,"src")?:error("generated_audio_missing")
                        require(validAudio(src)){"generated_audio_origin"}
                        for(i in 0 until parser.attributeCount){
                            require(parser.getAttributeName(i) in setOf("src","controls","preload")){"generated_attribute_invalid"}
                        }
                        body.append("<div class=\"sample\"><button type=\"button\">Odtwórz</button><audio controls preload=\"none\" src=\"")
                            .append(escape(src)).append("\"></audio></div>")
                        audioDepth=parser.depth
                    }else{
                        require(parser.attributeCount==0){"generated_attribute_invalid"}
                        body.append('<').append(name).append('>')
                    }
                }
                XmlPullParser.TEXT->{
                    require(audioDepth<0||parser.text.orEmpty().isBlank()){"generated_markup_invalid"}
                    if(audioDepth<0)body.append(escape(parser.text.orEmpty()))
                }
                XmlPullParser.END_TAG->{
                    if(parser.depth==1)continue
                    val name=parser.name
                    if(name=="audio"){require(audioDepth==parser.depth);audioDepth=-1}
                    else if(name !in voids)body.append("</").append(name).append('>')
                }
                else->error("generated_markup_invalid")
            }
        }
        require(nodes>0||body.toString().isNotBlank())
        val nonce=UUID.randomUUID().toString().replace("-","")
        // Only this constant, locally authored script is allowed by the CSP.
        val script="""document.querySelectorAll('.sample button').forEach(b=>b.addEventListener('click',()=>{const a=b.nextElementSibling;if(a.paused){document.querySelectorAll('audio').forEach(x=>{if(x!==a)x.pause()});a.play().catch(()=>{});}else a.pause();}));document.addEventListener('play',e=>{if(e.target.tagName==='AUDIO')document.querySelectorAll('audio').forEach(a=>{if(a!==e.target)a.pause()})},true);"""
        val html="<!doctype html><html lang=\"pl\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"+
            "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; style-src 'unsafe-inline'; script-src 'nonce-"+nonce+
            "'; media-src https://docs.cloud.google.com/static/text-to-speech/docs/audio/; base-uri 'none'; form-action 'none'; connect-src 'none'; object-src 'none'\">"+
            "<meta name=\"referrer\" content=\"no-referrer\"><title>"+escape(title)+"</title>"+
            "<style>*{box-sizing:border-box}body{margin:28px auto;padding:0 28px;max-width:1200px;background:#151923;color:#f5f6fa;font:22px system-ui,sans-serif;line-height:1.5}h1,h2,h3{line-height:1.2}h1{font-size:34px}h2{font-size:28px}table{width:100%;border-collapse:collapse}th,td{padding:10px;border-bottom:1px solid #536078;text-align:left}th{background:#29354b}section{margin:18px 0}.sample{display:flex;gap:16px;align-items:center;margin:8px 0 16px}button{font:inherit;padding:12px 20px;background:#344968;color:white;border:2px solid #7183a4;border-radius:10px}audio{max-width:65%}button:focus,summary:focus,audio:focus{outline:4px solid #91dcff;outline-offset:3px}pre{white-space:pre-wrap;overflow-wrap:anywhere}summary{cursor:pointer}hr{border:0;border-top:1px solid #536078}</style></head><body>"+
            body.toString()+"<script nonce=\""+nonce+"\">"+script+"</script></body></html>"
        require(html.toByteArray(Charsets.UTF_8).size<=49152){"generated_output_limit"}
        return PREFIX+Base64.encodeToString(html.toByteArray(Charsets.UTF_8),Base64.NO_WRAP)
    }
}
