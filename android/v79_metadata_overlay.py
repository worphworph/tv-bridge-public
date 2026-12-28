"""V79 presentation only: original candidate URLs, detection and selection untouched."""
from pathlib import Path
import shutil
def apply(root, here):
    changes = [
    [
        "app/src/main/assets/page_videos.js",
        "    function add(url, element, info, type) {",
        "    var bridgeMetadataSuspended = false;\n    var bridgeMetadataProbe = bridgeCreateMetadataProbe(function(url, result) {\n        var item=found[url];\n        if (!item) return;\n        if (result) item.bridgeMetadata=result; else delete item.bridgeMetadata;\n        if (!bridgeMetadataSuspended) schedule();\n    }, function(url){ return !!(found[url] && found[url].bridgeMetadata); }, null,\n       function(url){ return !!found[url]; });\n    function add(url, element, info, type) {"
    ],
    [
        "app/src/main/assets/page_videos.js",
        "        var drawerEvidence = Object.create(null);",
        "        var drawerEvidence = Object.create(null);\n        bridgeMetadataProbe.beginScan();"
    ],
    [
        "app/src/main/assets/page_videos.js",
        "            add(actual, true, info, bridgeVideoSourceType(v, actual));",
        "            add(actual, true, info, bridgeVideoSourceType(v, actual));\n            if (actual && evidence === true && found[actual]) bridgeMetadataProbe.observe(v,actual,bridgeVideoSourceType(v,actual),true);"
    ],
    [
        "app/src/main/assets/page_videos.js",
        "        trackSubtitles = tracks;",
        "        bridgeMetadataProbe.finishScan();\n        trackSubtitles = tracks;"
    ],
    [
        "app/src/main/assets/page_videos.js",
        "    window.addEventListener('pagehide', function() {\n        lastSent = '';",
        "    window.addEventListener('pagehide', function() {\n        bridgeMetadataSuspended=true;\n        bridgeMetadataProbe.clear();\n        lastSent = '';"
    ],
    [
        "app/src/main/assets/page_videos.js",
        "        if (e.persisted) {\n            lastSent = '';\n            scanElements();",
        "        if (e.persisted) {\n            bridgeMetadataSuspended=false;\n            lastSent = '';\n            scanElements();"
    ],
    [
        "app/src/main/assets/page_videos.js",
        "    document.addEventListener('DOMContentLoaded', scanElements);",
        "    document.addEventListener('visibilitychange', function(){\n        if(document.visibilityState==='hidden') { bridgeMetadataSuspended=true; bridgeMetadataProbe.clear(); }\n        else { bridgeMetadataSuspended=false; scanElements(); }\n    });\n    document.addEventListener('DOMContentLoaded', scanElements);"
    ],
    [
        "app/common/src/main/java/com/phlox/tvwebbrowser/webengine/PageVideos.kt",
        "    val bridgeDrawerVideo: Boolean? = null,",
        "    val bridgeDrawerVideo: Boolean? = null,\n    val bridgeMetadata: BridgeVideoMetadata? = null,"
    ],
    [
        "app/common/src/main/java/com/phlox/tvwebbrowser/webengine/PageVideos.kt",
        "        bridgeDrawerVideo = if (a.bridgeDrawerVideo == true || b.bridgeDrawerVideo == true) true else a.bridgeDrawerVideo ?: b.bridgeDrawerVideo)",
        "        bridgeDrawerVideo = if (a.bridgeDrawerVideo == true || b.bridgeDrawerVideo == true) true else a.bridgeDrawerVideo ?: b.bridgeDrawerVideo,\n        bridgeMetadata = a.bridgeMetadata ?: b.bridgeMetadata.takeIf { a.pageUrl == b.pageUrl && a.userAgent == b.userAgent })"
    ],
    [
        "app/common/src/main/java/com/phlox/tvwebbrowser/webengine/PageVideos.kt",
        "                }, bridgeDrawerVideo = if (item.isNull(\"bridgeDrawerVideo\")) null else item.optBoolean(\"bridgeDrawerVideo\"))",
        "                }, bridgeDrawerVideo = if (item.isNull(\"bridgeDrawerVideo\")) null else item.optBoolean(\"bridgeDrawerVideo\"),\n                bridgeMetadata = BridgeVideoMetadata.parse(item.optJSONObject(\"bridgeMetadata\")))"
    ],
    [
        "app/common/src/main/java/com/phlox/tvwebbrowser/webengine/PageVideos.kt",
        "    fun videosOf(frame: F): List<PageVideo> = withoutVariants(resolved(frames[frame] ?: emptyList()))",
        "    fun videosOf(frame: F): List<PageVideo> = withoutVariants(resolved(frames[frame] ?: emptyList()))\n        .map { if (it.bridgeMetadata == null) it else it.copy(bridgeMetadata = null) }"
    ],
    [
        "app/src/main/java/com/phlox/tvwebbrowser/activity/main/PageVideoRowText.kt",
        "        if (video.width != null && video.height != null) \"${video.width}×${video.height}\" else null,\n        video.duration?.let { DateUtils.formatElapsedTime(it.toLong()) },",
        "        video.bridgeDisplayResolution(),\n        video.bridgeDisplayDuration()?.let { DateUtils.formatElapsedTime(it.toLong()) },"
    ],
    [
        "app/src/main/java/com/phlox/tvwebbrowser/activity/main/PageVideoRowText.kt",
        "import com.phlox.tvwebbrowser.webengine.PageVideo",
        "import com.phlox.tvwebbrowser.webengine.PageVideo\nimport com.phlox.tvwebbrowser.webengine.bridgeDisplayResolution\nimport com.phlox.tvwebbrowser.webengine.bridgeDisplayDuration"
    ],
    [
        "app/src/main/java/com/phlox/tvwebbrowser/activity/main/BridgeVideoDrawer.kt",
        "import com.phlox.tvwebbrowser.webengine.PageVideo",
        "import com.phlox.tvwebbrowser.webengine.PageVideo\nimport com.phlox.tvwebbrowser.webengine.bridgeDisplayResolution\nimport com.phlox.tvwebbrowser.webengine.bridgeDisplayDuration"
    ],
    [
        "app/src/main/java/com/phlox/tvwebbrowser/activity/main/BridgeVideoDrawer.kt",
        "                val resolution = if ((video.width ?: 0) > 0 && (video.height ?: 0) > 0)\n                    \"${video.width} × ${video.height}\" else null",
        "                val resolution = video.bridgeDisplayResolution()"
    ],
    [
        "app/src/main/java/com/phlox/tvwebbrowser/activity/main/BridgeVideoDrawer.kt",
        "                    text = if (video.bridgeDrawerVideo == true && ((video.width ?: 0) <= 0 || (video.height ?: 0) <= 0))",
        "                    text = if (video.bridgeDrawerVideo == true && video.bridgeDisplayResolution() == null && video.bridgeDisplayDuration() == null)"
    ],
    [
        "app/common/src/main/java/com/phlox/tvwebbrowser/webengine/PageVideos.kt",
        "        return withoutVariants(byUrl.values.sortedBy { order[it.url] ?: Int.MAX_VALUE }).take(limit)",
        "        return withoutVariants(byUrl.values.sortedBy { order[it.url] ?: Int.MAX_VALUE }).take(limit)\n            .map { enrichBridgeMetadata(it) }\n    }\n\n    private fun enrichBridgeMetadata(video: PageVideo): PageVideo {\n        if (video.kind != PageVideo.Kind.HLS || video.duration != null || video.bridgeMetadata?.duration != null) return video\n        val source = playlists(video.url)\n        val durations = when (source) {\n            is HlsPlaylist.Media -> listOf(source)\n            is HlsPlaylist.Master -> source.playlists.mapNotNull { playlists(it) as? HlsPlaylist.Media }\n            else -> emptyList()\n        }.filter { it.ended && !it.audioOnly && it.duration.isFinite() && it.duration > 0 && it.duration <= 604800 }.map { it.duration }\n        val duration = durations.firstOrNull()?.takeIf { first -> durations.all { kotlin.math.abs(it-first) <= 1.0 } } ?: return video\n        val old = video.bridgeMetadata\n        return video.copy(bridgeMetadata = if (old?.status == \"complete\") old.copy(duration = duration)\n            else BridgeVideoMetadata(0, \"complete\", 0, 0, 0, null, null, duration, false))"
    ]
]
    for filename, old, new in changes:
        path=Path(root)/filename
        text=path.read_text()
        if text.count(old)!=1: raise ValueError("V79 metadata anchor changed: "+filename+": "+old[:80])
        if filename.endswith("page_videos.js") and old=="    function add(url, element, info, type) {":
            new=(Path(here)/"BridgeVideoMetadata.js").read_text()+"\n"+new
        path.write_text(text.replace(old,new,1))
    shutil.copyfile(Path(here)/"BridgeVideoMetadata.kt",Path(root)/"app/common/src/main/java/com/phlox/tvwebbrowser/webengine/BridgeVideoMetadata.kt")
    shutil.copyfile(Path(here)/"BridgeVideoMetadataTest.kt",Path(root)/"app/common/src/test/java/com/phlox/tvwebbrowser/webengine/BridgeVideoMetadataTest.kt")
