"""Native media adapter uses the existing on-screen TV Bro player; no new decoder."""
def apply(root,here):
    base=root/'app/src/main/java/com/phlox/tvwebbrowser/activity/main'
    def update(p,old,new):
        s=p.read_text()
        assert s.count(old)==1,(str(p),old,s.count(old))
        p.write_text(s.replace(old,new,1))
    update(base/'BrowserShell.kt','    fun showPage()','''    fun bridgeNativeMediaActive(): Boolean = false
    suspend fun bridgeNativeMedia(action: String, args: org.json.JSONObject): org.json.JSONObject? = null

    fun showPage()''')
    update(base/'TvShell.kt','    override fun onMediaCommand(command: MediaCommand): Boolean = vb.vPlayerScreen.mediaCommand(command)','''    override fun bridgeNativeMediaActive(): Boolean = vb.vPlayerScreen.isOpen
    override suspend fun bridgeNativeMedia(action: String, args: org.json.JSONObject): org.json.JSONObject? =
        vb.vPlayerScreen.bridgeNativeMedia(action,args)

    override fun onMediaCommand(command: MediaCommand): Boolean = vb.vPlayerScreen.mediaCommand(command)''')
    update(base/'view/PlayerScreenView.kt','    fun mediaCommand(command: MediaCommand): Boolean {','''    /** Reuses the currently visible native player and its ordinary playback methods. */
    internal suspend fun bridgeNativeMedia(action: String, args: org.json.JSONObject): org.json.JSONObject? {
        if (!isOpen) return null
        val active = player
        val initial = active.state.value ?: return org.json.JSONObject().put("error","media_unavailable")
        if (initial.error != null) return org.json.JSONObject().put("error","media_unavailable")
        val video = initial.video
        val target = args.optInt("position_seconds",0).toDouble()
        fun trackOptions(state: com.phlox.tvwebbrowser.player.NativePlayer.State): Map<String,List<PlayerTracks.Option>> {
            val parameters=active.trackSelection ?: return emptyMap()
            return linkedMapOf("quality_index" to PlayerTracks.qualities(state.tracks,parameters,texts).take(24),
                "audio_index" to PlayerTracks.audioTracks(state.tracks,parameters,texts).take(24),
                "subtitles_index" to PlayerTracks.subtitles(state.tracks,parameters,texts).take(24))
        }
        fun revision(options: Map<String,List<PlayerTracks.Option>>): String {
            val key=System.identityHashCode(active).toString()+":"+System.identityHashCode(video)+":"+options.entries.joinToString("|"){ (kind,choices) ->
                kind+":"+choices.joinToString(";"){ it.choice.hashCode().toString() }
            }
            return java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).take(16).joinToString(""){"%02x".format(it.toInt() and 255)}
        }
        fun current() = active.state.value?.takeIf { isOpen && player === active && it.video === video && it.error == null }
        when(action) {
            "media.status" -> Unit
            "media.play" -> active.play()
            "media.pause" -> active.pause()
            "media.seek" -> {
                if(initial.media.live || initial.media.duration==null || target<0 || target>initial.media.duration!!)
                    return org.json.JSONObject().put("error","media_seek_unavailable")
                active.seekTo(target)
            }
            "media.configure" -> {
                val rate=args.optInt("speed_percent",-1)
                if(args.has("speed_percent") && PlayerTracks.SPEEDS.none { (it*100).toInt()==rate })
                    return org.json.JSONObject().put("error","invalid_speed")
                if(args.has("loop") && (args.opt("loop") !is Boolean || initial.media.duration==null || initial.media.live))
                    return org.json.JSONObject().put("error","media_loop_unavailable")
                val options=trackOptions(initial)
                val types=mapOf("quality_index" to C.TRACK_TYPE_VIDEO,"audio_index" to C.TRACK_TYPE_AUDIO,"subtitles_index" to C.TRACK_TYPE_TEXT)
                val requested=types.filterKeys{args.has(it)}
                if(requested.isNotEmpty() && args.optString("tracks_revision")!=revision(options))
                    return org.json.JSONObject().put("error","media_tracks_changed")
                if(requested.keys.any { args.optInt(it,-1) !in (options[it]?.indices ?: IntRange.EMPTY) })
                    return org.json.JSONObject().put("error","media_track_unavailable")
                for((key,type) in requested)active.choose(type,requireNotNull(options[key])[args.getInt(key)].choice)
                if(args.has("speed_percent"))active.setSpeed(rate/100f)
                if(args.has("loop"))active.looping=args.getBoolean("loop")
            }
            "media.exit_fullscreen" -> {
                close(Exit.BACK)
                return org.json.JSONObject().put("requested",true)
            }
            "media.pip" -> {
                if(!pictureInPictureAvailable)return org.json.JSONObject().put("error","pip_unavailable")
                enterPictureInPicture()
                return org.json.JSONObject().put("requested",true)
            }
            "media.download" -> {
                if(!policy.downloads || initial.media.drm || initial.media.live ||
                    !(video.kind==PageVideo.Kind.FILE || StreamDownloads.isDownloadable(video)))
                    return org.json.JSONObject().put("error","media_download_unavailable")
                if(video.kind!=PageVideo.Kind.FILE)showSettings()
                callback.download(video)
                return org.json.JSONObject().put("requested",true)
            }
            else -> return org.json.JSONObject().put("error","media_unsupported")
        }
        val observed = kotlinx.coroutines.withTimeoutOrNull(1800L) {
            var state = current()
            while(state != null && when(action) {
                "media.play" -> !state.media.playing
                "media.pause" -> state.media.playing
                "media.seek" -> kotlin.math.abs(state.media.positionAt(SystemClock.elapsedRealtime())-target)>2.0
                else -> false
            }) {
                kotlinx.coroutines.delay(100)
                state=current()
            }
            state
        }
        val state=observed ?: current() ?: return org.json.JSONObject().put("error","media_changed")
        val options=trackOptions(state)
        val tracks=org.json.JSONObject()
        for((kind,choices) in options)tracks.put(kind,org.json.JSONArray().also { rows ->
            choices.forEachIndexed { index,option -> rows.put(org.json.JSONObject().put("index",index)
                .put("label",option.label.take(120)).put("selected",option.selected)) }
        })
        val selected=options.keys.filter{args.has(it)}.all{key -> options[key]?.getOrNull(args.getInt(key))?.selected==true}
        return org.json.JSONObject().put("media",org.json.JSONObject()
            .put("player","TV_BRO").put("playing",state.media.playing)
            .put("position_seconds",state.media.positionAt(SystemClock.elapsedRealtime()))
            .put("duration_seconds",state.media.duration ?: org.json.JSONObject.NULL)
            .put("live",state.media.live).put("fullscreen",true).put("muted",state.media.muted)
            .put("speed_percent",(active.speed*100).toInt()).put("loop",active.looping)
            .put("pip_available",pictureInPictureAvailable).put("tracks",tracks).put("tracks_revision",revision(options)))
            .put("verified",observed!=null && selected && (!args.has("speed_percent") || (active.speed*100).toInt()==args.getInt("speed_percent")) &&
                (!args.has("loop") || active.looping==args.getBoolean("loop")))
    }

    fun mediaCommand(command: MediaCommand): Boolean {''')
