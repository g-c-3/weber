package io.github.g_c_3.ardour

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View

// The filter groups a file falls in; each has one colour (`Ui.kindColor`).
enum class FileKind {
    DOC, CODE, PICTURE, VIDEO, AUDIO, ARCHIVE, APP, OTHER;

    companion object {
        fun of(name: String): FileKind = formatOf(name).kind
    }
}

// One drawing for each format (DECISIONS.md 376), laid out on a 24 by 24 grid. Parts are separated by ";": l a line through
// pairs of x and y, r a rounded box, f a filled box, e an oval in a box, o a circle by centre and radius.
private class Format(val endings: String, val kind: FileKind, val drawing: String)

private const val PAGE = "l 14 3 6 3 6 21 18 21 18 7 14 3 14 7 18 7;"
private const val FRAME = "r 3 5 21 19;"

private val FORMATS = listOf(
    Format("pdf", FileKind.DOC, PAGE + "f 4 12 16 17"),
    Format("doc docx odt", FileKind.DOC, PAGE + "l 8 11 10 17 12 13 14 17 16 11"),
    Format("xls xlsx ods", FileKind.DOC, "r 4 4 20 20;l 4 10 20 10;l 4 15 20 15;l 10 4 10 20"),
    Format("csv tsv", FileKind.DOC, PAGE + "f 8 10 11 12;f 13 10 16 12;f 8 13.5 11 15.5;f 13 13.5 16 15.5;f 8 17 11 19;f 13 17 16 19"),
    Format("ppt pptx odp", FileKind.DOC, "r 3 4 21 16;l 12 16 12 21;l 8 21 16 21;l 8 12 8 10;l 12 12 12 8;l 16 12 16 9"),
    Format("txt rtf", FileKind.DOC, PAGE + "l 9 11 15 11;l 9 14 15 14;l 9 17 12 17"),
    Format("md markdown", FileKind.DOC, FRAME + "l 6 15 6 9 9 12.5 12 9 12 15;l 17 9 17 15;l 15 13 17 15 19 13"),
    Format("epub mobi azw3", FileKind.DOC, "l 12 6 4 4 4 18 12 20 20 18 20 4 12 6 12 20"),
    Format("eml msg", FileKind.DOC, FRAME + "l 4 7 12 13 20 7"),
    Format("ics", FileKind.DOC, "r 4 5 20 20;l 4 10 20 10;l 8 3 8 7;l 16 3 16 7;f 13 13 17 17"),
    Format("vcf", FileKind.DOC, "o 12 8 4;l 4 21 5 16 9 14 15 14 19 16 20 21"),
    Format("log", FileKind.DOC, PAGE + "o 12 14.5 3.5;l 12 13 12 14.5 13.5 15"),
    Format("html htm mht mhtml", FileKind.CODE, "o 12 12 9;l 3 12 21 12;e 8 3 16 21"),
    Format("xml", FileKind.CODE, "l 8 7 3 12 8 17;l 16 7 21 12 16 17;l 14 5 10 19"),
    Format("json", FileKind.CODE, "l 9 4 7 5 7 10 4 12 7 14 7 19 9 20;l 15 4 17 5 17 10 20 12 17 14 17 19 15 20"),
    Format("css", FileKind.CODE, "l 10 4 8 20;l 16 4 14 20;l 5 9 20 9;l 4 15 19 15"),
    Format("js ts mjs", FileKind.CODE, FRAME + "l 7 9 10 12 7 15;o 15 12 1"),
    Format("py sh java kt c cpp php rb go rs", FileKind.CODE, "r 3 4 21 20;l 7 9 11 12 7 15;l 13 16 17 16"),
    Format("sql db sqlite", FileKind.CODE, "e 4 3 20 9;l 4 6 4 18 6 20 12 21 18 20 20 18 20 6;l 4 12 8 15 16 15 20 12"),
    Format("yaml yml ini toml conf", FileKind.CODE, "l 4 7 20 7;l 4 12 20 12;l 4 17 20 17;f 7 4.5 11 9.5;f 14 9.5 18 14.5;f 9 14.5 13 19.5"),
    Format("jpg jpeg heic heif avif bmp ico", FileKind.PICTURE, "r 3 4 21 20;o 9 10 1.6;l 4 18 10 13 14 16 17 13 21 17"),
    Format("png webp", FileKind.PICTURE, "r 3 3 21 21;f 6 6 10 10;f 10 10 14 14;f 14 6 18 10;f 6 14 10 18;f 14 14 18 18"),
    Format("gif", FileKind.PICTURE, "r 3 4 21 20;l 9 8 16 12 9 16 9 8"),
    Format("svg", FileKind.PICTURE, "l 5 17 12 5 19 17 5 17;o 5 17 2;o 19 17 2;o 12 5 2"),
    Format("psd ai", FileKind.PICTURE, "l 12 3 21 8 12 13 3 8 12 3;l 3 13 12 18 21 13;l 3 17 12 22 21 17"),
    Format("mp4 mkv webm mov avi 3gp m4v", FileKind.VIDEO, FRAME + "l 10 9 15 12 10 15 10 9"),
    Format("srt vtt", FileKind.VIDEO, FRAME + "l 7 12 11 12;l 14 12 17 12;l 7 15 9 15;l 12 15 17 15"),
    Format("mp3 m4a aac ogg opus wav flac", FileKind.AUDIO, "l 4 10 4 14;l 8 7 8 17;l 12 4 12 20;l 16 8 16 16;l 20 11 20 13"),
    Format("m3u m3u8 pls", FileKind.AUDIO, "l 4 6 16 6;l 4 11 16 11;l 4 16 10 16;o 15 18 2.5;l 17.5 18 17.5 10 21 12"),
    Format("zip", FileKind.ARCHIVE, "r 5 3 19 21;l 12 3 12 5;l 12 8 12 10;r 10 13 14 18"),
    Format("rar 7z tar gz bz2 xz", FileKind.ARCHIVE, "r 3 4 21 9;r 5 9 19 20;l 10 13 14 13"),
    Format("apk apks xapk aab", FileKind.APP, "l 12 3 20 7.5 20 16.5 12 21 4 16.5 4 7.5 12 3;l 4 7.5 12 12 20 7.5;l 12 12 12 21"),
    Format("exe msi", FileKind.APP, "r 3 4 21 20;l 3 9 21 9;f 5 5.5 7 7.5;f 8.5 5.5 10.5 7.5"),
    Format("iso img dmg", FileKind.OTHER, "o 12 12 9;o 12 12 2.5"),
    Format("ttf otf woff woff2", FileKind.OTHER, "l 4 20 10 4 14 4 20 20;l 7 14 17 14"),
    Format("torrent", FileKind.OTHER, "l 5 4 5 13 8 18 12 20 16 18 19 13 19 4;l 5 8 9 8;l 15 8 19 8;l 9 4 9 13 12 16 15 13 15 4"),
    Format("pem key crt cer", FileKind.OTHER, "o 8 12 4;l 12 12 21 12 21 16;l 17 12 17 15"),
)

