    // Only capture already-decoded pixels; no fetch, seek, playback or CORS/DRM workaround.
    var bridgePreviewCache = typeof WeakMap == 'function' ? new WeakMap() : null;
    var bridgePreviewBudget = 12;
    // Only use a manifest explicitly associated with this media element by video.js.
    function bridgeVideoSource(v) {
        var raw = v.currentSrc || v.src || '';
        if (/^https?:/i.test(raw)) return raw;
        if (!/^blob:/i.test(raw)) return null;
        try {
            var w = v.ownerDocument.defaultView;
            var p = w && (w.wrappedJSObject || w);
            var players = p && p.videojs && p.videojs.getPlayers && p.videojs.getPlayers();
            var matches = [];
            for (var id in players || {}) {
                if (!Object.prototype.hasOwnProperty.call(players, id)) continue;
                var player = players[id];
                var el = player && player.el && player.el();
                if (!el || !el.contains(v) || el.querySelectorAll('video').length !== 1) continue;
                var src = player.currentSource && player.currentSource();
                if (!src || typeof src.src !== 'string') continue;
                var url = new URL(src.src, v.ownerDocument.baseURI).href;
                if (!/^https?:/i.test(url)) continue;
                if (!/\.(m3u8|mpd)(?:[?#]|$)/i.test(url) &&
                    !/^(application|audio)\/(vnd\.apple\.mpegurl|x-mpegurl|mpegurl|dash\+xml)$/i.test(String(src.type || '').split(';')[0].trim())) continue;
                if (matches.indexOf(url) < 0) matches.push(url);
            }
            return matches.length === 1 ? matches[0] : null;
        } catch (e) { return null; }
    }
    // Preserve MIME of the actual source, including manifests without file suffixes.
    function bridgeVideoSourceType(v, actual) {
        if (!actual) return null;
        var sources = v.querySelectorAll('source');
        for (var i = 0; i < sources.length; i++) {
            if (sources[i].src === actual && sources[i].type) return sources[i].type.split(';')[0].trim();
        }
        try {
            var w = v.ownerDocument.defaultView;
            var p = w && (w.wrappedJSObject || w);
            var players = p && p.videojs && p.videojs.getPlayers && p.videojs.getPlayers();
            for (var id in players || {}) {
                if (!Object.prototype.hasOwnProperty.call(players,id)) continue;
                var player = players[id], el = player && player.el && player.el();
                if (!el || !el.contains(v) || el.querySelectorAll('video').length !== 1) continue;
                var source = player.currentSource && player.currentSource();
                if (source && source.src && source.type && new URL(source.src,v.ownerDocument.baseURI).href === actual)
                    return String(source.type).split(';')[0].trim();
            }
        } catch (e) {}
        return null;
    }
    // Format-independent evidence from the actual video element, never the
    // URL suffix or an alternative <source>. Unknown metadata is never invented.
    function bridgeDrawerEvidence(v) {
        if (!v) return null;
        var width = v.videoWidth, height = v.videoHeight;
        if (!(width > 0 && height > 0)) {
            // A native player with an assigned URL can intentionally defer metadata.
            // Do not promote unloaded decorative videos or force any network request.
            if (v.readyState !== 0 || !v.controls || v.autoplay || v.loop || v.muted ||
                v.defaultMuted || v.error || !v.isConnected) return null;
            var src = v.currentSrc || v.src || '';
            if (!/^https?:\/\//i.test(src)) return null;
            try {
                var win = v.ownerDocument.defaultView;
                if (!win) return null;
                var rect = v.getBoundingClientRect(), style = win.getComputedStyle(v);
                if (style.display === 'none' || style.visibility !== 'visible' || Number(style.opacity) <= 0)
                    return null;
                var visibleWidth = Math.max(0, Math.min(rect.right, win.innerWidth) - Math.max(rect.left, 0));
                var visibleHeight = Math.max(0, Math.min(rect.bottom, win.innerHeight) - Math.max(rect.top, 0));
                return visibleWidth >= 160 && visibleHeight >= 90 ? true : null;
            } catch (e) { return null; }
        }
        var small = Math.min(width, height);
        if (small <= 8) return false; // tracking pixels / technical assets
        var duration = v.duration;
        var known = typeof duration === 'number' && isFinite(duration) && duration > 0;
        var live = duration === Infinity;
        // Native controls are positive evidence; a short controlled clip is
        // still a genuine video. Long or live custom players may autoplay muted.
        if (v.controls || live) return true;
        if (!known) return null;
        var silent = v.muted || v.defaultMuted || v.volume === 0;
        // High-resolution hover previews and autoplay loops are still previews.
        // Require corroborating behavior, rather than filtering all short videos.
        if (duration <= 30 && v.loop && (silent || v.autoplay)) return false;
        if (duration <= 15 && v.autoplay && silent) return false;
        if (duration <= 15 && small <= 160 && (v.autoplay || v.loop)) return false;
        return true;
    }
    function bridgeVideoPreview(v, attributedSource) {
        if (!bridgePreviewCache || !v || v.mediaKeys) return null;
        var source = attributedSource || bridgeVideoSource(v);
        if (!source) return null;
        var key = (v.currentSrc || v.src || '') + '\n' + source;
        var cached = bridgePreviewCache.get(v);
        if (!cached || cached.source !== key) {
            cached = {source: key, data: null, attempts: 0, lastTime: -1, denied: false, lastPoster: false};
            bridgePreviewCache.set(v, cached);
        }
        if (cached.data || cached.denied || cached.attempts >= 2 || bridgePreviewBudget <= 0) return cached.data;
        // An already-loaded poster image may be available in the document. Never initiate a new request.
        var picture = null;
        if (v.poster && !cached.attempts) {
            var images = v.ownerDocument.images || [];
            for (var i = 0; i < Math.min(images.length, 256); i++) {
                var image = images[i];
                if (image.complete && image.naturalWidth && (image.currentSrc || image.src) === v.poster) {
                    picture = image;
                    break;
                }
            }
        }
        if (!picture && (v.readyState < 2 || !v.videoWidth || !v.videoHeight)) return null;
        if (!picture && cached.attempts && !cached.lastPoster && Math.abs(v.currentTime - cached.lastTime) < 0.5) return null;
        cached.attempts++;
        cached.lastTime = v.currentTime;
        cached.lastPoster = !!picture;
        bridgePreviewBudget--;
        var canvas = null;
        try {
            canvas = v.ownerDocument.createElement('canvas');
            var w = picture ? picture.naturalWidth : v.videoWidth;
            var h = picture ? picture.naturalHeight : v.videoHeight;
            var scale = Math.min(192 / w, 108 / h, 1);
            canvas.width = Math.max(1, Math.floor(w * scale));
            canvas.height = Math.max(1, Math.floor(h * scale));
            var ctx = canvas.getContext('2d');
            if (!ctx) return null;
            ctx.drawImage(picture || v, 0, 0, canvas.width, canvas.height);
            // Do not permanently cache a near-black startup frame.
            var pixels = ctx.getImageData(0, 0, canvas.width, canvas.height).data;
            var bright = 0, samples = 0;
            for (var k = 0; k < pixels.length; k += 64) {
                samples++;
                if (Math.max(pixels[k], pixels[k+1], pixels[k+2]) > 24) bright++;
            }
            if (bright < Math.max(1, samples * 0.025)) return null;
            var data = canvas.toDataURL('image/jpeg', 0.55);
            if (data.indexOf('data:image/jpeg;base64,') === 0 && data.length <= 32768) cached.data = data;
        } catch (e) {
            // A cross-origin poster can fail without making a later video frame inaccessible.
            if (!picture && e && e.name === 'SecurityError') cached.denied = true;
        } finally {
            if (canvas) canvas.width = canvas.height = 1;
        }
        return cached.data;
    }
    function bridgePreviewRetryDue(v) {
        if (!bridgePreviewCache || bridgePreviewBudget <= 0 || v.mediaKeys) return false;
        var cached = bridgePreviewCache.get(v);
        return !!cached && !cached.data && !cached.denied && cached.attempts === 1 &&
            v.readyState >= 2 && v.videoWidth > 0 && v.videoHeight > 0 &&
            cached.source.indexOf((v.currentSrc || v.src || '') + '\n') === 0 &&
            (cached.lastPoster || Math.abs(v.currentTime - cached.lastTime) >= 0.5);
    }
