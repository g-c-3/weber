package io.github.g_c_3.ardour

// A test, off by default (Diagnostics, DECISIONS.md 306): after a tap, several reads of the open page's animation and layout numbers.
// Returns one line of words and numbers only: never page text, addresses, ids or class names (tag names and numbers). Changes nothing on the page.
// Data attributes (data-*) are read by name; a value shows only when it is at most 12 letters, digits or hyphens, else its length.
// env=: the page's safe-area top and bottom, read through one hidden element that is added and removed at once (DECISIONS.md 307). vpm=: the viewport tag's content, letters, digits and = , . - only. abs=: tag, top and the rules of absolute children of the fixed panel.
// 3.7.7: the style-rule reads (lay=, pad, abs=) run only in the heavy reads and look at the rules that set padding, margin or offset: layer names, an ! for important, sheet and rule numbers; sup= is 12 feature checks as 0 or 1; uad= the client brand names and the mobile flag the page can read; ms= the script's own time.
// 3.7.8: cv= the computed value of one custom property the site's menu rule uses (words and numbers; `unset` when the page never defined it) on the root and the tapped element, and its inline values; decl= every rule that declares it (sheet and rule number, selector shape, value, layer or media) in the heavy reads.
// pad=: for up to 3 parent elements with a top padding, margin or offset, the computed numbers and the style rules that set them (sheet and rule number, the selector with class names and ids replaced and attribute values dropped, the property values, the media condition). Numbers and property values only; no text or addresses.
object LayoutProbe {
    // The heavy reads (style rules, layers) run three times per tap only: each one costs the page a few hundred milliseconds.
    fun script(heavy: Boolean): String = SCRIPT.replace("HEAVYFLAG", if (heavy) "1" else "0")

