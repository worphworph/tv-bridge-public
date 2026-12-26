package com.phlox.tvwebbrowser.activity.main

/** Classifies what is actually displayed, never requests an engine or a bitmap. */
internal enum class BridgeTabPreviewStatus {
    LIVE, LOADING, PREVIEW, NOT_LOADED, UNAVAILABLE;

    companion object {
        fun of(active: Boolean, loading: Boolean, displayedImage: Boolean, engineCreated: Boolean): BridgeTabPreviewStatus =
            when {
                active && loading -> LOADING
                active -> LIVE
                displayedImage -> PREVIEW
                loading && engineCreated -> LOADING
                !engineCreated -> NOT_LOADED
                else -> UNAVAILABLE
            }
    }
}
