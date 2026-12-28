"""Choose verified HLS masters instead of accidentally forwarding audio renditions."""
from pathlib import Path

def once(text, old, new):
    if text.count(old) != 1:
        raise ValueError("HLS selection anchor changed: " + old[:100])
    return text.replace(old, new, 1)

def apply(root, here):
    pkg = Path(root) / "app/common/src/main/java/com/phlox/tvwebbrowser/webengine"
    changes = [
    [
        "HlsPlaylists.kt",
        "data class Media(val duration: Double, val ended: Boolean) : HlsPlaylist()",
        "data class Media(val duration: Double, val ended: Boolean, val audioOnly: Boolean = false) : HlsPlaylist()"
    ],
    [
        "HlsPlaylists.kt",
        "            var streamInf = false",
        "            var streamInf = false\n            var segmentAddressExpected = false\n            var audioSegments = 0\n            var otherSegments = 0"
    ],
    [
        "HlsPlaylists.kt",
        "                        segments = true",
        "                        segments = true\n                        segmentAddressExpected = true"
    ],
    [
        "HlsPlaylists.kt",
        "                    streamInf -> {\n                        resolve(url, line)?.let { playlists += it }\n                        streamInf = false\n                    }\n                }\n            }\n            return if (playlists.isNotEmpty() && !segments) Master(playlists) else Media(duration, ended)",
        "                    streamInf -> {\n                        resolve(url, line)?.let { playlists += it }\n                        streamInf = false\n                    }\n                    segmentAddressExpected -> {\n                        // Packed-audio or explicit audio-file extensions are positive evidence.\n                        // TS and fragmented MP4 are ambiguous and must not be classified by filename guesses.\n                        val extension = line.substringBefore('?').substringBefore('#')\n                            .substringAfterLast('/').substringAfterLast('.', \"\").lowercase()\n                        if (extension in setOf(\"aac\", \"mp3\", \"ac3\", \"ec3\", \"m4a\", \"opus\", \"flac\")) audioSegments++\n                        else otherSegments++\n                        segmentAddressExpected = false\n                    }\n                }\n            }\n            return if (playlists.isNotEmpty() && !segments) Master(playlists)\n            else Media(duration, ended, audioOnly = audioSegments > 0 && otherSegments == 0)"
    ],
    [
        "PageVideos.kt",
        "        val streams = withoutVariants(resolved(videos)).count { it.kind != PageVideo.Kind.FILE }\n        xml + if (streams > 1) videos.filter { it.kind == PageVideo.Kind.HLS } else emptyList()",
        "        val hls = videos.filter { it.kind == PageVideo.Kind.HLS }.distinctBy { it.url }\n        val streams = withoutVariants(resolved(videos)).count { it.kind != PageVideo.Kind.FILE }\n        // A same-folder guess may collapse an audio rendition and its master before either was read.\n        // Probe those candidates too; a verified master is authoritative, not discovery order.\n        val listed = hls.flatMapTo(HashSet()) { (playlists(it.url) as? HlsPlaylist.Master)?.playlists.orEmpty() }\n        xml + when {\n            streams > 1 -> hls\n            hls.size > 1 -> hls.filter { it.url !in listed && playlists(it.url) == null }\n            else -> emptyList()\n        }"
    ],
    [
        "PageVideos.kt",
        "            if (video.url in listed || masters.any { PageVideoUrls.isVariantOf(video.url, it) }) return@filter false\n            masters += video.url\n            true",
        "            if (video.url in listed) return@filter false\n            when (val playlist = playlists(video.url)) {\n                is HlsPlaylist.Master -> true // Verified masters must never be hidden by an earlier guessed variant.\n                is HlsPlaylist.Media -> !playlist.audioOnly\n                else -> {\n                    if (masters.any { PageVideoUrls.isVariantOf(video.url, it) }) return@filter false\n                    masters += video.url\n                    true\n                }\n            }"
    ]
]
    for filename, old, new in changes:
        path = pkg / filename
        path.write_text(once(path.read_text(), old, new))
    import shutil
    shutil.copyfile(Path(here) / "BridgeHlsSelectionTest.kt",
        Path(root) / "app/common/src/test/java/com/phlox/tvwebbrowser/webengine/BridgeHlsSelectionTest.kt")
