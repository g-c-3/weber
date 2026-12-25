package io.github.g_c_3.ardour

// Page scripts for the small video window (DECISIONS.md 271). The engine ends full screen when the window turns small, so
// the window shows the page itself with everything hidden but the playing video, stretched over the whole window. Nothing is
// moved in the page and no inline style is written: a style element and attributes are added, and EXIT removes them. While the
// window is open, a pause call the page makes from its own progress event is ignored: the trace of 3.3.0 showed the site's
// player pausing the video that way within 260 ms of every play. The scripts read only the video's own size and play state
// and return words and numbers, never page content.
object PipScript {
    // The video that plays (or the largest one) and its picture size, e.g. "1280x720"; "0x0" if there is none.
    const val SHAPE = """(function(){var b=null,a=0;[].forEach.call(document.querySelectorAll('video'),function(v){var r=v.getBoundingClientRect(),s=r.width*r.height+(v.paused?0:1e9);if(s>a){a=s;b=v;}});return b?b.videoWidth+'x'+b.videoHeight:'0x0';})()"""

    const val ENTER = """(function(){try{
var W=window;
if(W.__ardourPip)return 'already';
var best=null,a=0;
[].forEach.call(document.querySelectorAll('video'),function(v){var r=v.getBoundingClientRect(),s=r.width*r.height+(v.paused?0:1e9);if(s>a){a=s;best=v;}});
if(!best)return 'none';
var was=!best.paused;
best.setAttribute('data-ardour-pip-video','');
for(var e=best.parentElement;e;e=e.parentElement)e.setAttribute('data-ardour-pip-anc','');
var st=document.createElement('style');
st.textContent='html,body{overflow:hidden!important;background:#000!important}'
+'body *{visibility:hidden!important}'
+'[data-ardour-pip-anc]{transform:none!important;filter:none!important;perspective:none!important;contain:none!important;will-change:auto!important;clip-path:none!important;overflow:visible!important}'
+'video[data-ardour-pip-video]{visibility:visible!important;position:fixed!important;left:0!important;top:0!important;width:100vw!important;height:100vh!important;max-width:none!important;max-height:none!important;margin:0!important;padding:0!important;transform:none!important;object-fit:contain!important;background:#000!important;opacity:1!important;z-index:2147483647!important}';
document.documentElement.appendChild(st);
var P={st:st,t:[],v:best,ev:[],js:0,on:true,blocked:0};
W.__ardourPip=P;
var t0=Date.now();
var note=function(n){if(P.ev.length<40)P.ev.push(n+'@'+(Date.now()-t0));};
var op=best.pause;
best.pause=function(){P.js++;var s='';try{s=(new Error().stack||'').split('\n').slice(2,5).map(function(x){var m=x.match(/at\s+([^\s(]+)/);return m?m[1].slice(0,28):'?';}).join('<');}catch(e){}note('jsPause['+((W.event&&W.event.type)||'noev')+' '+s+']');if(P.on&&W.event&&W.event.type==='timeupdate'){P.blocked++;return;}return op.apply(this,arguments);};
['pause','play','playing','waiting','stalled','seeking','ended','emptied','suspend','error'].forEach(function(n){best.addEventListener(n,function(){note(n);});});
['visibilitychange','fullscreenchange','webkitfullscreenchange'].forEach(function(n){document.addEventListener(n,function(){note(n);},true);});
['pagehide','freeze','blur','focus','resize'].forEach(function(n){W.addEventListener(n,function(){note(n);},true);});
var keep=function(){if(W.__ardourPip===P&&was&&best.paused&&!best.ended){P.msg='try';note('playReq');var p=best.play();if(p&&p.then)p.then(function(){P.msg='ok';},function(e){P.msg='err '+(e&&e.name);});}};
P.t.push(setTimeout(keep,300),setTimeout(keep,1200),setTimeout(keep,2500));
return 'ok '+(was?'playing':'paused')+' '+best.videoWidth+'x'+best.videoHeight;
}catch(x){return 'error';}})()"""

    // The page is being left from view (DECISIONS.md 345): its highlight goes, and with `pause` what plays is paused. Returns the
    // number of players paused. Players inside another site's frame cannot be reached.
    fun leave(pause: Boolean) = """(function(pause){var n=0;try{window.getSelection().removeAllRanges();
if(pause){[].forEach.call(document.querySelectorAll('video,audio'),function(m){if(!m.paused){m.pause();n++;}});}}catch(x){}return n;})($pause)"""

    // The state of the video in the small window: "playing", "paused" or "none". Reads the play state only.
    const val PLAYING = """(function(){try{var v=document.querySelector('video[data-ardour-pip-video]');return v?(v.paused||v.ended?'paused':'playing'):'none';}catch(x){return 'none';}})()"""

