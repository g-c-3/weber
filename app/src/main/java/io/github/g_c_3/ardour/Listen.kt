package io.github.g_c_3.ardour

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

// Listen (DECISIONS.md 221, 222): the open page's main text, found by the Reader's finder, read aloud through the phone's speech
// service, one block at a time. It pauses and resumes at the word it stopped in, skips by block, starts from a tapped word, and
// runs at any speed from 0.75 to 2. Ardour owns when it stops: a new page in the tab, the tab closing, the end. Another tab
// opening, or the app leaving the screen, only pauses it. No connection of Ardour's own; the speech service may use the network
// for some voices, outside Ardour's control, like voice search (DECISIONS.md 117). The only thing kept is the speed per site.
object Listen {
    enum class Phase { IDLE, PREPARING, PLAYING, PAUSED }

    const val SLOWEST = 0.75f
    const val FASTEST = 2f

    // One spoken block: `block` is its index in the article (-1 for the title), `text` what is read.
    private class Item(val block: Int, val text: String)

    var phase = Phase.IDLE
        private set
    var index = 0
        private set
    var total = 0
        private set
    var speed = 1f
        private set
    var article: Article? = null
        private set

    // The block being read and the character in it where reading stands (where it resumes).
    val currentBlock: Int get() = items.getOrNull(index)?.block ?: -1
    var charPos = 0
        private set

    // Called after every change, on the main thread.
    var onChange: (() -> Unit)? = null

    // Called as reading moves: the block, and the range of the word being said (equal when only the block is known).
    var onMark: ((block: Int, start: Int, end: Int) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ready = false
    private var waiting: (() -> Unit)? = null
    private var items: List<Item> = emptyList()
    private var owner: Any? = null
    private var locale: Locale = Locale.getDefault()
    private var token = 0
    private var pieceStart = 0
    private var pieceEnd = 0

    fun isOwner(who: Any) = phase != Phase.IDLE && owner === who

    // `who` is the tab being read, an opaque token; `pageLanguage` is the page's own language tag, or empty.
    fun start(context: Context, article: Article, pageLanguage: String, who: Any, startSpeed: Float) {
        stop()
        WebBridge.release()
        val list = ArrayList<Item>()
        if (article.title.isNotBlank()) list.add(Item(-1, article.title.trim()))
        article.blocks.forEachIndexed { i, b -> if (b.kind in "123pql") list.add(Item(i, b.text)) }
        if (list.isEmpty()) return
        this.article = article
        items = list
        owner = who
        index = 0
        charPos = 0
        total = list.size
        speed = startSpeed.coerceIn(SLOWEST, FASTEST)
        locale = if (pageLanguage.isNotBlank()) Locale.forLanguageTag(pageLanguage) else Locale.getDefault()
        phase = Phase.PREPARING
        changed()
        ensureEngine(context) {
            if (phase == Phase.PREPARING) {
                phase = Phase.PLAYING
                speakNow()
            }
        }
    }

    private fun ensureEngine(context: Context, then: () -> Unit) {
        if (ready && tts != null) {
            then()
            return
        }
        waiting = then
        if (tts != null) return // still starting
        tts = TextToSpeech(context.applicationContext) { status ->
            main.post {
                val engine = tts ?: return@post
                if (status != TextToSpeech.SUCCESS) {
                    stop()
                    return@post
                }
                ready = true
                engine.setOnUtteranceProgressListener(progress)
                if (engine.setLanguage(locale) < TextToSpeech.LANG_AVAILABLE) engine.setLanguage(Locale.getDefault())
                val next = waiting
                waiting = null
                next?.invoke()
            }
        }
    }

    private val progress = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit

        // The engine says which word it is on: reading resumes from there, and the list view marks it.
        override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
            main.post {
                if (phase != Phase.PLAYING || utteranceId != "L$token") return@post
                charPos = pieceStart + start
                onMark?.invoke(currentBlock, pieceStart + start, pieceStart + end)
            }
        }

        override fun onDone(utteranceId: String?) {
            main.post {
                if (phase != Phase.PLAYING || utteranceId != "L$token") return@post
                val text = items.getOrNull(index)?.text ?: return@post
                if (pieceEnd < text.length) {
                    charPos = pieceEnd
                    speakNow()
                } else {
                    advance()
                }
            }
        }

