package com.phlox.tvwebbrowser.browser.adblock

import android.net.Uri
import com.phlox.tvwebbrowser.Config
import com.phlox.tvwebbrowser.activity.main.BridgeAdStats
import com.phlox.tvwebbrowser.activity.main.BridgeAdMeasure as Measure
import com.phlox.tvwebbrowser.adblock.ResourceType
import com.phlox.tvwebbrowser.data.HostConfigRepository
import com.phlox.tvwebbrowser.webengine.EngineAdBlocker
import com.phlox.tvwebbrowser.webengine.PageHidingStyles
import org.json.JSONArray

/** The one shared active filter engine. The renderer only supplies request context. */
class AppEngineAdBlocker(
    private val service: AdBlockService,
    private val hostConfigs: () -> HostConfigRepository,
    private val config: Config,
) : EngineAdBlocker {
    internal interface RequestBackend {
        fun checkTypesOutcome(url: String, source: String, types: Int, method: String): Int
        fun checkOutcome(url: String, source: String, type: String, method: String): Int
        fun explain(url: String, source: String, type: String, method: String): org.json.JSONObject
        fun scriptlet(url: String): String
        fun cosmetic(url: String): org.json.JSONObject
        fun generic(url: String, classes: List<String>, ids: List<String>): org.json.JSONObject
    }
    private var backend: RequestBackend = object : RequestBackend {
        override fun checkTypesOutcome(url: String, source: String, types: Int, method: String) =
            BridgeRustNative.checkTypesOutcome(url,source,types,method)
        override fun checkOutcome(url: String, source: String, type: String, method: String) =
            BridgeRustNative.checkOutcome(url,source,type,method)
        override fun explain(url: String, source: String, type: String, method: String) =
            BridgeRustNative.explain(url,source,type,method)
        override fun scriptlet(url: String) = BridgeRustNative.scriptlet(url)
        override fun cosmetic(url: String) = BridgeRustNative.cosmetic(url)
        override fun generic(url: String, classes: List<String>, ids: List<String>) =
            BridgeRustNative.generic(url,classes,ids)
    }
    internal constructor(service: AdBlockService, hostConfigs: () -> HostConfigRepository,
                         config: Config, requestBackend: RequestBackend) : this(service,hostConfigs,config) {
        backend = requestBackend
    }
    override fun shouldBlock(url: Uri, type: String?, acceptHeader: String?, isMainFrame: Boolean,
                             documentUrl: Uri?, topUrl: Uri?): Boolean =
        shouldBlockWithMethod(url,type,acceptHeader,isMainFrame,documentUrl,topUrl,"")

    override fun shouldBlockWithMethod(url: Uri, type: String?, acceptHeader: String?, isMainFrame: Boolean,
                                       documentUrl: Uri?, topUrl: Uri?, method: String): Boolean {
        if (!BridgeAdStats.moduleEnabled(BridgeAdStats.NETWORK,if(isMainFrame) url else topUrl ?: documentUrl) || service.engine == null ||
            !isWebUrl(url) || !isEnabledOn(if (isMainFrame) url else topUrl ?: documentUrl)) return false
        val page = if (isMainFrame) url else pageOf(documentUrl,topUrl)
        val types = if (isMainFrame) ResourceType.DOCUMENT else if (type != null)
            ResourceType.fromWebExtension(type) else ResourceType.guessFromAccept(acceptHeader,url.toString(),false)
        val scope=if(isMainFrame) url else topUrl ?: documentUrl
        val result=Measure.timed(scope,0){backend.checkTypesOutcome(url.toString(),page?.toString().orEmpty(),types,method)}
        Measure.record(scope,Measure.NETWORK_CHECKED)
        Measure.record(scope,when(result){1->Measure.NETWORK_BLOCKED;0->Measure.NETWORK_ALLOWED;else->Measure.NETWORK_ERROR})
        return result==1
    }

    override fun shouldBlockPopup(url: Uri, openerUrl: Uri?): Boolean {
        if (!BridgeAdStats.moduleEnabled(BridgeAdStats.POPUP_FILTERS,openerUrl) || service.engine == null ||
            !isWebUrl(url) || !isEnabledOn(openerUrl)) return false
        // Brave does not expose a popup request type. Native browser popup policy
        // remains active; only supported document matching is used here.
        val result=Measure.timed(openerUrl,1){backend.checkOutcome(url.toString(),openerUrl?.takeIf(::isWebUrl)?.toString().orEmpty(),"document","GET")}
        Measure.record(openerUrl,Measure.POPUP_CHECKED)
        if(result==1)Measure.record(openerUrl,Measure.POPUP_BLOCKED)
        return result==1
    }

    override fun shouldCancelNavigation(url: Uri, pageUrl: Uri?): Boolean {
        if (!BridgeAdStats.moduleEnabled(BridgeAdStats.NAVIGATION,pageUrl) || service.engine == null ||
            !isWebUrl(url) || !isEnabledOn(pageUrl)) return false
        val result=Measure.timed(pageUrl,2){backend.checkOutcome(url.toString(),pageUrl?.takeIf(::isWebUrl)?.toString().orEmpty(),"document","GET")}
        Measure.record(pageUrl,Measure.NAV_CHECKED)
        if(result==1)Measure.record(pageUrl,Measure.NAV_BLOCKED)
        return result==1
    }

    override fun replacementResource(url: Uri, type: String, method: String, documentUrl: Uri?, topUrl: Uri?): String? {
        if(method!="GET" || type !in setOf("script","stylesheet","xmlhttprequest","ping","other") ||
            !isWebUrl(url) || service.engine==null || config.incognitoMode ||
            com.phlox.tvwebbrowser.AppContext.kidsProfile) return null
        val scope=topUrl ?: documentUrl
        if(!BridgeAdStats.moduleEnabled(BridgeAdStats.NETWORK,scope)||!isEnabledOn(scope))return null
        val source=pageOf(documentUrl,topUrl)
        val result=backend.explain(url.toString(),source?.toString().orEmpty(),type,method)
        if(result.has("error")||!result.optBoolean("blocked"))return null
        return result.optString("redirect","").takeIf { it.startsWith("data:") && it.length<=512 }
    }

    override fun cleanTrackingUrl(url: Uri, type: String, method: String, documentUrl: Uri?, topUrl: Uri?): String? {
        if(method!="GET" || url.encodedQuery.isNullOrEmpty() || !isWebUrl(url) ||
            service.engine==null || config.incognitoMode || com.phlox.tvwebbrowser.AppContext.kidsProfile) return null
        val main=type=="main_frame" || type=="document"
        val scope=if(main)url else topUrl ?: documentUrl
        if(!BridgeAdStats.moduleEnabled(BridgeAdStats.NETWORK,scope)||!isEnabledOn(scope))return null
        val source=if(main)url else pageOf(documentUrl,topUrl)
        val kind=when(type){
            "main_frame"->"document"
            "sub_frame"->"subdocument"
            "script","image","stylesheet","font","media","xmlhttprequest","document","subdocument","object","ping","other"->type
            else->return null
        }
        val result=backend.explain(url.toString(),source?.toString().orEmpty(),kind,method)
        if(result.has("error")||result.optBoolean("blocked")||!result.isNull("redirect"))return null
        val candidate=result.optString("rewritten_url","")
        return BridgeQueryRewrite.validate(url.toString(),candidate)
    }

    override fun bridgeCosmeticReady(): Boolean {
        val state = service.status.value
        return service.engine != null || (state.loaded && !state.updating && state.lists.none { it.enabled })
    }

    override fun documentStartScriptlet(documentUrl: Uri): String {
        if (!BridgeAdStats.moduleEnabled(BridgeAdStats.SCRIPTLETS,documentUrl) || service.engine == null ||
            com.phlox.tvwebbrowser.AppContext.kidsProfile || config.incognitoMode ||
            !isWebUrl(documentUrl) || !isEnabledOn(documentUrl)) return ""
        return Measure.timed(documentUrl,5){backend.scriptlet(documentUrl.toString())}.also {
            if(it.isNotBlank())Measure.record(documentUrl,Measure.SCRIPTLET_PREPARED)
        }
    }

    override fun bridgeConsentOptOut(page: Uri): Boolean =
        isWebUrl(page) && isEnabledOn(page) &&
        com.phlox.tvwebbrowser.activity.main.BridgeConsentPolicy.active()

    override fun frameScriptlet(frameOrigin: Uri, topUrl: Uri): String {
        if (!BridgeAdStats.moduleEnabled(BridgeAdStats.SCRIPTLETS,topUrl) || service.engine == null ||
            com.phlox.tvwebbrowser.AppContext.kidsProfile || config.incognitoMode ||
            !isWebUrl(frameOrigin) || !isWebUrl(topUrl) || !isEnabledOn(topUrl)) return ""
        // Cosmetic scriptlet selection in Brave is host-scoped. Use the origin
        // supplied by WebView, never an address asserted by the requesting page.
        return Measure.timed(topUrl,5){backend.scriptlet(frameOrigin.toString())}.also {
            if(it.isNotBlank())Measure.record(topUrl,Measure.SCRIPTLET_PREPARED)
        }
    }

    override fun noteGeckoScriptletPayload(documentUrl: Uri) {
        Measure.record(documentUrl,Measure.GECKO_SENT)
    }

    private fun pageOf(document: Uri?, top: Uri?): Uri? =
        if (document != null && isWebUrl(document)) document else top ?: document

    private fun css(selectors: JSONArray?): String = buildString {
        if (selectors == null) return@buildString
        for (i in 0 until minOf(selectors.length(),10000)) {
            val selector = selectors.optString(i)
            if (selector.isBlank() || selector.length > 4096 || selector.any { it == '{' || it == '}' || it == '\u0000' }) continue
            if (length + selector.length + 32 > 1024 * 1024) break
            append(selector).append(" { display: none !important; }\n")
        }
    }

    override fun hidingStyles(documentUrl: Uri, topUrl: Uri?): PageHidingStyles {
        val cosmetic = BridgeAdStats.moduleEnabled(BridgeAdStats.COSMETIC,topUrl ?: documentUrl)
        val procedural = BridgeAdStats.moduleEnabled(BridgeAdStats.PROCEDURAL_TEXT,topUrl ?: documentUrl)
        if ((!cosmetic && !procedural) || service.engine == null ||
            !isEnabledOn(topUrl ?: documentUrl)) return PageHidingStyles.NONE
        val page = pageOf(documentUrl,topUrl)?.takeIf(::isWebUrl) ?: return PageHidingStyles.NONE
        val result = Measure.timed(topUrl ?: documentUrl,3){backend.cosmetic(page.toString())}
        if (result.has("error")) {
            Measure.record(topUrl ?: documentUrl,Measure.COSMETIC_ERROR)
            return PageHidingStyles.NONE
        }
        val actions = if (procedural) result.optJSONArray("procedural") else null
        val rules = if (actions == null) emptyList() else buildList {
            for (i in 0 until minOf(actions.length(), 96)) {
                val rule = actions.optString(i)
                if (rule.length in 1..4096) add(rule)
            }
        }
        val own=if(cosmetic && (topUrl==null||documentUrl==topUrl))
            com.phlox.tvwebbrowser.activity.main.BridgeUserFilters.css(page.toString()) else ""
        val styles=if(cosmetic)css(result.optJSONArray("selectors"))+own else ""
        val scope=topUrl ?: documentUrl
        if(styles.isNotEmpty()){
            Measure.record(scope,Measure.CSS_DOCUMENT)
            Measure.record(scope,Measure.CSS_RULES,styles.count { it == '\n' })
        }
        Measure.record(scope,Measure.PROCEDURAL_RULES,rules.size)
        return PageHidingStyles(styles,cosmetic && !result.optBoolean("generichide",true),rules)
    }

    override fun genericHidingStyles(documentUrl: Uri, topUrl: Uri?, classes: List<String>, ids: List<String>): String {
        if (!BridgeAdStats.moduleEnabled(BridgeAdStats.COSMETIC,topUrl ?: documentUrl) || service.engine == null ||
            !isEnabledOn(topUrl ?: documentUrl)) return ""
        val page = pageOf(documentUrl,topUrl)?.takeIf(::isWebUrl) ?: return ""
        // The existing scanner may submit more than the JNI limit. Split into
        // bounded batches, preserving exceptions in the native engine.
        return buildString {
            val batches = maxOf((classes.size+255)/256,(ids.size+255)/256)
            for (i in 0 until minOf(batches,80)) {
                val c = classes.drop(i*256).take(256).filter { it.length <= 256 }
                val d = ids.drop(i*256).take(256).filter { it.length <= 256 }
                val result=Measure.timed(topUrl ?: documentUrl,4){backend.generic(page.toString(),c,d)}
                if(result.has("error"))Measure.record(topUrl ?: documentUrl,Measure.COSMETIC_ERROR)
                val part=css(result.optJSONArray("selectors"))
                if (length + part.length > 1024 * 1024) break
                if(part.isNotEmpty())Measure.record(topUrl ?: documentUrl,Measure.GENERIC_RULES,part.count { it == '\n' })
                append(part)
            }
        }
    }

    // The Gecko extension config may be sent before first list download.
    override val blocksPages: Boolean get() = true

    private fun isWebUrl(uri: Uri): Boolean =
        (uri.scheme == "http" || uri.scheme == "https") && !uri.host.isNullOrEmpty()
    fun isEnabledOn(page: Uri?): Boolean {
        if (page?.toString()?.startsWith(Config.HOME_PAGE_URL) == true) return false
        val host = page?.host?.takeIf { it.isNotEmpty() } ?: return config.adBlockEnabled
        return hostConfigs().adBlockSetting(host) ?: config.adBlockEnabled
    }
}