    // Plays a paused video and pauses a playing one, then returns the new state as PLAYING does. The first seconds' resume timers
    // of ENTER are cleared, so a pause the user asked for stays.
    const val TOGGLE = """(function(){try{var P=window.__ardourPip,v=document.querySelector('video[data-ardour-pip-video]');
if(!v)return 'none';
if(P)P.t.forEach(clearTimeout);
var pl=document.getElementById('movie_player'),api=!!(pl&&typeof pl.playVideo==='function'&&typeof pl.pauseVideo==='function');
var was=!(v.paused||v.ended);
if(!was){if(api){pl.playVideo();}else{var p=v.play();if(p&&p.catch)p.catch(function(){});}}
else{if(api){pl.pauseVideo();}else{v.pause();}}
return (was?'paused':'playing')+(api?':api':':native');}catch(x){return 'none';}})()"""

    // Temporary (DECISIONS.md 274): the state of the page's video and its loading circle, as words and numbers: ready state, network
    // state, paused, seeking, time, duration, whether a spinner element is drawn, and the page player's own state number if it has one.
    const val PROBE = """(function(){try{var b=null,a=0;[].forEach.call(document.querySelectorAll('video'),function(v){var r=v.getBoundingClientRect(),s=r.width*r.height+(v.paused?0:1e9);if(s>a){a=s;b=v;}});
if(!b)return 'novideo';
var pl=document.getElementById('movie_player'),ps=(pl&&typeof pl.getPlayerState==='function')?pl.getPlayerState():'-';
return 'rs='+b.readyState+' ns='+b.networkState+' paused='+(b.paused?1:0)+' seek='+(b.seeking?1:0)+' t='+b.currentTime.toFixed(1)+' dur='+(isFinite(b.duration)?b.duration.toFixed(0):'-')+' ps='+ps;}catch(x){return 'error';}})()"""

    // DECISIONS.md 283: the page video's state every 2 s after a YouTube video opens. Read-only; words and numbers only: ready state,
    // network state, paused, time, end of the buffered range, the video's error code, whether its source is a blob, whether the
    // player marks an ad showing, and the page player's own state number.
    const val WATCH = """(function(){try{var b=null,a=0;[].forEach.call(document.querySelectorAll('video'),function(v){var r=v.getBoundingClientRect(),s=r.width*r.height+(v.paused?0:1e9);if(s>a){a=s;b=v;}});
if(!b)return 'novideo';
var pl=document.getElementById('movie_player'),ps=(pl&&typeof pl.getPlayerState==='function')?pl.getPlayerState():'-',be=0,td='';
try{if(b.buffered.length)be=b.buffered.end(b.buffered.length-1);}catch(x){}
try{var dd=window.__ardD;if(dd){for(var k in dd){td+=(td?',':'')+k+':'+dd[k];}}}catch(x){}
if(!td)td='-';
return 'rs='+b.readyState+' ns='+b.networkState+' paused='+(b.paused?1:0)+' t='+b.currentTime.toFixed(1)+' buf='+be.toFixed(1)+' err='+(b.error?b.error.code:0)+' src='+(b.currentSrc?(b.currentSrc.indexOf('blob:')===0?'blob':'url'):'none')+' ad='+((pl&&pl.classList&&pl.classList.contains('ad-showing'))?1:0)+' ps='+ps+' tb='+(window.__ardT|0)+' mu='+(b.muted?1:0)+' vol='+b.volume.toFixed(1)+' pm='+((pl&&typeof pl.isMuted==='function')?(pl.isMuted()?1:0):'-')+' td='+td;}catch(x){return 'error';}})()"""

    // DECISIONS.md 295: with the Diagnostics switch "YouTube sound on start" on, the video that opened muted is unmuted once: the
    // page player's own unMute() when it has one, the video's muted property otherwise. Tried at 2, 4, 6 and 8 s after a video opens
    // until it acted. Returns words and numbers: the way used, muted state before and after (video/player, 1 muted, - unknown).
    const val UNMUTE = """(function(){try{var b=null,a=0;[].forEach.call(document.querySelectorAll('video'),function(v){var r=v.getBoundingClientRect(),s=r.width*r.height+(v.paused?0:1e9);if(s>a){a=s;b=v;}});
if(!b)return 'novideo';
var pl=(b.closest&&b.closest('.html5-video-player'))||document.getElementById('movie_player'),has=(pl&&typeof pl.isMuted==='function'),pm=has?pl.isMuted():null,bm=b.muted;
if(!bm&&!pm)return 'already';
var via='element';
if(pl&&typeof pl.unMute==='function'){pl.unMute();via='player';}
if(b.muted)b.muted=false;
return 'via='+via+' before='+(bm?1:0)+'/'+(has?(pm?1:0):'-')+' after='+(b.muted?1:0)+'/'+(has?(pl.isMuted()?1:0):'-');}catch(x){return 'error';}})()"""

