package com.phlox.tvwebbrowser.activity.main

/** No page reads, focus movement or navigation when a known benign surface owns user input. */
object BridgeGeneratedPreviewUiPolicy {
    enum class Route { FOREGROUND, BACKGROUND, BLOCKED }
    data class Surface(val foreground: Boolean, val protectedUi: Boolean, val ordinaryChrome: Boolean,
        val addressEditing: Boolean, val imeVisible: Boolean, val ownedHome: Boolean,
        val ownedHomeInteraction: Boolean, val readerReady: Boolean)
    fun route(s: Surface): Route {
        if (!s.foreground || s.protectedUi) return Route.BLOCKED
        if (s.addressEditing && !s.ordinaryChrome) return Route.BLOCKED
        if (s.imeVisible && !s.addressEditing && !s.ownedHome) return Route.BLOCKED
        if (s.ordinaryChrome || s.addressEditing || s.imeVisible ||
            (s.ownedHome && s.ownedHomeInteraction)) return Route.BACKGROUND
        return if (s.readerReady) Route.FOREGROUND else Route.BLOCKED
    }
}
