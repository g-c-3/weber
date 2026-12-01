package io.github.g_c_3.ardour

import android.content.Context
import org.json.JSONObject

// Element hiding (DECISIONS.md 199, 200): the empty ad slots and ad boxes a blocked request leaves behind. EasyList's generic
// hiding selectors (assets/blocklists/hide.txt, from tools/make_hide.py) are put in a style sheet by a script that the engine
// runs when a page's document is created, before the page's own scripts. The sheet is adopted by the document, so no element
// is added to the page, and only the top frame gets it. Nothing is read from the page and nothing leaves it.
//
// The script holds the site choices of the moment (the default, and the hosts that have a choice of their own), so it is
// built again whenever one changes (EngineAdapter.refreshHiding). Hiding is on where ad blocking is on at the level Strong or
// Extreme; Lite, which keeps to a few ad networks, hides nothing.
object ElementHiding {
    @Volatile private var quoted: String? = null

    // The selectors as one JavaScript string literal, read once.
    private fun selectors(context: Context): String? {
        quoted?.let { return it }
        return try {
            val lines = context.assets.open("blocklists/hide.txt").bufferedReader().useLines { seq ->
                seq.filter { it.isNotEmpty() && !it.startsWith("# ") }.toList()
            }
            JSONObject.quote(lines.joinToString("\n")).also { quoted = it }
        } catch (e: Exception) {
            null
        }
    }

    private fun hides(context: Context, host: String?): Boolean {
        if (SiteRules.effective(context, host, SiteRules.ADS) != SiteRules.ON) return false
        val level = SiteRules.effective(context, host, SiteRules.ADS_LEVEL)
        return level == SiteRules.STRONG || level == SiteRules.EXTREME
    }

    private fun hostChoices(context: Context): String {
        val hosts = JSONObject()
        for (h in SiteRules.knownHosts(context)) hosts.put(h, if (hides(context, h)) 1 else 0)
        return hosts.toString()
    }

    // The script for every page: null when the list cannot be read. A selector the engine refuses costs only its own group.
    fun script(context: Context): String? {
        val list = selectors(context) ?: return null
        return TEMPLATE.replace("@X@", hostChoices(context)).replace("@G@", if (hides(context, null)) "1" else "0").replace("@S@", list)
    }

    // The rules of named sites (assets/blocklists/hide_sites.txt): one line per domain, its selectors after it. The script of
    // every page would carry all of them to every frame, so they go in a second script whose origin rules are the listed
    // domains: only a page of one of those sites, and its frames, receive it (DECISIONS.md 200).
    class SiteScript(val js: String, val origins: Set<String>)

    @Volatile private var siteData: Pair<String, Set<String>>? = null

    private fun sites(context: Context): Pair<String, Set<String>>? {
        siteData?.let { return it }
        return try {
            val lines = context.assets.open("blocklists/hide_sites.txt").bufferedReader().useLines { seq ->
                seq.filter { it.isNotEmpty() && !it.startsWith("# ") }.toList()
            }
            val origins = HashSet<String>()
            for (line in lines) {
                val domain = line.substringBefore('\t')
                origins.add("https://$domain")
                origins.add("https://*.$domain")
            }
            (JSONObject.quote(lines.joinToString("\n")) to (origins as Set<String>)).also { siteData = it }
        } catch (e: Exception) {
            null
        }
    }

    fun siteScript(context: Context): SiteScript? {
        val data = sites(context) ?: return null
        val js = SITE_TEMPLATE.replace("@X@", hostChoices(context)).replace("@G@", if (hides(context, null)) "1" else "0").replace("@S@", data.first)
        return SiteScript(js, data.second)
    }

    private const val SITE_TEMPLATE = """(function(){try{
if(window.top!==window)return;
var h=location.hostname.toLowerCase().replace(/^www\./,'');
var X=@X@;
var on=Object.prototype.hasOwnProperty.call(X,h)?X[h]:@G@;
if(!on)return;
var D='\n'+@S@;
var sel=[];var p=h;
while(p){var i=D.indexOf('\n'+p+'\t');if(i>=0){var e=D.indexOf('\n',i+1);if(e<0)e=D.length;sel=sel.concat(D.slice(i+p.length+2,e).split('\t'));}var d=p.indexOf('.');if(d<0)break;p=p.slice(d+1);if(p.indexOf('.')<0)break;}
if(!sel.length)return;
var sh=new CSSStyleSheet();
for(var k=0;k<sel.length;k++){try{sh.insertRule(sel[k]+'{display:none!important}',sh.cssRules.length);}catch(e){}}
document.adoptedStyleSheets=document.adoptedStyleSheets.concat([sh]);
}catch(e){}})();"""

    private const val TEMPLATE = """(function(){try{
if(window.top!==window)return;
var h=location.hostname.toLowerCase().replace(/^www\./,'');
var X=@X@;
var on=Object.prototype.hasOwnProperty.call(X,h)?X[h]:@G@;
if(!on)return;
var L=@S@.split('\n');
var sh=new CSSStyleSheet();
function add(a){if(!a.length)return;try{sh.insertRule(a.join(',')+'{display:none!important}',sh.cssRules.length);}catch(e){if(a.length>1){var m=a.length>>1;add(a.slice(0,m));add(a.slice(m));}}}
for(var i=0;i<L.length;i+=150)add(L.slice(i,i+150));
document.adoptedStyleSheets=document.adoptedStyleSheets.concat([sh]);
}catch(e){}})();"""
}