    // DECISIONS.md 284, 291: the page's own request timing of the video data requests (the address contains `/videoplayback`) that
    // started after `min` ms and are finished (an aborted one is listed too). Words and numbers, and the server's host name only
    // (never the path or query): the page clock in ms, the count of timing entries the page holds (250 is the default limit), then
    // per request: start ms, duration ms, bytes, protocol (the page may hide the last two for another origin), host name (letters,
    // digits, dots and hyphens, 60 characters at most). Read-only.
    fun timing(min: Long) = """(function(m){try{var a=performance.getEntriesByType('resource'),o=[];
for(var i=0;i<a.length;i++){var e=a[i];if(e.name.indexOf('/videoplayback')>0&&Math.round(e.startTime)>m)o.push(Math.round(e.startTime)+','+Math.round(e.duration)+','+(e.transferSize||0)+','+(e.nextHopProtocol||'-')+','+String(e.name.split('/')[2]||'-').replace(/[^a-zA-Z0-9.-]/g,'').slice(0,60));}
return Math.round(performance.now())+'|'+a.length+'|'+o.slice(-8).join(';');}catch(x){return 'error';}})($min)"""

    // A point on the page's video that is not its middle, in view pixels: a touch there shows the player's controls without
    // pressing its play button (DECISIONS.md 276).
    const val VIDEO_POINT = """(function(){try{var b=null,a=0;[].forEach.call(document.querySelectorAll('video'),function(v){var r=v.getBoundingClientRect(),s=r.width*r.height;if(s>a){a=s;b=v;}});
if(!b)return 'none';var r=b.getBoundingClientRect(),vv=window.visualViewport,sc=vv?vv.scale:1,ox=vv?vv.offsetLeft:0,oy=vv?vv.offsetTop:0,d=window.devicePixelRatio||1;
return Math.round((r.left+r.width*0.2-ox)*sc*d)+','+Math.round((r.top+r.height*0.25-oy)*sc*d)+' ';}catch(x){return 'error';}})()"""

    // Brings the page player's own state in line with the video (DECISIONS.md 275). The trace of 3.3.5 showed the player saying
    // buffering (state 3) and drawing its circle while the video played with data (ready state 4, time moving); a swipe that started
    // the home gesture made it right. If the video plays with data and the player does not say playing, the video's own `playing`
    // event is sent to the video; if it says buffering while the video is paused, `pause`. From stage 2, a player still stuck at
    // buffering also gets the page's `focus` and `visibilitychange` events, as the gesture caused. Returns words and numbers only.
    fun sync(stage: Int): String = """(function(){try{var b=null,a=0;[].forEach.call(document.querySelectorAll('video'),function(v){var r=v.getBoundingClientRect(),s=r.width*r.height+(v.paused?0:1e9);if(s>a){a=s;b=v;}});
if(!b)return 'novideo';
var pl=document.getElementById('movie_player');if(!pl||typeof pl.getPlayerState!=='function')return 'noapi';
var ps=pl.getPlayerState(),out='ok ps='+ps;
if(!b.paused&&b.readyState>=3&&ps!==1){b.dispatchEvent(new Event('playing'));out='playing from '+ps;}
else if(b.paused&&!b.ended&&ps===3){b.dispatchEvent(new Event('pause'));out='pause from 3';}
if($stage>=2&&ps===3&&!b.paused&&b.readyState>=3){window.dispatchEvent(new Event('focus'));document.dispatchEvent(new Event('visibilitychange'));out+=' +focus';}
return out+' now='+pl.getPlayerState();}catch(x){return 'error';}})()"""

    // The page's own full-screen button (DECISIONS.md 274): the smallest drawn element whose class or label says full screen, as "x,y WxH
    // op= pe= n=" with x and y in view pixels; "none n=N" if there is none. Reads positions only.
    const val FS_BUTTON = """(function(){try{
var q=document.querySelectorAll('[class*="fullscreen" i],[aria-label*="full screen" i],[aria-label*="fullscreen" i]');
var vv=window.visualViewport,sc=vv?vv.scale:1,ox=vv?vv.offsetLeft:0,oy=vv?vv.offsetTop:0,d=window.devicePixelRatio||1,best=null,ba=1e12;
for(var i=0;i<q.length;i++){var e=q[i],r=e.getBoundingClientRect(),ar=r.width*r.height;if(r.width<8||r.height<8||ar>20000)continue;var cs=getComputedStyle(e);if(cs.display==='none'||cs.visibility==='hidden')continue;if(ar<ba){ba=ar;best=[e,r,cs];}}
if(!best)return 'none n='+q.length;
var r=best[1],cs=best[2];
return Math.round((r.left+r.width/2-ox)*sc*d)+','+Math.round((r.top+r.height/2-oy)*sc*d)+' '+Math.round(r.width)+'x'+Math.round(r.height)+' op='+cs.opacity+' pe='+cs.pointerEvents+' n='+q.length;}catch(x){return 'error';}})()"""

    const val EXIT = """(function(){try{
var P=window.__ardourPip;
if(!P)return 'none';
P.t.forEach(clearTimeout);
P.on=false;
try{delete P.v.pause;}catch(e){}
if(P.st&&P.st.parentNode)P.st.parentNode.removeChild(P.st);
[].forEach.call(document.querySelectorAll('[data-ardour-pip-anc],[data-ardour-pip-video]'),function(e){e.removeAttribute('data-ardour-pip-anc');e.removeAttribute('data-ardour-pip-video');});
window.__ardourPip=null;
return 'exit';
}catch(x){return 'error';}})()"""
}
