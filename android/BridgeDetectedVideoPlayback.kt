package com.phlox.tvwebbrowser.activity.main

import com.phlox.tvwebbrowser.webengine.PageVideo
import com.phlox.tvwebbrowser.webengine.SiteView
import com.phlox.tvwebbrowser.webengine.videoHandoffGuardEnabled

/** The actual detected-film row entrypoint, separate from generic native playback. */
object DetectedVideoPlayback {
    data class Plan(val video: PageVideo, val position: Double, val pageMedia: Boolean,
                    val requireVideo: Boolean, val masterChosen: Boolean)

    fun plan(selected: PageVideo, mode: SiteView?, playing: Boolean, pageHasVideo: Boolean,
             inActiveFrame: Boolean, pagePosition: Double,
             relatedMaster: (PageVideo) -> PageVideo?): Plan {
        val videoEvidence = selected.bridgeDrawerVideo == true ||
            ((selected.width ?: 0) > 8 && (selected.height ?: 0) > 8)
        val expected = mode?.videoHandoffGuardEnabled == true &&
            (videoEvidence || (pageHasVideo && (playing || inActiveFrame)))
        val master = if (expected) relatedMaster(selected) else null
        return Plan(master ?: selected, if (playing) pagePosition else 0.0, playing,
            expected, master != null && master.url != selected.url)
    }
}
