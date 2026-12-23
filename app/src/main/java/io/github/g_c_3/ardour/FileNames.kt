package io.github.g_c_3.ardour

import java.net.URLDecoder

// The file name a server gave in its Content-Disposition header (DECISIONS.md 302, 304), read leniently: when the platform's reader
// finds no name, a file from an address without one is called "downloadfile.bin".
object FileNames {
    // A parameter: filename or filename*, then a quoted value (backslash escapes kept) or everything up to the next semicolon.
    private val PARAM = Regex("(?:^|;)\\s*(filename\\*?)\\s*=\\s*(\"(?:\\\\.|[^\"\\\\])*\"|[^;]*)", RegexOption.IGNORE_CASE)
    private val ESCAPED = Regex("\\\\(.)")
    private val PERCENT = Regex("%[0-9A-Fa-f]{2}")
    private val TYPES = mapOf(
        "mp4" to "video/mp4", "webm" to "video/webm", "mkv" to "video/x-matroska", "mp3" to "audio/mpeg", "m4a" to "audio/mp4",
        "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "webp" to "image/webp", "gif" to "image/gif",
        "pdf" to "application/pdf", "zip" to "application/zip", "txt" to "text/plain"
    )

    // filename* wins over filename, as the header's standard says. Null when the header names nothing.
    fun fromHeader(header: String?): String? {
        if (header.isNullOrBlank()) return null
        var plain: String? = null
        var encoded: String? = null
        for (m in PARAM.findAll(header)) {
            val raw = m.groupValues[2].trim()
            val value = if (raw.length >= 2 && raw.startsWith('"') && raw.endsWith('"')) raw.substring(1, raw.length - 1).replace(ESCAPED, "$1") else raw.trim('"')
            if (m.groupValues[1].endsWith('*')) encoded = extended(value)
            else plain = if (PERCENT.containsMatchIn(value)) decode(value, "UTF-8") else value
        }
        return (encoded?.takeIf { it.isNotBlank() } ?: plain?.takeIf { it.isNotBlank() })?.replace('/', '_')?.replace('\\', '_')?.trim()
    }

    // The filename* form: charset'language'percent-encoded-name.
    private fun extended(value: String): String {
        val parts = value.split('\'', limit = 3)
        return if (parts.size == 3) decode(parts[2], parts[0].ifBlank { "UTF-8" }) else decode(value, "UTF-8")
    }

    private fun decode(value: String, charset: String): String = try {
        URLDecoder.decode(value.replace("+", "%2B"), charset)
    } catch (e: Exception) {
        value
    }

    // A name without an extension takes the one of the engine's guess, unless that is only the unknown type's "bin".
    fun withExtension(name: String, guess: String?): String {
        if (name.contains('.')) return name
        val ext = guess?.substringAfterLast('.', "").orEmpty()
        return if (ext.isEmpty() || ext == "bin") name else "$name.$ext"
    }

    // A server that does not say what the file is leaves it to the name's extension, so the right apps can open it.
    fun typeFor(name: String?, mime: String?): String? {
        if (!mime.isNullOrBlank() && mime != "application/octet-stream") return mime
        return TYPES[name?.substringAfterLast('.', "")?.lowercase()] ?: mime
    }

    // For the trace: how the header is written, never the name in it.
    fun shape(header: String?): String {
        if (header.isNullOrBlank()) return "none"
        val kind = header.substringBefore(';').trim().lowercase().let { if (it == "attachment" || it == "inline") it else "other" }
        val keys = PARAM.findAll(header).joinToString("+") { it.groupValues[1].lowercase() + if (it.groupValues[2].trim().startsWith('"')) "(quoted)" else "(bare)" }
        return "$kind,${keys.ifEmpty { "no-name" }}"
    }
}
