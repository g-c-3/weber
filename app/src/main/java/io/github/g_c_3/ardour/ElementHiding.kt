package io.github.g_c_3.ardour

import android.content.Context
import org.json.JSONObject

// Element hiding (DECISIONS.md 199): the empty ad slots and ad boxes a blocked request leaves behind. EasyList's generic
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

    // The script for every page: null when the list cannot be read. A selector the engine refuses costs only its own group.
    fun script(context: Context): String? {
        val list = selectors(context) ?: return null
        val hosts = JSONObject()
        for (h in SiteRules.knownHosts(context)) hosts.put(h, if (hides(context, h)) 1 else 0)
        return TEMPLATE.replace("@X@", hosts.toString()).replace("@G@", if (hides(context, null)) "1" else "0").replace("@S@", list)
    }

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
