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

    // The state of the video in the small window: "playing", "paused" or "none". Reads the play state only.
    const val PLAYING = """(function(){try{var v=document.querySelector('video[data-ardour-pip-video]');return v?(v.paused||v.ended?'paused':'playing'):'none';}catch(x){return 'none';}})()"""

    // Plays a paused video and pauses a playing one, then returns the new state as PLAYING does. The first seconds' resume timers
    // of ENTER are cleared, so a pause the user asked for stays.
    const val TOGGLE = """(function(){try{var P=window.__ardourPip,v=document.querySelector('video[data-ardour-pip-video]');
if(!v)return 'none';
if(P)P.t.forEach(clearTimeout);
if(v.paused||v.ended){var p=v.play();if(p&&p.catch)p.catch(function(){});}else{v.pause();}
return v.paused?'paused':'playing';}catch(x){return 'none';}})()"""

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
