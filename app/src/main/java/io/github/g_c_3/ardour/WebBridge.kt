package io.github.g_c_3.ardour

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import org.json.JSONException
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Locale

// Web Share and speech reading for pages (DECISIONS.md 216): `navigator.share`, `navigator.canShare` and `speechSynthesis`,
// which the system WebView lacks, are made by a document-start script that talks to the app through one message listener.
// Both parts are optional (Settings > Browsing), checked with `isFeatureSupported` at each use, and not part of the launch gate.
// A page can only ask: sharing opens the system share sheet, where the user picks the target, and needs a tap on the page;
// reading aloud needs a tap on the page once. Every message is checked here (origin, size, shape); the page is untrusted.
// No connection of Ardour's own: the system speech service does the speaking and may use its own network, outside Ardour's
// control, like voice search (DECISIONS.md 117).
object WebBridge {
    // The page-side object has a name made fresh for each run, and the script removes it from the page's window after taking it.
    private val objectName = "_" + ByteArray(6).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    private val main = Handler(Looper.getMainLooper())
    private var lastShare = 0L
    private var lastInstall = 0L

    // Set by the browser screen: handles an install request from the page the user is looking at; true when it was handed to the launcher.
    var installHandler: ((Any) -> Boolean)? = null
    private var applied: String? = null

    private fun signature(context: Context) =
        "${Prefs.get(context, Prefs.WEB_SHARE, true)}${Prefs.get(context, Prefs.WEB_SPEECH, true)}${Prefs.get(context, Prefs.INSTALL_PROMPT, false)}${Prefs.get(context, Prefs.DOWNLOADS, true)}${Prefs.get(context, Prefs.DIAG_NO_PAGE_SCRIPTS)}"

    fun changed(context: Context) = applied != null && applied != signature(context)

    // The engine-facing part (the listener and the script) lives in EngineAdapter, which calls these.
    fun markApplied(context: Context) {
        applied = signature(context)
    }

    val name: String get() = objectName

    // The page-side function that reads a page-made file for Save (DECISIONS.md 303); only the script and the app know its name.
    private val saveName = "_" + ByteArray(6).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    // The call that holds ("h") or sends ("s") the page's blob; the address is quoted as a script string.
    fun saveCall(mode: String, token: String, url: String): String =
        "(function(){try{return window[" + JSONObject.quote(saveName) + "](" + JSONObject.quote(mode) + "," + JSONObject.quote(token) + "," + JSONObject.quote(url) + ");}catch(e){return null;}})();"

    // `owner` is the page view that sent the message, as an opaque token; `reply` sends text back to the sending frame.
    fun handle(context: Context, data: String?, origin: Uri, owner: Any, reply: (String) -> Unit) {
        val host = origin.host
        val secure = origin.scheme == "https" || (origin.scheme == "http" && (host == "localhost" || host == "127.0.0.1"))
        if (!secure || data == null || data.length > 150_000) return
        val o = try {
            JSONObject(data)
        } catch (_: JSONException) {
            return // not from the script
        }
        Trace.log("BRIDGE", "message t=${o.optString("t")} scheme=${origin.scheme}")
        main.post {
            when (o.optString("t")) {
                "share" -> if (Prefs.get(context, Prefs.WEB_SHARE, true)) share(context, o, reply)
                "speak" -> if (Prefs.get(context, Prefs.WEB_SPEECH, true)) speak(context, owner, o, reply)
                "cancel" -> if (Prefs.get(context, Prefs.WEB_SPEECH, true)) cancelAll("canceled")
                "install" -> if (Prefs.get(context, Prefs.INSTALL_PROMPT, false)) install(owner, o, reply)
                "save" -> if (Prefs.get(context, Prefs.DOWNLOADS, true)) Downloads.chunk(context, o, origin)
            }
        }
    }

    private fun answer(reply: (String) -> Unit, type: String, id: Int, status: String) {
        reply(JSONObject().put("t", type).put("id", id).put("s", status).toString())
    }