    const val SCRIPT = """(function(){try{var T0=performance.now();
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
var ae=document.activeElement,fv="-";
try{fv=ae&&ae.matches(":focus-visible")?1:0;}catch(z){}
r.push("ae="+(ae?ae.tagName.toLowerCase():"-")+" fv="+fv+" hf="+(document.hasFocus()?1:0));
var se=document.scrollingElement;
r.push("scr="+n(window.scrollX)+","+n(window.scrollY)+" se="+n(se&&se.scrollTop));
var chain=[];
function walk(q,tag){var k=0;while(q&&q!==document.documentElement&&k<14){if(q.scrollTop||q.scrollLeft){var c=getComputedStyle(q);chain.push(tag+":"+q.tagName.toLowerCase()+" st="+n(q.scrollTop)+" sl="+n(q.scrollLeft)+" sh="+q.scrollHeight+" ch="+q.clientHeight+" ov="+c.overflowY);}q=q.parentElement;k++;}}
var le=document.elementsFromPoint?document.elementsFromPoint(x,Math.round(innerHeight*0.18)):[];
walk(le[0],"pt");walk(ae,"ae");
r.push("sc=["+chain.join(" | ")+"]");
var tf=[],q2=le[0],k2=0;
while(q2&&q2!==document.documentElement&&k2<14){var cs=getComputedStyle(q2);if(cs.transform!=="none")tf.push(q2.tagName.toLowerCase()+":"+cs.transform.replace(/[^0-9.,() -]/g,"").slice(0,48));q2=q2.parentElement;k2++;}
r.push("tf=["+tf.join(" | ")+"]");
r.push("mq=h"+(matchMedia("(hover: hover)").matches?1:0)+" c"+(matchMedia("(pointer: coarse)").matches?1:0)+" scr="+screen.width+"x"+screen.height);
var zq=le[0],zh=0,zl=null;
while(zq&&zh<10){var zp=zq.parentElement;if(zp&&zp.children.length>=5){zl=zp;break;}zq=zp;zh++;}
if(zl){var zL=[],zk=zl.children;for(var zi=0;zi<zk.length&&zi<10;zi++){var zb=zk[zi].getBoundingClientRect(),zc=getComputedStyle(zk[zi]);var ex="";if(zi<3){var ze=zk[zi],at=[],sty=[],ai;for(ai=0;ai<ze.attributes.length&&ai<8;ai++){var an=ze.attributes[ai].name;if(an!=="class"&&an!=="id")at.push(an);}
if(ze.style){for(ai=0;ai<ze.style.length&&ai<12;ai++)sty.push(ze.style[ai]);}
ex=" mt="+zc.marginTop+" pt="+zc.paddingTop+" ct="+zc.top+" tf="+(zc.transform==="none"?0:1)+" l="+n(zb.left)+" w="+n(zb.width)+" tl="+(ze.textContent||"").length+" cc="+ze.childElementCount+" at=["+at.join(",")+"] st=["+sty.join(",")+"]";}
zL.push(zk[zi].tagName.toLowerCase()+"@"+n(zb.top)+"/"+n(zb.height)+" d="+zc.display+" p="+zc.position+" ov="+zc.overflowY+" h="+zc.height+" mh="+zc.maxHeight+" o="+zc.opacity+" td="+zc.transitionDuration+" an="+(zc.animationName==="none"?0:1)+ex);}
r.push("rows["+zh+","+zk.length+"]="+zL.join(" | "));
var up=[],uq=zl,uk=0;while(uq&&uq!==document.body&&uk<5){var ub=uq.getBoundingClientRect(),uc=getComputedStyle(uq);up.push(uq.tagName.toLowerCase()+"@"+n(ub.top)+"/"+n(ub.height)+" pt="+uc.paddingTop+" mt="+uc.marginTop+" p="+uc.position+" d="+uc.display+" gap="+uc.rowGap+" ov="+uc.overflowY+" st="+n(uq.scrollTop)+" cc="+uq.children.length);uq=uq.parentElement;uk++;}
r.push("up="+up.join(" | "));}else{r.push("rows=none");}
var dfl=function(q){var o=[],ai,at=q.attributes;for(ai=0;ai<at.length&&o.length<12;ai++){var nm=at[ai].name;if(nm.indexOf("data-")===0){var vv=at[ai].value;o.push(nm+"="+(vv.length<=12&&!/[^a-z0-9-]/i.test(vv)?vv:"len"+vv.length));}}return q.tagName.toLowerCase()+"{"+o.join(",")+"}";};
var fl=[],fq=le[0],fk=0;while(fq&&fk<16){fl.push(dfl(fq));fq=fq.parentElement;fk++;}
r.push("flags=["+fl.join(" | ")+"]");
var bc=document.body?document.body.children:[],bl=[];for(i=0;i<bc.length&&i<8;i++)bl.push(dfl(bc[i]));
r.push("bodyc["+bc.length+"]=["+bl.join(" | ")+"]");
var ev="-";try{var ee=document.createElement("div");ee.style.cssText="position:fixed;visibility:hidden;pointer-events:none;top:0;left:0;width:0;height:0;padding-top:env(safe-area-inset-top);padding-bottom:env(safe-area-inset-bottom)";document.documentElement.appendChild(ee);var ec=getComputedStyle(ee);ev=ec.paddingTop+"/"+ec.paddingBottom;document.documentElement.removeChild(ee);}catch(x){ev="failed";}
r.push("env="+ev);
var vm=document.querySelectorAll("meta[name=viewport]"),vs=[];for(i=0;i<vm.length&&i<3;i++)vs.push((vm[i].getAttribute("content")||"").replace(/[^A-Za-z0-9=,. -]/g,"?").slice(0,100));
r.push("vpm["+vm.length+"]="+(vs.join(" | ")||"none"));
var sp=[];try{var sq=["selector(:has(*))","(container-type:inline-size)","(height:1dvh)","(color:color-mix(in srgb,red,blue))","(inset-block:0)","(text-wrap:balance)","(animation-timeline:scroll())","(field-sizing:content)","selector(:popover-open)","(anchor-name:--a)","(view-transition-name:a)","(display:grid)"];for(i=0;i<sq.length;i++)sp.push(CSS.supports(sq[i])?1:0);}catch(x){sp=["failed"];}
var ub=[],ua=navigator.userAgentData;if(ua){for(i=0;i<ua.brands.length&&i<6;i++)ub.push(String(ua.brands[i].brand).replace(/[^A-Za-z0-9. \/-]/g,"?").slice(0,24)+"/"+ua.brands[i].version);ub.push("m"+(ua.mobile?1:0));}
r.push("sup="+sp.join("")+" lay="+(typeof CSSLayerBlockRule)+" uad="+(ub.join(",")||"none"));
var CP="--df-chrome-bar-height",cvs=[];try{var cq=[document.documentElement,le[0]];for(i=0;i<cq.length;i++){if(!cq[i])continue;var cvv=getComputedStyle(cq[i]).getPropertyValue(CP);cvs.push(cvv===""?"unset":cvv.trim().replace(/[^A-Za-z0-9.(),% -]/g,"?").slice(0,40));}cvs.push("inl="+(document.documentElement.style.getPropertyValue(CP)||"-")+"/"+(document.body?document.body.style.getPropertyValue(CP)||"-":"-"));}catch(x){cvs=["failed"];}
r.push("cv="+cvs.join(" | "));
if(HEAVYFLAG===1){
var PP=["padding-top","padding","padding-block-start","padding-block","margin-top","margin","margin-block-start","margin-block","top","inset","inset-block-start","transform","translate"];
var cl=function(q){var t=q.replace(/\[[^\]]*\]/g,function(m){var e=m.indexOf("=");return e<0?m:m.slice(0,e)+"]";});return t.replace(/\.[A-Za-z_][\w-]*/g,".c").replace(/#[A-Za-z_][\w-]*/g,"#i").slice(0,110);};
var cand=[],nrs=0,ro=0,ly=[],pd=[],decl=[];
var col=function(rs,cond,sh){for(var ri=0;ri<rs.length&&nrs<30000;ri++){nrs++;var ru=rs[ri];if(ru.selectorText!==undefined){var d=[];for(var pi=0;pi<PP.length;pi++){var vv=ru.style.getPropertyValue(PP[pi]);if(vv)d.push((ru.style.getPropertyPriority(PP[pi])?"!":"")+PP[pi]+":"+vv.slice(0,60));}var cv2=ru.style.getPropertyValue(CP);if(cv2&&decl.length<12)decl.push(sh+"."+ri+" "+cl(ru.selectorText)+" {"+cv2.replace(/[^A-Za-z0-9.(),% -]/g,"?").slice(0,60)+"}"+(cond?" @"+cond:""));if(d.length)cand.push([sh+"."+ri,ru.selectorText,d.join(";"),cond]);}else if(ru.syntax!==undefined&&ru.name===CP){decl.push(sh+"."+ri+" @property syntax="+String(ru.syntax).slice(0,20)+" init="+String(ru.initialValue).slice(0,30));}else if(ru.cssRules){var go=true;if(ru.media){try{go=window.matchMedia(ru.media.mediaText).matches;}catch(x){}}var cn=ru.conditionText!==undefined?ru.conditionText:(ru.media?ru.media.mediaText:(Object.prototype.toString.call(ru)==="[object CSSLayerBlockRule]"?"layer:"+String(ru.name||"anon").slice(0,24):""));if(go)col(ru.cssRules,((cond?cond+" ":"")+cn).slice(0,70),sh);}}};
var sts=[].slice.call(document.styleSheets).concat(document.adoptedStyleSheets||[]),si;
for(si=0;si<sts.length;si++){var rl=null;try{rl=sts[si].cssRules;}catch(x){ro++;continue;}if(sts[si].disabled)continue;var ln=[];for(var lj=0;lj<rl.length&&ln.length<6;lj++){var lt=Object.prototype.toString.call(rl[lj]);if(lt==="[object CSSLayerStatementRule]")ln.push("s:"+[].slice.call(rl[lj].nameList).join(">").slice(0,70));else if(lt==="[object CSSLayerBlockRule]")ln.push("b:"+String(rl[lj].name||"anon").slice(0,24));}ly.push(si+":"+rl.length+(ln.length?"["+ln.join(" ")+"]":""));col(rl,"",String(si));}
var tst=function(el,out){for(var ci=0;ci<cand.length&&out.length<16;ci++){var ok=false;try{ok=el.matches(cand[ci][1]);}catch(x){}if(ok)out.push(cand[ci][0]+" "+cl(cand[ci][1])+" {"+cand[ci][2]+"}"+(cand[ci][3]?" @"+cand[ci][3]:""));}};
var pk=0,pe=le[0],pf=null;
while(pe&&pk<10&&pd.length<3){var pc=getComputedStyle(pe),pt=parseFloat(pc.paddingTop)||0,mt=parseFloat(pc.marginTop)||0;if(pt>0||mt>0||(pc.position!=="static"&&pc.top!=="auto")){var po=[],pin=[],pj;tst(pe,po);for(pj=0;pj<PP.length;pj++){var iv=pe.style.getPropertyValue(PP[pj]);if(iv)pin.push(PP[pj]+":"+iv.slice(0,40));}if(pc.position==="fixed"&&!pf)pf=pe;pd.push(pe.tagName.toLowerCase()+"@"+pk+" pt="+pt+" mt="+mt+" top="+pc.top+" pos="+pc.position+" tf="+pc.transform.slice(0,40)+" inl=["+pin.join(";")+"] rules=["+po.join(" ; ")+"]");}pe=pe.parentElement;pk++;}
r.push("lay sheets="+sts.length+" ro="+ro+" cand="+cand.length+" ["+ly.join(" ")+"]");
r.push("pad ["+pd.join(" || ")+"]");
var ab=[];if(pf){var fc=pf.children;for(i=0;i<fc.length&&ab.length<2;i++){var cs=getComputedStyle(fc[i]);if(cs.position==="absolute"){var ao=[];tst(fc[i],ao);ab.push(fc[i].tagName.toLowerCase()+"#"+i+" top="+cs.top+" h="+cs.height+" rules=["+ao.join(" ; ")+"]");}}}
r.push("abs=["+ab.join(" || ")+"]");
r.push("decl=["+decl.join(" ; ")+"]");
}
r.push("ms="+Math.round(performance.now()-T0));
return r.join(" ; ");}catch(e){return "probe failed";}})();"""
}
