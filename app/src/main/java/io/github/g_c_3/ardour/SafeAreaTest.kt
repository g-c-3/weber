package io.github.g_c_3.ardour

// DECISIONS.md 312. The built-in test page of Settings > Diagnostics: a local page, no network, nothing stored. It reads the safe area
// (env(safe-area-inset-top)) at load and after each change of its own viewport tag, so a screenshot shows whether the engine's 52 px
// follows the tag at all and whether a later change of the tag resets it.
object SafeAreaTest {
    const val BASE = "about:blank"

    fun html(coverAtLoad: Boolean): String {
        val tag = if (coverAtLoad) "width=device-width,initial-scale=1,viewport-fit=cover" else "width=device-width,initial-scale=1"
        return """<!doctype html><html><head><meta charset="utf-8">
<meta id="vp" name="viewport" content="$tag">
<style>
body{margin:0;padding:12px;font:18px sans-serif;background:#1d1c1a;color:#eee}
#pr{position:fixed;top:0;left:0;visibility:hidden;padding-top:env(safe-area-inset-top)}
button{display:block;width:100%;margin:8px 0;padding:14px;font-size:18px}
pre{white-space:pre-wrap;font-size:15px}
</style></head><body>
<div id="pr"></div>
<h3>Safe-area test</h3>
<div>Safe area at the top now: <b id="now">?</b></div>
<button onclick="setTag('none')">1. Tag without viewport-fit</button>
<button onclick="setTag('cover')">2. Tag with viewport-fit=cover</button>
<button onclick="setTag('auto')">3. Tag with viewport-fit=auto</button>
<pre id="lg"></pre>
<script>
var vp=document.getElementById('vp'),pr=document.getElementById('pr'),lg=document.getElementById('lg'),n=0;
function env(){return getComputedStyle(pr).paddingTop;}
function say(s){n++;lg.textContent=n+'. '+s+'\n'+lg.textContent;}
function show(){document.getElementById('now').textContent=env();}
function setTag(v){
  vp.setAttribute('content','width=device-width,initial-scale=1'+(v==='none'?'':',viewport-fit='+v));
  say('tag '+v+': '+env());
  setTimeout(function(){say('tag '+v+' after 0.5 s: '+env());show();},500);
  setTimeout(function(){say('tag '+v+' after 2 s: '+env());show();},2000);
}
say('window '+innerWidth+'x'+innerHeight+' css px');
say('at load, tag "'+vp.getAttribute('content')+'": '+env());
setTimeout(function(){say('after 0.5 s: '+env());show();},500);
setTimeout(function(){say('after 2 s: '+env());show();},2000);
show();
</script></body></html>"""
    }
}
