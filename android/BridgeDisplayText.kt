package com.phlox.tvwebbrowser.activity.main

/** Display and editor boundaries only. Never use these values as stored URLs or navigation identities. */
internal object BridgeDisplayText {
    const val LABEL_LIMIT = 256
    const val URL_LIMIT = 512
    const val ADDRESS_EDITOR_LIMIT = 2048
    const val PRIVATE_PAGE = "Local page"

    fun isPrivateAddress(value: String): Boolean =
        value.startsWith("data:", ignoreCase = true) || value.startsWith("javascript:", ignoreCase = true)

    // Do not scan or copy an entire generated document. The marker or exact
    // generated URI prefix at the start of a label is enough to redact it.
    private fun isRawPayload(value: String): Boolean {
        if (isPrivateAddress(value)) return true
        val sample = value.take(URL_LIMIT)
        val start = sample.trimStart()
        return start.startsWith("<!doctype html", ignoreCase = true) ||
            (start.startsWith("<html>", ignoreCase = true) || start.startsWith("<html ", ignoreCase = true)) ||
            sample.contains("<!--TVB-PREVIEW-->", ignoreCase = true) ||
            sample.contains("data:text/html;charset=utf-8;tvbridge=1;base64,", ignoreCase = true)
    }

    private fun prefix(value: String, limit: Int): String {
        if (value.length <= limit) return value
        val end = if (value[limit - 1].isHighSurrogate() && value[limit].isLowSurrogate()) limit - 1 else limit
        return value.substring(0, end)
    }

    private fun bounded(value: String, limit: Int): String =
        if (value.length <= limit) value else prefix(value, limit - 1) + "…"

    fun label(value: String): String =
        if (isRawPayload(value)) PRIVATE_PAGE else bounded(value, LABEL_LIMIT)

    fun address(value: String): String =
        if (isRawPayload(value)) PRIVATE_PAGE else bounded(value, URL_LIMIT)

    /** Only the saved generated document receives the special address-bar label. */
    fun addressBar(value: String, savedHome: String?, startingPage: String): String =
        if (savedHome != null && isPrivateAddress(value) && value == savedHome) startingPage
        else address(value)

    fun title(title: String, url: String): String =
        if (title.isEmpty()) address(url) else label(title)

    fun editableAddress(value: String): String =
        if (isRawPayload(value)) "" else prefix(value, ADDRESS_EDITOR_LIMIT)

    // Editors must not turn a truncated presentation into a stored URL/name.
    fun restoreAddress(original: String, edited: String): String =
        if (edited == editableAddress(original)) original else edited

    fun restoreLabel(original: String, edited: String): String =
        if (edited == label(original)) original else edited
}
