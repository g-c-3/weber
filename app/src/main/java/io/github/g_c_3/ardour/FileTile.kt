package io.github.g_c_3.ardour

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

// What kind of file a name is, and Ardour's own drawn tile for it (DECISIONS.md 371): a soft tinted square with one sharper
// corner and a line drawing. Each kind has its own colour, from `Ui`.
enum class FileKind(private vararg val endings: String) {
    DOC("pdf", "doc", "docx", "txt", "md", "rtf", "odt", "xls", "xlsx", "csv", "ppt", "pptx", "epub", "htm", "html"),
    PICTURE("jpg", "jpeg", "png", "gif", "webp", "avif", "bmp", "svg", "heic", "ico"),
    VIDEO("mp4", "mkv", "webm", "mov", "avi", "3gp", "m4v"),
    AUDIO("mp3", "m4a", "aac", "ogg", "opus", "wav", "flac"),
    ARCHIVE("zip", "rar", "7z", "tar", "gz", "bz2", "xz"),
    APP("apk", "apks", "xapk", "aab"),
    OTHER();

    companion object {
        fun of(name: String): FileKind {
            val ending = name.substringAfterLast('.', "").lowercase()
            return values().firstOrNull { ending in it.endings } ?: OTHER
        }
    }
}

class FileTile(context: Context, private val kind: FileKind) : View(context) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val box = RectF()

    override fun onDraw(canvas: Canvas) {
        val color = Ui.kindColor(kind)
        val w = width.toFloat()
        val round = w * 0.3f
        val sharp = w * 0.08f
        fill.color = (color and 0x00FFFFFF) or 0x26000000
        path.reset()
        box.set(0f, 0f, w, height.toFloat())
        path.addRoundRect(box, floatArrayOf(round, round, round, round, round, round, sharp, sharp), Path.Direction.CW)
        canvas.drawPath(path, fill)
        // The drawing is laid out on a 24 by 24 grid in the middle of the tile.
        val unit = w * 0.56f / 24f
        canvas.save()
        canvas.translate(w * 0.22f, (height - w * 0.56f) / 2f)
        canvas.scale(unit, unit)
        line.color = color
        line.strokeWidth = 1.8f
        path.reset()
        when (kind) {
            FileKind.DOC, FileKind.OTHER -> {
                move(7f, 3f); to(14f, 3f); to(18f, 7f); to(18f, 21f); to(7f, 21f); path.close()
                move(14f, 3f); to(14f, 7f); to(18f, 7f)
                if (kind == FileKind.DOC) {
                    move(10f, 12f); to(15f, 12f); move(10f, 16f); to(15f, 16f)
                }
            }
            FileKind.PICTURE -> {
                rounded(3f, 5f, 21f, 19f)
                path.addCircle(9f, 10f, 1.6f, Path.Direction.CW)
                move(4f, 18f); to(10f, 13f); to(14f, 16f); to(17f, 13f); to(21f, 17f)
            }
            FileKind.VIDEO -> {
                rounded(3f, 5f, 21f, 19f)
                move(10f, 9f); to(15f, 12f); to(10f, 15f); path.close()
            }
            FileKind.AUDIO -> {
                move(4f, 10f); to(4f, 14f); move(8f, 7f); to(8f, 17f); move(12f, 4f); to(12f, 20f)
                move(16f, 8f); to(16f, 16f); move(20f, 11f); to(20f, 13f)
            }
            FileKind.ARCHIVE -> {
                rounded(5f, 3f, 19f, 21f)
                move(12f, 3f); to(12f, 5f); move(12f, 7f); to(12f, 9f); move(12f, 11f); to(12f, 12f)
                box.set(10f, 14f, 14f, 18f)
                path.addRoundRect(box, 1f, 1f, Path.Direction.CW)
            }
            FileKind.APP -> {
                move(12f, 3f); to(20f, 7.5f); to(20f, 16.5f); to(12f, 21f); to(4f, 16.5f); to(4f, 7.5f); path.close()
                move(4f, 7.5f); to(12f, 12f); to(20f, 7.5f); move(12f, 12f); to(12f, 21f)
            }
        }
        canvas.drawPath(path, line)
        canvas.restore()
    }

    private fun move(x: Float, y: Float) = path.moveTo(x, y)
    private fun to(x: Float, y: Float) = path.lineTo(x, y)

    private fun rounded(left: Float, top: Float, right: Float, bottom: Float) {
        box.set(left, top, right, bottom)
        path.addRoundRect(box, 3f, 3f, Path.Direction.CW)
    }
}