    // ---- Install (DECISIONS.md 269) ----

    // The page called `prompt()` on the event the script made: the same Pin to home as the menu row, after a tap on the page. The
    // answer says the request reached the launcher, not that the user accepted Android's own dialog.
    private fun install(owner: Any, o: JSONObject, reply: (String) -> Unit) {
        val id = o.optInt("id")
        val now = SystemClock.elapsedRealtime()
        if (now - lastInstall < 1500L) return answer(reply, "install", id, "no")
        lastInstall = now
        val ok = installHandler?.invoke(owner) == true
        Trace.log("BRIDGE", "install handed=$ok")
        answer(reply, "install", id, if (ok) "ok" else "no")
    }

    // ---- Share ----

    private fun share(context: Context, o: JSONObject, reply: (String) -> Unit) {
        val id = o.optInt("id")
        val now = SystemClock.elapsedRealtime()
        if (now - lastShare < 1500L) return answer(reply, "share", id, "no")
        lastShare = now
        val title = o.optString("title").take(300)
        val text = o.optString("text").take(4000)
        val url = o.optString("url").take(2000)
        if (url.isNotEmpty() && Uri.parse(url).scheme.let { it != "http" && it != "https" }) return answer(reply, "share", id, "no")
        val body = listOf(text, url).filter { it.isNotEmpty() }.joinToString("\n")
        if (title.isEmpty() && body.isEmpty()) return answer(reply, "share", id, "no")
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, body)
        val chooser = Intent.createChooser(send, null)
        if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(chooser)
            answer(reply, "share", id, "ok")
        } catch (_: ActivityNotFoundException) {
            answer(reply, "share", id, "no")
        }
    }

    // ---- Speech ----

    private class Say(val owner: Any, val reply: (String) -> Unit, val jsId: Int, var left: Int, var started: Boolean)

    private var tts: TextToSpeech? = null
    private var ready = false
    private var counter = 0
    private val waiting = ArrayList<(TextToSpeech) -> Unit>()
    private val says = HashMap<String, Say>()

    private val progress = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            val key = utteranceId?.substringBefore(':') ?: return
            Trace.log("BRIDGE", "engine start")
            main.post {
                val say = says[key] ?: return@post
                if (!say.started) {
                    say.started = true
                    answer(say.reply, "ev", say.jsId, "start")
                }
            }
        }

        override fun onDone(utteranceId: String?) {
            val key = utteranceId?.substringBefore(':') ?: return
            Trace.log("BRIDGE", "engine done")
            main.post {
                val say = says[key] ?: return@post
                say.left--
                if (say.left <= 0) {
                    says.remove(key)
                    answer(say.reply, "ev", say.jsId, "end")
                }
            }
        }

        @Suppress("OVERRIDE_DEPRECATION")
        override fun onError(utteranceId: String?) = failed(utteranceId)

        override fun onError(utteranceId: String?, errorCode: Int) = failed(utteranceId)

        private fun failed(utteranceId: String?) {
            val key = utteranceId?.substringBefore(':') ?: return
            Trace.log("BRIDGE", "engine error")
            main.post {
                val say = says.remove(key) ?: return@post
                answer(say.reply, "ev", say.jsId, "error")
            }
        }
    }

    private fun withEngine(context: Context, then: (TextToSpeech) -> Unit) {
        if (ready) {
            tts?.let(then)
            return
        }
        waiting.add(then)
        if (tts != null) return
        tts = TextToSpeech(context.applicationContext) { status ->
            main.post {
                val engine = tts
                if (status == TextToSpeech.SUCCESS && engine != null) {
                    ready = true
                    engine.setOnUtteranceProgressListener(progress)
                    waiting.forEach { it(engine) }
                } else {
                    cancelAll("error")
                    tts?.shutdown()
                    tts = null
                }
                waiting.clear()
            }
        }
    }

    private fun speak(context: Context, owner: Any, o: JSONObject, reply: (String) -> Unit) {
        val id = o.optInt("id")
        val text = o.optString("text").take(100_000)
        if (text.isBlank()) return answer(reply, "ev", id, "end")
        if (says.size >= 20) return answer(reply, "ev", id, "error")
        val tag = o.optString("lang").take(35).ifEmpty { Locale.getDefault().toLanguageTag() }
        val rate = o.optDouble("rate", 1.0).coerceIn(0.1, 4.0).toFloat()
        val pitch = o.optDouble("pitch", 1.0).coerceIn(0.1, 2.0).toFloat()
        val volume = o.optDouble("volume", 1.0).coerceIn(0.0, 1.0).toFloat()
        val key = "a${++counter}"
        val longest = (TextToSpeech.getMaxSpeechInputLength() - 1).coerceIn(500, 3900)
        val chunks = chunk(text, longest)
        Trace.log("BRIDGE", "speak chars=${text.length} chunks=${chunks.size} lang=$tag")
        says[key] = Say(owner, reply, id, chunks.size, false)
        withEngine(context) { engine ->
            if (engine.setLanguage(Locale.forLanguageTag(tag)) < TextToSpeech.LANG_AVAILABLE) engine.setLanguage(Locale.getDefault())
            engine.setSpeechRate(rate)
            engine.setPitch(pitch)
            val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume) }
            chunks.forEachIndexed { i, part -> engine.speak(part, TextToSpeech.QUEUE_ADD, params, "$key:$i") }
        }
    }

    // Pieces no longer than `limit`, cut at a space or a full stop where there is one.
    fun chunk(text: String, limit: Int): List<String> {
        val out = ArrayList<String>()
        var rest = text.trim()
        while (rest.length > limit) {
            var cut = rest.lastIndexOf(". ", limit)
            if (cut < limit / 2) cut = rest.lastIndexOf(' ', limit)
            if (cut < limit / 2) cut = limit
            out.add(rest.substring(0, cut + 1).trim())
            rest = rest.substring(cut + 1).trim()
        }
        if (rest.isNotEmpty()) out.add(rest)
        return out
    }

    private fun cancelAll(status: String) {
        Trace.log("BRIDGE", "stop says=${says.size} status=$status engine=${tts != null}")
        tts?.stop()
        val all = says.values.toList()
        says.clear()
        for (say in all) answer(say.reply, "ev", say.jsId, status)
    }

    // A page starts loading: its reading stops (DECISIONS.md 216).
    fun stopSpeaking(owner: Any) {
        if (says.values.any { it.owner === owner }) cancelAll("canceled")
    }

    // Another tab becomes the open one: reading that belongs to any other page stops (DECISIONS.md 218).
    fun stopSpeakingExcept(owner: Any) {
        Trace.log("BRIDGE", "tab change says=${says.size}")
        if (says.values.any { it.owner !== owner }) cancelAll("canceled")
    }

    // The app leaves the screen: reading stops and the speech service is let go.
    fun release() {
        Trace.log("BRIDGE", "app left the screen engine=${tts != null} says=${says.size}")
        if (tts == null) return
        cancelAll("canceled")
        tts?.shutdown()
        tts = null
        ready = false
        waiting.clear()
    }

    // ---- The page side ----

    fun script(share: Boolean, speech: Boolean, install: Boolean, save: Boolean): String {
        val sb = StringBuilder(HEAD.replace("%N%", objectName))
        if (save) sb.append(SAVE.replace("%S%", saveName))
        if (share) sb.append(SHARE)
        if (speech) sb.append(SPEECH)
        if (install) sb.append(INSTALL)
        sb.append("})();")
        return sb.toString()
    }

    private const val HEAD = """(function(){
var B=window["%N%"];
if(!B||!B.postMessage)return;
try{delete window["%N%"];}catch(x){B.hidden=false;}
var n=0,sh={},sp={},ins={};
function act(){var u=navigator.userActivation;return !u||u.isActive;}
function ever(){var u=navigator.userActivation;return !u||u.hasBeenActive;}
function send(o){B.postMessage(JSON.stringify(o));}
var nat=new WeakMap(),ts=Function.prototype.toString;
function mask(f,k){nat.set(f,"function "+k+"() { [native code] }");try{Object.defineProperty(f,"name",{value:k,configurable:true});}catch(x){return;}}
function def(o,k,v,hid){if(typeof v==="function")mask(v,k);try{Object.defineProperty(o,k,{value:v,writable:true,configurable:true,enumerable:!hid});}catch(x){return;}}
def(Function.prototype,"toString",function(){var r=nat.get(this);return r!==undefined?r:ts.call(this);},true);
function fire(u,t,e){try{u.dispatchEvent(e||new Event(t));}catch(x){return;}}
B.onmessage=function(ev){var m;try{m=JSON.parse(ev.data);}catch(x){return;}
if(m.t==="share"){var p=sh[m.id];delete sh[m.id];if(p){if(m.s==="ok")p.ok();else p.no(new DOMException("Share was not completed","AbortError"));}}
else if(m.t==="install"){var q=ins[m.id];delete ins[m.id];if(q)q(m.s==="ok"?{outcome:"accepted",platform:"web"}:{outcome:"dismissed",platform:""});}
else if(m.t==="ev"){var u=sp[m.id];if(!u)return;if(m.s==="start"){fire(u,"start");return;}delete sp[m.id];
if(m.s==="end"){fire(u,"end");return;}var e=new Event("error");e.error=m.s==="canceled"?"canceled":"synthesis-failed";fire(u,"error",e);}};
"""

    // A file the page makes itself (DECISIONS.md 303). Held at the offer, because pages often revoke the address at once; sent to the
    // app in pieces of 90,000 bytes after the owner taps Save. Reads only the address the engine reported as offered.
    private const val SAVE = """
var held={},names={},types={};
try{var oc=URL.createObjectURL;def(URL,"createObjectURL",function(o){var u=oc.apply(URL,arguments);try{if(o&&o.type)types[u]=o.type;}catch(x){return u;}return u;},true);}catch(x){}
try{var ck=HTMLAnchorElement.prototype.click;def(HTMLAnchorElement.prototype,"click",function(){try{if(this.download&&this.href&&this.href.indexOf("blob:")===0)names[this.href]=this.download;}catch(x){}return ck.apply(this,arguments);},true);}catch(x){}
try{document.addEventListener("click",function(e){try{var a=e.target&&e.target.closest?e.target.closest("a[download]"):null;if(a&&a.href&&a.href.indexOf("blob:")===0)names[a.href]=a.download;}catch(x){return;}},true);}catch(x){}
def(window,"%S%",function(m,tok,u){
try{
if(m==="i"){return {n:names[u]||"",y:types[u]||""};}
if(m==="h"){fetch(u).then(function(r){return r.blob();}).then(function(b){held[u]=b;}).catch(function(){});return;}
var go=function(b){var size=b.size,pos=0,i=0,CH=90000;
(function next(){var fr=new FileReader();
fr.onload=function(){var d=String(fr.result),c=d.indexOf(",");pos+=CH;var last=pos>=size;
send({t:"save",k:tok,i:i++,d:d.substring(c+1),l:last});if(!last)setTimeout(next,0);};
fr.onerror=function(){send({t:"save",k:tok,e:"read"});};
fr.readAsDataURL(b.slice(pos,pos+CH));})();};
var b=held[u];delete held[u];
if(b){go(b);}else{fetch(u).then(function(r){return r.blob();}).then(go).catch(function(){send({t:"save",k:tok,e:"fetch"});});}
}catch(x){send({t:"save",k:tok,e:"script"});}
},true);
"""

    private const val SHARE = """
function clean(d){if(!d||typeof d!=="object")return null;if(d.files&&d.files.length)return null;var o={},has=false;
["title","text","url"].forEach(function(k){if(d[k]!==undefined&&d[k]!==null){o[k]=String(d[k]);if(o[k])has=true;}});
if(o.url){try{var u=new URL(o.url,location.href);if(u.protocol!=="http:"&&u.protocol!=="https:")return null;o.url=u.href;}catch(x){return null;}}
return has?o:null;}
if(!("share" in navigator)){
def(Navigator.prototype,"canShare",function(d){return !!clean(d);});
def(Navigator.prototype,"share",function(d){var o=clean(d);
if(!o)return Promise.reject(new TypeError("Nothing to share"));
if(!act())return Promise.reject(new DOMException("Sharing needs a tap on the page","NotAllowedError"));
return new Promise(function(ok,no){var id=++n;sh[id]={ok:ok,no:no};o.t="share";o.id=id;send(o);});});}
"""

    // The engine fires no `beforeinstallprompt` (the property exists in WebView 158, nothing fires it: trace of 3.1.7, DECISIONS.md
    // 269). In the top frame of an https page that links a manifest, and unless the engine fired a real one first: made once, after
    // load. `prompt()` needs a tap.
    private const val INSTALL = """
if(window===window.top&&location.protocol==="https:"){
var got=false;
window.addEventListener("beforeinstallprompt",function(v){if(v.isTrusted)got=true;},true);
var go=function(){
if(got)return;
if(!document.querySelector('link[rel~="manifest"]'))return;
var used=false,res,ch=new Promise(function(r){res=r;});
var e=new Event("beforeinstallprompt",{cancelable:true});
def(e,"platforms",["web"],true);
def(e,"userChoice",ch,true);
def(e,"prompt",function(){if(used)return Promise.reject(new DOMException("prompt() may only be called once","InvalidStateError"));
if(!act())return Promise.reject(new DOMException("prompt() needs a tap on the page","NotAllowedError"));
used=true;return new Promise(function(ok){var id=++n;ins[id]=function(v){res(v);ok(v);};send({t:"install",id:id});});},true);
fire(window,"beforeinstallprompt",e);};
var when=function(){setTimeout(go,300);};
if(document.readyState==="complete")when();else window.addEventListener("load",when);}
"""

    private const val SPEECH = """
var has=false;try{has=!!window.speechSynthesis&&window.speechSynthesis.getVoices().length>0;}catch(x){has=false;}
if(!has){
if(typeof SpeechSynthesisUtterance==="undefined"){
def(window,"SpeechSynthesisUtterance",function(t){var h={};this.text=t===undefined?"":String(t);this.lang="";this.voice=null;this.volume=1;this.pitch=1;this.rate=1;
this.addEventListener=function(k,f){(h[k]=h[k]||[]).push(f);};
this.removeEventListener=function(k,f){h[k]=(h[k]||[]).filter(function(g){return g!==f;});};
this.dispatchEvent=function(e){var f=this["on"+e.type];if(f)f.call(this,e);(h[e.type]||[]).slice().forEach(function(g){g.call(this,e);},this);return true;};});}
var voice={voiceURI:"default",name:"Default",lang:navigator.language||"en-US",localService:true,"default":true};
var synth={get speaking(){return Object.keys(sp).length>0;},get pending(){return false;},get paused(){return false;},
speak:function(u){if(!u)return;if(!ever()){Promise.resolve().then(function(){var e=new Event("error");e.error="not-allowed";fire(u,"error",e);});return;}
var id=++n;sp[id]=u;send({t:"speak",id:id,text:String(u.text||""),lang:String(u.lang||(u.voice&&u.voice.lang)||navigator.language||""),rate:u.rate,pitch:u.pitch,volume:u.volume});},
cancel:function(){send({t:"cancel"});},pause:function(){},resume:function(){},
getVoices:function(){return [voice];},onvoiceschanged:null,addEventListener:function(){},removeEventListener:function(){}};
["speak","cancel","pause","resume","getVoices","addEventListener","removeEventListener"].forEach(function(k){mask(synth[k],k);});
def(window,"speechSynthesis",synth);}
"""
}
