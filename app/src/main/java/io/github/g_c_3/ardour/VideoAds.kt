package io.github.g_c_3.ardour

import android.content.Context

// Video ads on YouTube (DECISIONS.md 223). The player plays an ad only when the data it receives lists one (the keys
// adPlacements, adSlots, playerAds). A script that the engine runs when the page's document is created, before the page's own
// scripts, removes those keys from the data the page parses (JSON.parse, Response.json) and from the first player data the
// page sets (ytInitialPlayerResponse). No request is stopped or changed and nothing is read from the page or sent. Where it
// applies is the same as element hiding: ad blocking on at Strong or Extreme, a site's own choice honoured (ElementHiding.mode).
// With the Diagnostics setting on (DECISIONS.md 294, 296) it also runs two delay timers after 1 ms: state 1 YouTube's own (exactly 5000 and 17000 ms, callback text
// matched), state 2 any timer whose delay equals one of the two numbers the owner typed (no text check) and counts them in window.__ardT; the same wrapper tallies every timer of 3 to 60 s by its delay (window.__ardD, numbers only, 12 values at most, DECISIONS.md 295). Only pages of the listed origins, and their frames, receive it. It writes nothing to the page's console (DECISIONS.md 225).
object VideoAds {
    val ORIGINS = setOf(
        "https://www.youtube.com", "https://m.youtube.com", "https://music.youtube.com",
        "https://youtube.com", "https://www.youtube-nocookie.com",
    )

    fun script(context: Context): String =
        TEMPLATE.replace("@X@", ElementHiding.hostChoices(context)).replace("@G@", ElementHiding.mode(context, null).toString())
            .replace("@T@", if (Prefs.ytTimerMode(context) != 0) "1" else "0").replace("@M@", Prefs.ytTimerMode(context).toString())
            .replace("@A@", Prefs.ytTimerA(context).toString()).replace("@B@", Prefs.ytTimerB(context).toString())

    private const val TEMPLATE = """(function(){try{
var h=location.hostname.toLowerCase().replace(/^www\./,'');
var X=@X@;
var on=Object.prototype.hasOwnProperty.call(X,h)?X[h]:@G@;
if(!on)return;
var K=['adPlacements','adSlots','playerAds'];
function cut(o){if(!o||typeof o!=='object')return;for(var i=0;i<K.length;i++){if(K[i] in o){try{delete o[K[i]];}catch(e){}}}}
function both(o){if(!o||typeof o!=='object')return;cut(o);cut(o.playerResponse);var r=o.response;if(r&&typeof r==='object'){cut(r);cut(r.playerResponse);}}
function prune(v){try{if(Array.isArray(v)){for(var i=0;i<v.length&&i<8;i++)both(v[i]);}else both(v);}catch(e){}return v;}
var P=JSON.parse;
var jp=function parse(t,r){return prune(P.apply(this,arguments));};
JSON.parse=jp;
var fs=[jp];
var RJ=Response.prototype.json;
var rj=function json(){return RJ.apply(this,arguments).then(function(v){return prune(v);});};
Response.prototype.json=rj;fs.push(rj);
var ip;
Object.defineProperty(window,'ytInitialPlayerResponse',{configurable:true,enumerable:true,get:function(){return ip;},set:function(v){ip=prune(v);}});
var TS=Function.prototype.toString;
var nat=new WeakMap();
var ts=function toString(){return nat.has(this)?nat.get(this):TS.call(this);};
fs.push(ts);
Function.prototype.toString=ts;
var T=@T@,TM=@M@,TA=@A@,TB=@B@;
if(T){var ST=window.setTimeout,D={};
var st=function setTimeout(f,d){try{if(typeof f==='function'){var n=+d,m=0;if(TM===2){if(d===TA||d===TB)m=1;}else if(d===5000||d===17000){var s=TS.call(f);if(d===5000?s.indexOf('(),a,b);')>=0:s.indexOf('[native code]')>=0)m=1;}if(m){window.__ardT=(window.__ardT|0)+1;arguments[1]=1;}if(n>=3000&&n<=60000){var k=(n|0)+(m?'m':'u');if(D[k]||Object.keys(D).length<12){D[k]=(D[k]|0)+1;window.__ardD=D;}}}}catch(e){}return ST.apply(this,arguments);};
window.setTimeout=st;fs.push(st);}
for(var j=0;j<fs.length;j++)nat.set(fs[j],'function '+fs[j].name+'() { [native code] }');
}catch(e){}})();"""
}
