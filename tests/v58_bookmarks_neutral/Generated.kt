package com.phlox.tvwebbrowser
import android.content.Context
object AppContext { var kidsProfile = false }
object BridgeGeneratedPreview {
    val issued = mutableSetOf<String>()
    fun isUrl(url: String?) = url?.startsWith("generated:") == true
    fun isStoredDocumentValid(url: String) = isUrl(url) && url != "generated:invalid"
    fun authorizedAuthored(context: Context, url: String) = url.takeIf { it in issued && isStoredDocumentValid(it) }
}
