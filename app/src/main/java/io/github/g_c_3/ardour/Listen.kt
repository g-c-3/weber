package io.github.g_c_3.ardour

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

// Listen (DECISIONS.md 221): the open page's main text, found by the Reader's finder, read aloud through the phone's speech
// service, one block at a time, with pause, skip and speed. Ardour owns it, so it also owns when it stops: when the page starts
// loading, when another tab opens, when the app leaves the screen. No connection of Ardour's own; the speech service may use the
// network for some voices, outside Ardour's control, like voice search (DECISIONS.md 117). Nothing is stored but the speed.
object Listen {
    enum class Phase { IDLE, PREPARING, PLAYING, PAUSED }

    val SPEEDS = floatArrayOf(0.8f, 1f, 1.25f, 1.5f, 2f)

    var phase = Phase.IDLE
        private set
    var index = 0
        private set
    var total = 0
        private set

    // Called after every change, on the main thread.
    var onChange: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var items: List<String> = emptyList()
    private var owner: Any? = null
    private var locale: Locale = Locale.getDefault()
    private var speedIndex = 1

    fun speed(context: Context): Float {
        speedIndex = Prefs.getInt(context, Prefs.LISTEN_SPEED, 1).coerceIn(0, SPEEDS.size - 1)
        return SPEEDS[speedIndex]
    }

    fun speedLabel(context: Context): String {
        val s = speed(context)
        return (if (s == s.toInt().toFloat()) s.toInt().toString() else s.toString().trimEnd('0')) + "×"
    }

    // `who` is the tab being read, an opaque token; `pageLanguage` is the page's own language tag, or empty.
    fun start(context: Context, article: Article, pageLanguage: String, who: Any) {
        stop()
        WebBridge.release()
        val list = ArrayList<String>()
        if (article.title.isNotBlank()) list.add(article.title.trim())
        for (b in article.blocks) if (b.kind in "123pql") list.addAll(WebBridge.chunk(b.text, 3500))
        if (list.isEmpty()) return
        items = list
        owner = who
        index = 0
        total = list.size
        locale = if (pageLanguage.isNotBlank()) Locale.forLanguageTag(pageLanguage) else Locale.getDefault()
        phase = Phase.PREPARING
        speed(context)
        changed()
        tts = TextToSpeech(context.applicationContext) { status ->
            main.post {
                val engine = tts
                if (phase != Phase.PREPARING || engine == null) return@post
                if (status != TextToSpeech.SUCCESS) {
                    stop()
                    return@post
                }
                engine.setOnUtteranceProgressListener(progress)
                if (engine.setLanguage(locale) < TextToSpeech.LANG_AVAILABLE) engine.setLanguage(Locale.getDefault())
                phase = Phase.PLAYING
                speakCurrent(context)
            }
        }
    }

    private val progress = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit

        override fun onDone(utteranceId: String?) {
            main.post {
                if (phase == Phase.PLAYING && utteranceId == "L$index") {
                    index++
                    if (index >= total) stop() else speakCurrent(null)
                }
            }
        }

        @Suppress("OVERRIDE_DEPRECATION")
        override fun onError(utteranceId: String?) {
            main.post { if (phase == Phase.PLAYING && utteranceId == "L$index") stop() }
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            main.post { if (phase == Phase.PLAYING && utteranceId == "L$index") stop() }
        }
    }

    private var lastContext: Context? = null

    private fun speakCurrent(context: Context?) {
        if (context != null) lastContext = context
        val engine = tts ?: return
        if (index !in items.indices) return stop()
        engine.setSpeechRate(lastContext?.let { speed(it) } ?: 1f)
        engine.speak(items[index], TextToSpeech.QUEUE_FLUSH, null, "L$index")
        changed()
    }

    fun pause() {
        if (phase != Phase.PLAYING) return
        phase = Phase.PAUSED
        tts?.stop()
        changed()
    }

    fun resume() {
        if (phase != Phase.PAUSED) return
        phase = Phase.PLAYING
        speakCurrent(null)
    }

    // One block back or forward; the first block restarts rather than going before it.
    fun skip(delta: Int) {
        if (phase != Phase.PLAYING && phase != Phase.PAUSED) return
        index = (index + delta).coerceIn(0, total - 1)
        if (phase == Phase.PLAYING) speakCurrent(null) else changed()
    }

    fun cycleSpeed(context: Context) {
        speed(context)
        speedIndex = (speedIndex + 1) % SPEEDS.size
        Prefs.setInt(context, Prefs.LISTEN_SPEED, speedIndex)
        if (phase == Phase.PLAYING) speakCurrent(context) else changed()
    }

    fun stop() {
        if (phase == Phase.IDLE) return
        tts?.stop()
        tts?.shutdown()
        tts = null
        phase = Phase.IDLE
        owner = null
        items = emptyList()
        index = 0
        total = 0
        changed()
    }

    // Another tab became the open one: reading that belongs to a different tab stops.
    fun stopUnless(who: Any) {
        if (phase != Phase.IDLE && owner !== who) stop()
    }

    private fun changed() {
        onChange?.invoke()
    }
}
