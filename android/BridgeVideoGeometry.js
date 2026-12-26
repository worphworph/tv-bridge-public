    function bridgeVideoRect(m) {
        if (window !== window.top || m.ownerDocument !== document || m.tagName !== 'VIDEO') return null;
        var r = m.getBoundingClientRect(), v = window.visualViewport;
        var x = v ? v.offsetLeft : 0, y = v ? v.offsetTop : 0;
        var w = v ? v.width : innerWidth, h = v ? v.height : innerHeight;
        if (w <= 0 || h <= 0 || r.width < 120 || r.height < 80 ||
            r.left < x || r.top < y || r.right > x+w || r.bottom > y+h) return null;
        var hit = document.elementFromPoint(r.left+r.width/2,r.top+r.height/2);
        if (hit !== m) return null;
        return [(r.left-x)/w,(r.top-y)/h,(r.right-x)/w,(r.bottom-y)/h];
    }

    // Content evidence is independent of the optional hover-button rectangle.
    function bridgeVideoContent(m) {
        if (!m || m.tagName !== 'VIDEO' || m.mediaKeys || !(m.videoWidth > 8 && m.videoHeight > 8)) return false;
        var duration = m.duration;
        if (m.controls || duration === Infinity) return true;
        if (!(isFinite(duration) && duration > 0)) return false;
        var silent = m.muted || m.defaultMuted || m.volume === 0;
        if (duration <= 30 && m.loop && (silent || m.autoplay)) return false;
        if (duration <= 15 && m.autoplay && silent) return false;
        if (duration <= 15 && Math.min(m.videoWidth,m.videoHeight) <= 160 && (m.autoplay || m.loop)) return false;
        return duration >= 30;
    }
