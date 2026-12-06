package io.github.g_c_3.ardour

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager

// Answers a page's request for the camera, microphone, location or protected media (DECISIONS.md 189): the site's own
// choice, else the default, decides. Allow and Block answer at once; Ask shows a card each time, and Back or a tap outside
// counts as Block. An allowed kind then needs Android's own permission, asked on first use. Requests wait in a queue.
class SiteAccess(private val activity: Activity) {
    private class Pending(val host: String, val kinds: List<String>, val done: (Boolean) -> Unit)

    private val sheet: ConfirmSheet = ConfirmSheet(activity) { onSheetChange() }
    private val queue = ArrayDeque<Pending>()
    private var current: Pending? = null
    private val waiting = HashMap<Int, () -> Unit>()
    private var nextCode = 0

    // `done` gets the kinds that ended up allowed (Android's permission included).
    // `stealth`: the open tab is a Stealth tab, where Protected media keeps asking unless the site has a choice of its own (DECISIONS.md 261).
    fun request(host: String, kinds: List<String>, stealth: Boolean, done: (Set<String>) -> Unit) {
        val allowed = LinkedHashSet<String>()
        val ask = ArrayList<String>()
        for (kind in kinds) {
            val own = SiteRules.siteChoice(activity, host, kind)
            val choice = if (stealth && kind == SiteRules.MEDIA_ID && own == null) SiteRules.ASK else SiteRules.effective(activity, host, kind)
            when (choice) {
                SiteRules.ALLOW -> allowed.add(kind)
                SiteRules.BLOCK -> {}
                else -> ask.add(kind)
            }
        }
        if (ask.isEmpty()) {
            withAndroid(allowed, done)
            return
        }
        queue.addLast(
            Pending(host, ask) { yes ->
                if (yes) allowed.addAll(ask)
                withAndroid(allowed, done)
            },
        )
        pump()
    }

    private fun pump() {
        if (current != null || sheet.showing) return
        val next = queue.removeFirstOrNull() ?: return
        current = next
        val what = next.kinds.joinToString(", ") { SiteRules.label(it).lowercase() }
        sheet.show(
            "Allow ${next.host}?",
            "${next.host} asks to use: $what. Allow it only if you trust this site. Set Allow or Block for good in Site settings.",
            "Allow",
            cancelLabel = "Block",
            onCancelTap = { resolve(next, false) },
        ) { resolve(next, true) }
    }

    private fun resolve(pending: Pending, yes: Boolean) {
        if (current !== pending) return
        current = null
        pending.done(yes)
        pump()
    }

    // A tap outside the card or Back closes it without a choice: refused. Posted so a button's own answer comes first.
    private fun onSheetChange() {
        if (sheet.showing) return
        activity.window.decorView.post { current?.let { resolve(it, false) } }
    }

    private fun androidFor(kind: String): List<String> = when (kind) {
        SiteRules.CAMERA -> listOf(Manifest.permission.CAMERA)
        SiteRules.MICROPHONE -> listOf(Manifest.permission.RECORD_AUDIO)
        SiteRules.LOCATION -> listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        else -> emptyList()
    }

    private fun granted(permission: String) = activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    // Location needs either of its two permissions (the phone may give only the approximate one); the others need theirs.
    private fun haveAndroid(kind: String): Boolean {
        val needed = androidFor(kind)
        return needed.isEmpty() || if (kind == SiteRules.LOCATION) needed.any { granted(it) } else needed.all { granted(it) }
    }

    private fun withAndroid(allowed: Set<String>, done: (Set<String>) -> Unit) {
        val missing = allowed.filter { !haveAndroid(it) }.flatMap { androidFor(it) }.filter { !granted(it) }.distinct()
        if (missing.isEmpty()) {
            done(allowed)
            return
        }
        val code = 300 + (nextCode++ % 90)
        waiting[code] = { done(allowed.filter { haveAndroid(it) }.toSet()) }
        try {
            activity.requestPermissions(missing.toTypedArray(), code)
        } catch (e: Exception) {
            waiting.remove(code)
            done(allowed.filter { haveAndroid(it) }.toSet())
        }
    }

    // Android answered a permission request made here; false when the code is not one of ours.
    fun onResult(requestCode: Int): Boolean {
        val next = waiting.remove(requestCode) ?: return false
        next()
        return true
    }
}
