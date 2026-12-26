package com.phlox.tvwebbrowser.adblock

/** Restricted first procedural dialect: a single terminal case-sensitive literal text predicate.
 * Reuse the existing domain/exception selector index, with a reserved non-CSS encoding.
 * Do not silently approximate regex, nesting, selector lists, sibling or positional conditions.
 */
object BridgeProceduralText {
    private const val SEP = '\u001f'
    fun encoded(value: String): Boolean = value.startsWith(SEP)

    fun parse(value: String): String? {
        val operator = listOf(":has-text(", ":-abp-contains(")
            .map { it to value.indexOf(it) }.filter { it.second >= 0 }.minByOrNull { it.second } ?: return null
        val (op, at) = operator
        if (!value.endsWith(')') || at <= 0) return null
        val selector = value.substring(0, at)
        val text = value.substring(at + op.length, value.length - 1)
        if (selector.length !in 1..512 || selector != selector.trim() ||
            text.length !in 1..160 || text != text.trim() || text.startsWith('/') ||
            text.any { it.code < 32 || it in "\\()\"'" }) return null
        if (selector.lowercase(java.util.Locale.ROOT) in setOf("html", "body", "*", ":root")) return null
        var quote: Char? = null
        var bracket = false
        for (ch in selector) {
            if (ch.code < 32 || ch in "\\{}") return null
            if (quote != null) {
                if (ch == quote) quote = null
                continue
            }
            if (ch == '"' || ch == '\'') {
                if (!bracket) return null
                quote = ch
            } else if (ch == '[') {
                if (bracket) return null
                bracket = true
            } else if (ch == ']') {
                if (!bracket) return null
                bracket = false
            } else if (!bracket && ch in ":(),+~@/") return null
        }
        if (bracket || quote != null) return null
        return "$SEP$selector$SEP$text"
    }
}
