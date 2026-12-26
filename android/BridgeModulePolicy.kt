package com.phlox.tvwebbrowser.activity.main

/** Pure policy, one immutable snapshot; no Android APIs or per-request locking. */
internal class BridgeModulePolicy(
    private val now: () -> Long,
    private val defaults: Int,
    private val allowed: Int,
    private val save: (Int, Map<String,Int>) -> Boolean,
) {
    data class Trial(val id: String, val host: String?, val mask: Int, val until: Long)
    data class State(val global: Int, val sites: Map<String,Int> = emptyMap(),
        val revision: Long = 0, val trial: Trial? = null)
    @Volatile private var state = State(defaults)
    fun snapshot() = state
    private val hostPattern = Regex("[a-z0-9.-]+")
    fun host(value: String?): String? = value?.lowercase(java.util.Locale.ROOT)
        ?.takeIf { it.length in 1..253 && hostPattern.matches(it) &&
            !it.startsWith(".") && !it.endsWith(".") && !it.contains("..") }
    fun active(s: State, h: String?): Boolean =
        s.trial?.let { now() < it.until && (it.host == null || it.host == h) } == true
    fun configured(s: State, h: String?): Int = h?.let { s.sites[it] } ?: s.global
    fun effective(s: State, h: String?): Int = if (active(s,h)) s.trial!!.mask else configured(s,h)
    fun valid(mask: Int) = mask and allowed == mask
    @Synchronized fun load(global: Int, sites: Map<String,Int>) {
        state = State(if(valid(global)) global else defaults,
            sites.entries.filter { host(it.key)==it.key && valid(it.value) }.take(128).associate { it.toPair() },
            state.revision+1)
    }
    @Synchronized fun configure(revision: Long, scopeHost: String?, mask: Int?): State {
        val current=state
        require(current.revision==revision) { "module_revision_changed" }
        require(mask==null||valid(mask)) { "invalid_mask" }
        require(scopeHost==null||host(scopeHost)==scopeHost) { "invalid_host" }
        val next=if(scopeHost==null) current.copy(global=mask?:defaults,trial=null,revision=current.revision+1)
        else {
            val sites=current.sites.toMutableMap()
            if(mask==null) sites.remove(scopeHost) else sites[scopeHost]=mask
            require(sites.size<=128) { "site_limit" }
            current.copy(sites=sites.toMap(),trial=null,revision=current.revision+1)
        }
        require(save(next.global,next.sites)) { "module_save_failed" }
        state=next
        return next
    }
    @Synchronized fun begin(revision: Long, scopeHost: String?, mask: Int, seconds: Int, id: String): State {
        val current=state
        require(current.revision==revision) { "module_revision_changed" }
        require(valid(mask)&&seconds in 15..180) { "invalid_test" }
        require(scopeHost==null||host(scopeHost)==scopeHost) { "invalid_host" }
        require(current.trial==null||now()>=current.trial.until) { "test_active" }
        return current.copy(revision=current.revision+1,trial=Trial(id,scopeHost,mask,now()+seconds*1000L))
            .also { state=it }
    }
    @Synchronized fun end(revision: Long, id: String, scopeHost: String?): Boolean {
        val current=state
        val trial=current.trial ?: return false
        if(current.revision!=revision||trial.id!=id||trial.host!=scopeHost) return false
        state=current.copy(revision=current.revision+1,trial=null)
        return true
    }
}