        @Suppress("OVERRIDE_DEPRECATION")
        override fun onError(utteranceId: String?) {
            main.post { if (phase == Phase.PLAYING && utteranceId == "L$token") stop() }
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            main.post { if (phase == Phase.PLAYING && utteranceId == "L$token") stop() }
        }
    }

    private fun advance() {
        index++
        charPos = 0
        if (index >= items.size) stop() else speakNow()
    }

    // Speaks from `charPos` in the current block, a piece at a time (the engine takes a limited length).
    private fun speakNow() {
        val engine = tts ?: return
        val item = items.getOrNull(index) ?: return stop()
        val text = item.text
        var from = charPos.coerceIn(0, text.length)
        while (from < text.length && text[from].isWhitespace()) from++
        if (from >= text.length) return advance()
        var to = text.length
        if (to - from > PIECE) {
            var cut = text.lastIndexOf(". ", from + PIECE)
            if (cut <= from + PIECE / 2) cut = text.lastIndexOf(' ', from + PIECE)
            if (cut <= from + PIECE / 2) cut = from + PIECE
            to = cut + 1
        }
        pieceStart = from
        pieceEnd = to
        token++
        engine.setSpeechRate(speed)
        engine.speak(text.substring(from, to), TextToSpeech.QUEUE_FLUSH, null, "L$token")
        onMark?.invoke(item.block, from, from)
        changed()
    }

    fun pause() {
        if (phase != Phase.PLAYING) return
        phase = Phase.PAUSED
        tts?.stop()
        changed()
    }

    // Continues at the word where it paused.
    fun resume(context: Context) {
        if (phase != Phase.PAUSED) return
        phase = Phase.PLAYING
        changed()
        ensureEngine(context) { if (phase == Phase.PLAYING) speakNow() }
    }

    // One block back or forward, from its start.
    fun skip(delta: Int) {
        if (phase != Phase.PLAYING && phase != Phase.PAUSED) return
        index = (index + delta).coerceIn(0, total - 1)
        charPos = 0
        if (phase == Phase.PLAYING) speakNow() else {
            onMark?.invoke(currentBlock, 0, 0)
            changed()
        }
    }

    // Reads on from a tapped word of the list view.
    fun seek(context: Context, block: Int, offset: Int) {
        val i = items.indexOfFirst { it.block == block }
        if (i < 0 || phase == Phase.IDLE || phase == Phase.PREPARING) return
        index = i
        charPos = offset
        if (phase == Phase.PAUSED) resume(context) else speakNow()
    }

    // Takes effect from the word being said.
    fun setSpeed(value: Float) {
        speed = value.coerceIn(SLOWEST, FASTEST)
        if (phase == Phase.PLAYING) speakNow() else changed()
    }

    // Another tab opened or the app left the screen: reading pauses where it is. With `release` the speech service is let go too
    // and started again when reading resumes.
    fun suspend(release: Boolean) {
        if (phase == Phase.PLAYING) {
            phase = Phase.PAUSED
            tts?.stop()
        }
        if (release && phase == Phase.PREPARING) return stop()
        if (release) {
            tts?.shutdown()
            tts = null
            ready = false
            waiting = null
        }
        changed()
    }

    // Another tab became the open one: reading that belongs to a different tab pauses.
    fun pauseUnless(who: Any) {
        if (phase != Phase.IDLE && owner !== who) suspend(false)
    }

    // True while `who` is the tab being read aloud (or paused in the middle of it).
    fun ownedBy(who: Any): Boolean = phase != Phase.IDLE && owner === who

    fun tabClosed(who: Any) {
        if (phase != Phase.IDLE && owner === who) stop()
    }

    fun stop() {
        if (phase == Phase.IDLE) return
        token++
        tts?.stop()
        tts?.shutdown()
        tts = null
        ready = false
        waiting = null
        phase = Phase.IDLE
        owner = null
        items = emptyList()
        article = null
        index = 0
        total = 0
        charPos = 0
        changed()
        onMark = null
    }

    private fun changed() {
        onChange?.invoke()
    }

    private const val PIECE = 3500
}

// The speed last used on each site, so a site reads at the speed chosen there the next time; every other site starts at 1.
// Kept only for sites opened outside Shield Mode.
object ListenSpeeds {
    private fun store(context: Context) = context.getSharedPreferences("listen_speeds", Context.MODE_PRIVATE)

    fun get(context: Context, host: String?): Float {
        if (host == null) return 1f
        return store(context).getFloat(host, 1f).coerceIn(Listen.SLOWEST, Listen.FASTEST)
    }

    fun put(context: Context, host: String?, speed: Float) {
        if (host == null) return
        val s = store(context)
        if (s.all.size >= 300 && !s.contains(host)) s.edit().clear().apply()
        s.edit().putFloat(host, speed).apply()
    }
}