private val UNKNOWN = Format("", FileKind.OTHER, PAGE + "l 9.5 11 11 10 13 10 14.5 11.5 12 14 12 15;f 11 17 13 19")

private fun formatOf(name: String): Format {
    val ending = name.substringAfterLast('.', "").lowercase()
    return FORMATS.firstOrNull { ending.isNotEmpty() && ending in it.endings.split(' ') } ?: UNKNOWN
}

// The tile of a file, chosen by its name's ending: its group's colour and its format's drawing.
class FileTile(context: Context, name: String) : View(context) {
    private val format = formatOf(name)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 1.8f
    }
    private val path = Path()
    private val box = RectF()

    override fun onDraw(canvas: Canvas) = paintTile(canvas, width.toFloat(), height.toFloat())

    // The tile's shape: three round corners and one sharper.
    private fun outline(w: Float, h: Float) {
        val round = w * 0.3f
        val sharp = w * 0.08f
        path.reset()
        box.set(0f, 0f, w, h)
        path.addRoundRect(box, floatArrayOf(round, round, round, round, round, round, sharp, sharp), Path.Direction.CW)
    }

    // The same shape filled with the file's own picture, with a play mark over a video's (DECISIONS.md 390).
    fun paintPicture(canvas: Canvas, w: Float, h: Float, picture: Bitmap) {
        outline(w, h)
        val cover = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        cover.shader = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setScale(w / picture.width, h / picture.height) })
        }
        canvas.drawPath(path, cover)
        if (format.kind != FileKind.VIDEO) return
        cover.shader = null
        cover.color = 0x99000000.toInt()
        canvas.drawCircle(w / 2f, h / 2f, w * 0.22f, cover)
        cover.color = 0xFFFFFFFF.toInt()
        path.reset()
        path.moveTo(w * 0.44f, h * 0.39f); path.lineTo(w * 0.62f, h * 0.5f); path.lineTo(w * 0.44f, h * 0.61f); path.close()
        canvas.drawPath(path, cover)
    }

    // The tile in a given size, so the Downloads list can draw it under its selection tick.
    fun paintTile(canvas: Canvas, w: Float, h: Float) {
        val color = Ui.kindColor(format.kind)
        fill.color = (color and 0x00FFFFFF) or 0x26000000
        outline(w, h)
        canvas.drawPath(path, fill)
        // The drawing sits in the middle of the tile.
        val side = w * 0.58f
        canvas.save()
        canvas.translate((w - side) / 2f, (h - side) / 2f)
        canvas.scale(side / 24f, side / 24f)
        line.color = color
        for (part in format.drawing.split(';')) {
            val words = part.split(' ')
            paintPart(canvas, words[0], FloatArray(words.size - 1) { words[it + 1].toFloat() })
        }
        canvas.restore()
    }

    private fun paintPart(canvas: Canvas, what: String, at: FloatArray) {
        line.style = if (what == "f") Paint.Style.FILL else Paint.Style.STROKE
        when (what) {
            "l" -> {
                path.reset()
                path.moveTo(at[0], at[1])
                for (i in 2 until at.size step 2) path.lineTo(at[i], at[i + 1])
                canvas.drawPath(path, line)
            }
            "o" -> canvas.drawCircle(at[0], at[1], at[2], line)
            else -> {
                box.set(at[0], at[1], at[2], at[3])
                when (what) {
                    "e" -> canvas.drawOval(box, line)
                    "f" -> canvas.drawRoundRect(box, 1f, 1f, line)
                    else -> canvas.drawRoundRect(box, 2f, 2f, line)
                }
            }
        }
    }
}
