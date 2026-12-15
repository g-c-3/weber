package io.github.g_c_3.ardour

// A test, off by default (Diagnostics, DECISIONS.md 306): after a tap, one read of the open page's animation and layout numbers.
// Returns one line of words and numbers only: never page text, addresses, ids or class names. Changes nothing on the page.
object LayoutProbe {
    const val SCRIPT = """(function(){try{
function n(v){return typeof v==="number"&&isFinite(v)?Math.round(v*10)/10:"-";}
var r=[];
var a=document.getAnimations?document.getAnimations():[];
var run=0,pend=0,i;
for(i=0;i<a.length;i++){if(a[i].playState==="running")run++;if(a[i].pending)pend++;}
r.push("vis="+document.visibilityState);
r.push("anim="+a.length+" run="+run+" pend="+pend);
var t=[];for(i=0;i<a.length&&i<4;i++){t.push(a[i].playState+":"+n(a[i].currentTime));}
r.push("t=["+t.join(",")+"]");
r.push("tl="+n(document.timeline&&document.timeline.currentTime)+" now="+n(performance.now()));
r.push("rm="+(matchMedia("(prefers-reduced-motion: reduce)").matches?1:0));
r.push("win="+innerWidth+"x"+innerHeight+" dpr="+n(devicePixelRatio));
var v=window.visualViewport;if(v)r.push("vv="+n(v.width)+"x"+n(v.height)+"@"+n(v.offsetTop)+" sc="+n(v.scale));
r.push("de="+document.documentElement.clientWidth+"x"+document.documentElement.clientHeight);
var fr=[0.1,0.18,0.26,0.34,0.42],x=Math.round(innerWidth*0.3),p=[];
for(i=0;i<fr.length;i++){var y=Math.round(innerHeight*fr[i]);var l=document.elementsFromPoint?document.elementsFromPoint(x,y):[];var e=l[0];
if(!e){p.push("-");continue;}var b=e.getBoundingClientRect(),c=getComputedStyle(e);
p.push(e.tagName.toLowerCase()+"@"+n(b.top)+"/"+n(b.height)+" o="+c.opacity+" tr="+(c.transform==="none"?"none":c.transform.replace(/[^0-9.,() -]/g,"").slice(0,40)));}
r.push("pts="+p.join(" | "));
return r.join(" ; ");}catch(e){return "probe failed";}})();"""
}
