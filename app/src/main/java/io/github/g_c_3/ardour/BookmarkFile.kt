package io.github.g_c_3.ardour

// Bookmarks as a file (DECISIONS.md 395), in the HTML layout browsers exchange. Only text is turned into marks and back here;
// the file itself is the one the person picks in the system's picker.
object BookmarkFile {
    const val NAME = "ardour-bookmarks.html"
    const val MOST_BYTES = 10 * 1024 * 1024
    private const val MOST_NAME = 200
    private const val MOST_URL = 4000

    private val ANY_CASE = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    private val LINK = Regex("""<a\s([^>]*)>(.*?)</a>""", ANY_CASE)
    private val HREF = Regex("""(?<![\w-])href\s*=\s*"([^"]*)"""", ANY_CASE)
    private val ADDED = Regex("""(?<![\w-])add_date\s*=\s*"(\d+)"""", ANY_CASE)
    private val TAG = Regex("""<[^>]*>""")
    private val SPACE = Regex("""\s+""")
    private val ENTITY = Regex("""&(#[xX][0-9a-fA-F]+|#\d+|amp|lt|gt|quot|apos);""")

    // `marks` in the order the list shows them, newest first.
    fun write(marks: List<Bookmarks.Mark>): String = buildString {
        append("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n")
        append("<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n")
        append("<TITLE>Bookmarks</TITLE>\n<H1>Bookmarks</H1>\n<DL><p>\n")
        for (m in marks) {
            append("    <DT><A HREF=\"").append(escape(m.url)).append("\" ADD_DATE=\"").append(m.whenMs / 1000).append("\">")
            append(escape(m.name)).append("</A>\n")
        }
        append("</DL><p>\n")
    }

    // Web addresses only, in the order of the file; folders are not kept. An entry with no date gets `now`.
    fun read(text: String, now: Long): List<Bookmarks.Mark> {
        val found = LinkedHashMap<String, Bookmarks.Mark>()
        for (link in LINK.findAll(text)) {
            val attributes = link.groupValues[1]
            val href = HREF.find(attributes)?.groupValues?.get(1) ?: continue
            val url = History.clean(unescape(href).trim()) ?: continue
            if (url.length > MOST_URL || url in found) continue
            val name = unescape(link.groupValues[2].replace(TAG, "")).replace(SPACE, " ").trim().take(MOST_NAME)
            val seconds = ADDED.find(attributes)?.groupValues?.get(1)?.toLongOrNull()
            val whenMs = if (seconds != null && seconds > 0 && seconds <= now / 1000) seconds * 1000 else now
            found[url] = Bookmarks.Mark(url, name.ifEmpty { History.site(url) }, whenMs)
        }
        return found.values.toList()
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun unescape(s: String) = ENTITY.replace(s) { match ->
        when (val e = match.groupValues[1]) {
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "quot" -> "\""
            "apos" -> "'"
            else -> {
                val code = if (e[1] == 'x' || e[1] == 'X') e.substring(2).toIntOrNull(16) else e.substring(1).toIntOrNull()
                if (code != null && Character.isValidCodePoint(code)) String(Character.toChars(code)) else match.value
            }
        }
    }
}
