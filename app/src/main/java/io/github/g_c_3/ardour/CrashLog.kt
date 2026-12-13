package io.github.g_c_3.ardour

import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Crash log (DECISIONS.md 103): when Ardour's own code ends with an uncaught error, a short record is written to a
// private folder of the app (version, phone, error type and place, the last page load events). It stays there until the
// owner taps Save in Settings > Diagnostics, which writes one text file to Downloads. Never sent anywhere. The file's first
// line names CRASHLOG.md in the docs repository, which explains how to read it (DECISIONS.md 109). Not covered:
// the engine's own process (Trace shows RENDERER), the system killing the app, and freezes. A native crash of the app's
// process (the engine trapping inside it) is added at the next start from the system's exit records (DECISIONS.md 293).
object CrashLog {
    private const val KEEP = 5
    private const val FRAMES = 40
    private const val CAUSES = 4
    private const val EVENTS = 60
    private const val EXITS = 0 // 0 = every record the system keeps
    private val CRASH_SIGNALS = intArrayOf(4, 5, 6, 7, 8, 11)
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                record(app, thread, error)
            } catch (_: Throwable) {
                // A failure while recording must not hide the crash itself.
            }
            previous?.uncaughtException(thread, error)
        }
        noteNativeCrashes(app)
    }

    // Native crashes (DECISIONS.md 293): on Android 11 and newer the system keeps a short record of how each earlier process of
    // the app ended. At start the native crashes among them are read once, in the background, and each one newer than the last
    // one handled becomes a record of its own: time, signal, process and the system's short note. No stack, no page address and
    // no page events (the trace lives in memory and ended with the process). Local only: nothing is sent, no permission is needed.
    private fun noteNativeCrashes(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            writeReadStatus(context, "not read: needs Android 11 or newer")
            return
        }
        Thread {
            try {
                val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
                val exits = manager.getHistoricalProcessExitReasons(context.packageName, 0, EXITS)
                if (exits == null) {
                    writeReadStatus(context, "the system returned no list")
                    return@Thread
                }
                val dir = folder(context)
                val seenFile = File(dir, "native-seen.txt")
                val seen = try { seenFile.readText().trim().toLong() } catch (_: Exception) { 0L }
                var newest = seen
                var found = 0
                var written = 0
                for (exit in exits) {
                    // A crash signal reported as a plain signal counts too (4 ill, 5 trap, 6 abort, 7 bus, 8 fpe, 11 segv).
                    val crashSignal = exit.reason == android.app.ApplicationExitInfo.REASON_SIGNALED && exit.status in CRASH_SIGNALS
                    if (exit.reason != android.app.ApplicationExitInfo.REASON_CRASH_NATIVE && !crashSignal) continue
                    found++
                    if (exit.timestamp <= seen) continue
                    written++
                    newest = maxOf(newest, exit.timestamp)
                    val b = StringBuilder()
                    b.append("Time: ").append(stamp(exit.timestamp)).append('\n')
                    b.append("Ardour ").append(versionName(context)).append(" (read at a later start; the version that crashed is not recorded)\n")
                    b.append("Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})\n")
                    b.append("WebView: ").append(try { EngineAdapter.webViewVersion(context) ?: "not found" } catch (_: Throwable) { "unknown" }).append('\n')
                    b.append("Exit: native crash (signal ${exit.status})\n")
                    b.append("Process: ${exit.processName}, id ${exit.pid}\n")
                    b.append("System note: ").append(exit.description?.let { Trace.scrub(it) } ?: "none").append('\n')
                    b.append("No stack and no page events: the system gives none here, and the trace ended with the process.\n")
                    dir.mkdirs()
                    File(dir, "crash-${exit.timestamp}.txt").writeText(b.toString(), Charsets.UTF_8)
                }
                if (newest > seen) {
                    dir.mkdirs()
                    seenFile.writeText(newest.toString())
                    for (old in files(context).drop(KEEP)) old.delete()
                }
                val reasons = exits.groupingBy { it.reason }.eachCount().entries.joinToString(", ") { "${it.key}x${it.value}" }
                val oldest = exits.minOfOrNull { it.timestamp }
                // One line per record (newest first) so a crash filed under another reason code shows: time, reason, status, process id, note.
                val detail = exits.joinToString("\n") {
                    "  ${stamp(it.timestamp)} reason ${it.reason} status ${it.status} pid ${it.pid} note " +
                        Trace.scrub(it.description ?: "none").take(60)
                }
                writeReadStatus(
                    context,
                    "${exits.size} records" + (oldest?.let { ", back to ${stamp(it)}" } ?: "") +
                        ", reasons (code x count) $reasons; crashes found $found, new records $written\n$detail",
                )
            } catch (e: Throwable) {
                // Reading the system's record must never stop the app; the status line says it failed.
                writeReadStatus(context, "failed (${e.javaClass.simpleName})")
            }
        }.start()
    }

    private fun folder(context: Context) = File(context.filesDir, "crash")

    // One line, rewritten at every start: what the read of the system's exit records found (shown at the top of the saved log).
    private fun writeReadStatus(context: Context, text: String) {
        try {
            val dir = folder(context)
            dir.mkdirs()
            File(dir, "exit-read.txt").writeText("Read at ${stamp()}: $text\n", Charsets.UTF_8)
        } catch (_: Throwable) {
            // Nothing to do: this line is only a help.
        }
    }

    private fun files(context: Context): List<File> =
        (folder(context).listFiles { f -> f.name.startsWith("crash-") && f.name.endsWith(".txt") } ?: emptyArray())
            .sortedByDescending { it.name }

    private fun stamp(time: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(time))

    private fun versionName(context: Context): String =
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "unknown"
        } catch (_: Exception) {
            "unknown"
        }

    // Error type and place only; the message is reduced like trace text (addresses cut to host and path, 160 characters).
    private fun describe(error: Throwable): String {
        val b = StringBuilder()
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < CAUSES) {
            b.append(if (depth == 0) "" else "Caused by: ").append(current.javaClass.name)
            current.message?.let { b.append(": ").append(Trace.scrub(it)) }
            b.append('\n')
            for (frame in current.stackTrace.take(FRAMES)) b.append("    at ").append(frame).append('\n')
            current = current.cause?.takeIf { it !== current }
            depth++
        }
        return b.toString()
    }

    private fun record(context: Context, thread: Thread, error: Throwable) {
        val now = System.currentTimeMillis()
        val b = StringBuilder()
        b.append("Time: ").append(stamp(now)).append('\n')
        b.append("Ardour ").append(versionName(context)).append('\n')
        b.append("Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})\n")
        b.append("WebView: ").append(try { EngineAdapter.webViewVersion(context) ?: "not found" } catch (_: Throwable) { "unknown" }).append('\n')
        b.append("Thread: ").append(thread.name).append("\n\n")
        b.append(describe(error))
        b.append("\nLast page load events:\n")
        for (line in Trace.tail(EVENTS)) b.append(line).append('\n')
        val dir = folder(context)
        dir.mkdirs()
        File(dir, "crash-$now.txt").writeText(b.toString(), Charsets.UTF_8)
        for (old in files(context).drop(KEEP)) old.delete()
    }

    fun count(context: Context): Int = files(context).size

    // One line for the Settings card: how many records and the newest one's error type.
    fun summary(context: Context): String {
        val all = files(context)
        if (all.isEmpty()) return "No crash recorded."
        val newest = all.first()
        val first = try {
            newest.useLines { lines -> lines.dropWhile { !it.startsWith("Thread:") }.drop(2).firstOrNull() }
        } catch (_: Exception) {
            null
        }
        val isNative = try {
            newest.useLines { lines -> lines.take(10).any { it.startsWith("Exit: native crash") } }
        } catch (_: Exception) {
            false
        }
        val type = if (isNative) "native crash" else first?.substringBefore(':')?.substringAfterLast('.') ?: "error"
        val time = stamp(newest.name.removePrefix("crash-").removeSuffix(".txt").toLongOrNull() ?: newest.lastModified())
        return "${all.size} recorded. Last: $type, $time."
    }

    fun render(context: Context): String {
        val b = StringBuilder("CRASHLOG.md\n")
        val status = try { File(folder(context), "exit-read.txt").readText(Charsets.UTF_8).trim() } catch (_: Exception) { "not read yet" }
        b.append("\nExit records: ").append(status).append('\n')
        val all = files(context)
        if (all.isEmpty()) b.append("\nNo crash recorded. App works fine.\n")
        for ((i, f) in all.withIndex()) {
            b.append("\n=== Record ${i + 1} ===\n").append(f.readText(Charsets.UTF_8))
        }
        return b.toString()
    }

    // Writes one text file to Downloads, also when no crash was recorded (it then says so). Returns its name, or null when the write failed.
    fun save(context: Context): String? {
        val name = "Ardour-crash-${versionName(context)}-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.txt"
        return if (Trace.writeDownload(context, name, render(context))) name else null
    }

    fun clear(context: Context) {
        for (f in files(context)) f.delete()
    }
}
