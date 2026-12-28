// Display-only metadata. Never changes a media element, player, source, or detection decision.
function bridgeCreateMetadataProbe(onResult, candidateStillPresent, env, capturedRelated, sourceStillCurrent) {
    'use strict';
    var LIMIT = 256 * 1024, MAX_ATTEMPTS = 2, MAX_DOCUMENT_ATTEMPTS = 6, TIMEOUT = 6500;
    var serial = 0, attempts = 0, route = null, active = null, visible = new Map(), current = new Map();
    var attempted = new Map(), reported = new Map(), completed = new Map();
    env = env || {};
    var clock = env.now || function(){ return Date.now(); };
    function boundedNumber(n, max) { return Number.isFinite(n) && n > 0 && n <= max ? n : null; }
    function state(task, status, value) {
        value = value || {};
        return {id:task.id, status:status, ms:Math.max(0,Math.min(10000,clock()-task.started)),
            bytes:task.bytes, requests:task.requests, width:boundedNumber(value.width,16384),
            height:boundedNumber(value.height,16384), duration:boundedNumber(value.duration,7*86400),
            advertised: value.advertised === true};
    }
    function report(url, value) {
        var signature = JSON.stringify(value);
        if (reported.get(url) === signature) return;
        if (value === null) reported.delete(url); else reported.set(url,signature);
        onResult(url,value);
    }
    function skip(url, reason) {
        report(url,{id:0,status:'skip_'+reason,ms:0,bytes:0,requests:0,width:null,height:null,duration:null,advertised:false});
    }
    function stop(task) { if (task) task.controller.abort(); }

    // Top document is always eligible. Limit concurrent document contexts to the
    // top plus four descendant slots; unrelated extra frames do not disable top.
    // WindowProxy identity and indexed frame references only, never cross-origin DOM.
    function allowedFrame(win) {
        try {
            var root=win.top;
            if (!root) return false;
            if (win===root) return true;
            var queue=[{w:root,depth:0}], slots=0;
            while(queue.length && slots<4) {
                var node=queue.shift();
                if (node.depth>=2) continue;
                for(var i=0,n=Math.min(node.w.length,4-slots);i<n;i++) {
                    var child=node.w.frames[i]; slots++;
                    if(child===win) return true;
                    if(child) queue.push({w:child,depth:node.depth+1});
                }
            }
            return false;
        } catch (_) { return false; }
    }
    function beginScan(page) {
        // Budget refresh only on a real route change, never visibility toggles
        // or repeated scanning; document cap remains absolute even on SPA churn.
        if (typeof page==='string' && page!==route) { route=page; attempts=0; }
        current.clear();
    }
    function observe(v, url, mime, actual) {
        if (!url) return;
        var existing=current.get(url);
        if (existing && !existing.reason) return;
        function denied(reason) { if (!existing) current.set(url,{video:v,reason:reason}); }
        if (!actual) return denied('not_actual');
        if (v.mediaKeys) return denied('drm');
        if (!v.isConnected) return denied('disconnected');
        if (v.ownerDocument.visibilityState && v.ownerDocument.visibilityState !== 'visible') return denied('hidden');
        var isHls = /(?:\\.m3u8(?:[?#]|$)|mpegurl)/i.test(url) || /mpegurl/i.test(mime || '');
        if (!isHls && /(?:\\.mpd(?:[?#]|$)|dash\\+xml)/i.test(url + " " + (mime||''))) return denied('unsupported');
        if (v.videoWidth > 0 && v.videoHeight > 0 && Number.isFinite(v.duration) && v.duration > 0) return denied('dom_known');
        var win = v.ownerDocument.defaultView;
        if (!win) return denied('no_window');
        try {
            if (!env.fetch && !allowedFrame(win)) return denied('frame_budget');
            var target = new URL(url, win.location.href);
            if (!/^https?:$/.test(target.protocol) || target.username || target.password || target.hash) return denied('scheme');
            if (win.location.protocol === 'https:' && target.protocol !== 'https:') return denied('mixed_content');
            // Firefox MV2 extension fetch is privileged: only content.fetch uses page principal.
            var pageFetch = env.fetch || (typeof content !== 'undefined' && content && typeof content.fetch === 'function'
                ? content.fetch.bind(content) : (win.wrappedJSObject ? null : (typeof win.fetch==='function'?win.fetch.bind(win):null)));
            if (!pageFetch) return denied('no_page_fetch');
            current.set(url, {video:v,url:target.href,fetch:pageFetch,hls:isHls,route:route,
                credentials:v.crossOrigin === 'use-credentials' ? 'include' : 'same-origin'});
        } catch (_) { denied('invalid_source'); }
    }
    function eligible(item) {
        if (!item || item.reason || !item.video.isConnected || item.video.mediaKeys) return false;
        var doc=item.video.ownerDocument;
        if(doc.visibilityState && doc.visibilityState!=='visible') return false;
        if(item.route!==route) return false;
        try { return !sourceStillCurrent || sourceStillCurrent(item.video,item.url); } catch (_) { return false; }
    }
    function finishScan() {
        visible.forEach(function(_,url){ if (!current.has(url)) report(url,null); });
        if (active && (!eligible(current.get(active.url)) || current.get(active.url).video !== active.item.video)) stop(active);
        visible = new Map(current);
        pump();
    }
    function pump() {
        for (var pair of visible) {
            var url=pair[0], item=pair[1], result=completed.get(url);
            if(item.reason){skip(url,item.reason);continue;}
            if (!eligible(item)) {skip(url,'inactive');continue;}
            if (active && active.url===url && active.item.video===item.video) continue;
            if (result && result.video===item.video) {report(url,result.value);continue;}
            if (candidateStillPresent(url)) continue;
            if (attempted.has(url)) {skip(url,'attempted');continue;}
            if (attempts>=MAX_ATTEMPTS || serial>=MAX_DOCUMENT_ATTEMPTS) {skip(url,'budget');continue;}
            if (active) {skip(url,'queued');continue;}
            // Mark at first actual detection; never retry the same candidate URL.
            attempts++; attempted.set(url,true);
            var task={id:++serial,url:url,item:item,started:clock(),requests:0,bytes:0,
                controller:new AbortController()};
            active=task; report(url,state(task,'started'));
            run(task).then(function(result){
                if (active===task && !task.controller.signal.aborted && eligible(visible.get(task.url)) &&
                    visible.get(task.url).video===task.item.video) {
                    var value=state(task,result ? 'complete':'unavailable',result);
                    completed.set(task.url,{video:task.item.video,value:value});report(task.url,value);
                }
            }).catch(function(e) {
                if (active===task && eligible(visible.get(task.url)) && visible.get(task.url).video===task.item.video) {
                    var value=state(task,e && e.bridgeReason || (task.timedOut?'timeout':task.controller.signal.aborted?'cancelled':'denied'));
                    completed.set(task.url,{video:task.item.video,value:value});report(task.url,value);
                }
            }).finally(function(){if(active===task){active=null;pump();}});
            // Continue the loop so remaining candidates receive a queued/budget reason.
        }
    }
    function clear() {
        stop(active); active=null; visible.forEach(function(_,url){report(url,null);}); visible.clear(); current.clear();
    }
    function failure(reason){var e=new Error('metadata unavailable');e.bridgeReason=reason;throw e;}
    async function read(task, url, start, isPlaylist) {
        if (task.requests >= 2 || task.bytes >= LIMIT*2) failure('budget');
        task.requests++;
        var headers = {};
        if (!isPlaylist) headers.Range='bytes='+start+'-'+(start+LIMIT-1);
        var res=await task.item.fetch(url,{method:'GET',mode:'cors',credentials:task.item.credentials,
            redirect:'error',cache:'no-store',headers:headers,signal:task.controller.signal});
        var total=null, off=0;
        if (!res.body || typeof res.body.getReader !== 'function') failure('stream_unavailable');
        var reader=res.body.getReader();
        try {
            if (isPlaylist) {
                if (res.status!==200) failure('http');
                var len=Number(res.headers.get('Content-Length'));
                if (len>LIMIT) failure('too_large');
            } else {
                if (res.status!==206) failure('range_refused');
                var m=/^bytes (\d+)-(\d+)\/(\d+)$/i.exec(res.headers.get('Content-Range')||'');
                if (!m) failure('range_unverified');
                off=Number(m[1]); var end=Number(m[2]); total=Number(m[3]);
                if (![off,end,total].every(Number.isSafeInteger) || off!==start || end<off ||
                    end>=total || end-off+1>LIMIT || (off===0 && end===total-1)) failure('range_unverified');
                if (res.headers.get('Content-Encoding') && res.headers.get('Content-Encoding')!=='identity') failure('range_unverified');
            }
            var out=new Uint8Array(LIMIT), n=0;
            for (;;) {
                var r=await reader.read();
                if (r.done) break;
                if (!r.value || n+r.value.byteLength>LIMIT) failure('too_large');
                out.set(r.value,n); n+=r.value.byteLength; task.bytes+=r.value.byteLength;
            }
            if (!isPlaylist && n!==end-off+1) failure('range_unverified');
            return {bytes:out.subarray(0,n),off:off,total:total};
        } finally { try { await reader.cancel(); } catch(_){} }
    }
    function parseHls(text,base) {
        var lines=text.replace(/^\uFEFF/,'').split(/\r?\n/).map(function(s){return s.trim();});
        if (lines[0]!=='#EXTM3U' || lines.some(function(s){return /^#EXT-X-(?:SESSION-)?KEY:/.test(s)&&!/METHOD=NONE(?:,|$)/.test(s);})) return null;
        var result={duration:null,width:null,height:null,advertised:false}, sum=0, ended=false, variants=[];
        for(var i=1;i<lines.length;i++){
            var l=lines[i];
            if(l==='#EXT-X-ENDLIST') ended=true;
            if(l.startsWith('#EXTINF:')) {var d=Number(l.slice(8).split(',')[0]);if(d>0&&Number.isFinite(d))sum+=d;}
            if(l.startsWith('#EXT-X-STREAM-INF:')) {
                var m=/(?:^|,)RESOLUTION=(\d+)x(\d+)(?:,|$)/.exec(l.slice(18));
                var j=i+1; while(j<lines.length&&(!lines[j]||lines[j][0]==='#'))j++;
                if(m&&j<lines.length)try {var u=new URL(lines[j],base);if(/^https?:$/.test(u.protocol))
                    variants.push({width:Number(m[1]),height:Number(m[2]),url:u.href});}catch(_){}
            }
        }
        variants=variants.filter(function(v){return boundedNumber(v.width,16384)&&boundedNumber(v.height,16384);})
            .sort(function(a,b){return b.width*b.height-a.width*a.height;});
        if(variants.length){result.width=variants[0].width;result.height=variants[0].height;result.advertised=true;result.variant=variants[0].url;}
        if(ended&&sum>0&&sum<=7*86400)result.duration=sum;
        return result;
    }
    function box(view,p,end) {
        if(p+8>end)return null;
        var size=view.getUint32(p), type=String.fromCharCode(view.getUint8(p+4),view.getUint8(p+5),view.getUint8(p+6),view.getUint8(p+7)),head=8;
        if(size===1){if(p+16>end)return null;size=view.getUint32(p+8)*4294967296+view.getUint32(p+12);head=16;}
        if(size===0)size=end-p;
        if(!Number.isSafeInteger(size)||size<head)return null;
        return {type:type,p:p,data:p+head,end:p+size,size:size};
    }
    function boxes(view,start,end){
        var out=[];for(var p=start;p+8<=end&&out.length<1024;){var b=box(view,p,end);if(!b||b.end>end)return [];out.push(b);p=b.end;}return out;
    }
    function parseMoov(bytes,b) {
        var v=new DataView(bytes.buffer,bytes.byteOffset,bytes.byteLength), children=boxes(v,b.data,b.end),duration=null,dim=null;
        // Reject encrypted containers without inspecting keys or any media samples.
        for (var p=b.data;p+4<=b.end;p++) {
            var four=v.getUint32(p);
            if(four===0x70737368||four===0x656e6376||four===0x656e6361) return null;
        }
        function readDuration(m) {
            if(!m||m.data+4>m.end)return null;
            var ver=v.getUint8(m.data),t=m.data+(ver===1?20:12),d=t+4;
            if((ver!==0&&ver!==1)||d+(ver===1?8:4)>m.end)return null;
            var scale=v.getUint32(t), n=ver===1?v.getUint32(d)*4294967296+v.getUint32(d+4):v.getUint32(d);
            return scale&&Number.isSafeInteger(n)&&n!==4294967295?boundedNumber(n/scale,7*86400):null;
        }
        duration=readDuration(children.find(function(x){return x.type==='mvhd';}));
        for(var tr of children.filter(function(x){return x.type==='trak';})){
            var tk=boxes(v,tr.data,tr.end),md=tk.find(function(x){return x.type==='mdia';}),th=tk.find(function(x){return x.type==='tkhd';});
            if(!md||!th||th.end-th.data<12)continue;
            var mh=boxes(v,md.data,md.end).find(function(x){return x.type==='hdlr';});
            if(!mh||mh.data+12>mh.end||v.getUint32(mh.data+8)!==0x76696465)continue;
            var w=Math.round(v.getUint32(th.end-8)/65536),h=Math.round(v.getUint32(th.end-4)/65536);
            if(boundedNumber(w,16384)&&boundedNumber(h,16384)&&(!dim||w*h>dim.width*dim.height))dim={width:w,height:h};
        }
        return dim ? {width:dim.width,height:dim.height,duration:duration}:null;
    }
    async function parseMp4(task,first){
        var bytes=first.bytes,v=new DataView(bytes.buffer,bytes.byteOffset,bytes.byteLength);
        var p=0,seenFtyp=false;
        for(var count=0;count<256;count++){
            var b=box(v,p,bytes.length);
            if(!b)return null;
            if(b.type==='ftyp')seenFtyp=true;
            if(!seenFtyp&&b.type!=='free'&&b.type!=='skip'&&b.type!=='wide')return null;
            if(b.type==='moov'&&b.end<=bytes.length)return parseMoov(bytes,b);
            if(b.end>bytes.length){
                if(!seenFtyp||!Number.isSafeInteger(b.end)||b.end>first.total||(b.end===first.total&&b.type!=='moov'))return null;
                // If moov starts inside this range, re-read exactly at its header; otherwise skip the complete top-level box.
                var offset=b.type==='moov'?p:b.end;
                if(offset<=0||offset>=first.total)return null;
                var second=await read(task,task.url,offset,false);
                if(second.total!==first.total)return null;
                var vv=new DataView(second.bytes.buffer,second.bytes.byteOffset,second.bytes.byteLength);
                var bb=box(vv,0,second.bytes.length);
                return bb&&bb.type==='moov'&&bb.end<=second.bytes.length?parseMoov(second.bytes,bb):null;
            }
            p=b.end;
        }
        return null;
    }
    async function run(task){
        var timer=setTimeout(function(){task.timedOut=true;task.controller.abort();}, TIMEOUT);
        try {
            if(task.item.hls){
                var data=await read(task,task.url,0,true);
                var info=parseHls(new TextDecoder().decode(data.bytes),task.url);
                // Only follow the exact declared variant if the page had already detected that URL, never guessed variants or media segments.
                if(info && !info.duration && info.variant && capturedRelated && capturedRelated(info.variant) &&
                    new URL(info.variant).origin===new URL(task.url).origin) {
                    try { var next=await read(task,info.variant,0,true); var child=parseHls(new TextDecoder().decode(next.bytes),info.variant);
                        if(child && !child.advertised && child.duration) info.duration=child.duration;
                    } catch(_) {} // keep verified master resolution if its duration cannot be read
                }
                return info&&(info.width||info.duration)?info:null;
            }
            var first=await read(task,task.url,0,false);
            return await parseMp4(task,first);
        } finally {clearTimeout(timer);}
    }
    return {beginScan:beginScan,observe:observe,finishScan:finishScan,clear:clear,
        parseHls:parseHls,parseMoov:parseMoov,box:box};
}
