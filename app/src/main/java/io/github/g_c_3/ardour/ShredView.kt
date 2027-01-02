package io.github.g_c_3.ardour

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

// Quick clean animation (DECISIONS.md 157, 339): a picture of the page lifts into a sheet, feeds down through a slot and comes
// out below as fine pieces of that same picture (340, 401), which tumble, drop and fade; then the page shows again. `area` is the page's place in this
// view. The picture is held in memory only and dropped with the view. Touches pass through.
class ShredView(context: Context, private val picture: Bitmap, private val area: Rect, private val onDone: (View) -> Unit) : View(context) {
    private val paper = Paint()
    private val image = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val slot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val zone = Ui.dp(context, 72).toFloat()
    private val fade = Paint().apply {
        shader = LinearGradient(0f, area.bottom - zone, 0f, area.bottom.toFloat(), Ui.PAPER and 0x00FFFFFF, Ui.PAPER, Shader.TileMode.CLAMP)
    }
    private val to = RectF()
    private val random = Random(System.nanoTime())
    // The pieces are square: COLS across the picture, row 0 at its lower end, which goes in first.
    private val cell = picture.width.toFloat() / COLS
    private val rows = ceil(picture.height / cell).toInt()
    private val drift = FloatArray(COLS * rows) { random.nextFloat() - 0.5f }
    private val spin = FloatArray(COLS * rows) { (random.nextFloat() - 0.5f) * 240f }
    private val speed = FloatArray(COLS * rows) { random.nextFloat() }
    // Thousands of pieces are drawn in one call each for the pictures and their edges: two triangles a piece, the picture
    // mapped on by a shader. The arrays are made once and filled at every frame.
    private val pieceVerts = FloatArray(COLS * rows * PER_PIECE)
    private val pieceSource = FloatArray(COLS * rows * PER_PIECE)
    private val rimVerts = FloatArray(COLS * rows * PER_PIECE)
    private val pieces = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        shader = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }
    // A faint light edge under each piece, so that pieces of a dark page are still seen.
    private val rim = Paint().apply { color = 0xFFFFFFFF.toInt() }
    private val rimColors = IntArray(COLS * rows * PER_PIECE) { if (Ui.dark) 0x38FFFFFF else 0x30000000 }
    private var progress = 0f
    private var animator: ValueAnimator? = null

    init {
        isClickable = false
        isFocusable = false
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2400L
            interpolator = LinearInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    onDone(this@ShredView)
                }
            })
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    private fun part(start: Float, end: Float) = ((progress - start) / (end - start)).coerceIn(0f, 1f)

    private fun smooth(x: Float) = x * x * (3f - 2f * x)

    override fun onDraw(canvas: Canvas) {
        val left = area.left.toFloat()
        val top = area.top.toFloat()
        val width = area.width().toFloat()
        val height = area.height().toFloat()
        // At the end the whole layer fades, and the page is there again.
        val seen = 1f - smooth(part(0.86f, 1f))
        val layer = canvas.saveLayerAlpha(left, top, left + width, top + height, (255 * seen).toInt())
        canvas.clipRect(area)
        paper.color = Ui.PAPER
        canvas.drawRect(area, paper)

        val slotY = top + height * SLOT
        // The sheet fits above the slot, in the page's own shape.
        val sheetHeight = height * SLOT - Ui.dp(context, 14)
        val sheetWidth = width * sheetHeight / height
        val lift = smooth(part(0f, 0.18f))
        val w = width + (sheetWidth - width) * lift
        val h = height + (sheetHeight - height) * lift
        val x = left + (width - w) / 2f
        val y = top + Ui.dp(context, 10) * lift
        val fed = smooth(part(0.2f, 0.7f)) * (sheetHeight + Ui.dp(context, 4))

        // What has not gone in yet. Until the lift is over the sheet still reaches past the slot.
        canvas.save()
        if (lift >= 1f) canvas.clipRect(left, top, left + width, slotY)
        to.set(x, y + fed, x + w, y + h + fed)
        canvas.drawBitmap(picture, null, to, image)
        canvas.restore()

        if (fed > 0f) drawPieces(canvas, x, slotY, sheetWidth, sheetHeight, fed, top + height)
        drawSlot(canvas, left + width / 2f, slotY, sheetWidth, lift * (1f - smooth(part(0.82f, 0.92f))))

        // The pieces dissolve before the bottom edge.
        if (lift >= 1f) canvas.drawRect(left, top + height - zone, left + width, top + height, fade)
        canvas.restoreToCount(layer)
    }

    // The part that has gone through, cut into pieces: each leaves the slot with the sheet, then runs ahead of it, drifts,
    // turns and falls.
    private fun drawPieces(canvas: Canvas, x: Float, slotY: Float, sheetWidth: Float, sheetHeight: Float, fed: Float, bottom: Float) {
        val side = sheetWidth / COLS
        // The gap between pieces and the light edge keep their share of a piece's side.
        val half = side * (1f - GAP) / 2f
        val edge = side * EDGE
        val spread = Ui.dp(context, 44).toFloat()
        val late = part(0.55f, 0.96f)
        val pull = late * late * (bottom - slotY)
        val out = fed.coerceAtMost(sheetHeight)
        var used = 0
        var row = 0
        while (row < rows && row * side < out) {
            // How far this row's upper edge is past the slot; none while the row is still partly inside.
            val past = (fed - (row + 1) * side).coerceAtLeast(0f)
            // A piece comes loose over the same distance as when the pieces were larger.
            val loose = (past / (side * LOOSE_OVER)).coerceAtMost(1f)
            val sourceBottom = (picture.height - row * cell).coerceAtLeast(0f)
            val sourceTop = (picture.height - (row + 1) * cell).coerceAtLeast(0f)
            for (col in 0 until COLS) {
                val i = row * COLS + col
                val y = slotY + past * (1f + 0.9f * speed[i]) + pull * (0.5f + speed[i])
                if (y - half > bottom) continue
                val cx = x + (col + 0.5f) * side + drift[i] * spread * loose * (1f + late)
                val cy = y + side / 2f
                val turn = spin[i] * loose * (0.6f + late) * RADIANS
                val c = cos(turn)
                val n = sin(turn)
                quad(pieceVerts, used, cx, cy, half, c, n)
                quad(rimVerts, used, cx, cy, if (loose > 0f) half + edge else 0f, c, n)
                corners(pieceSource, used, col * cell, sourceTop, (col + 1) * cell, sourceBottom)
                used += PER_PIECE
            }
            row++
        }
        if (used == 0) return
        canvas.save()
        canvas.clipRect(area.left.toFloat(), slotY, area.right.toFloat(), bottom)
        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, used, rimVerts, 0, null, 0, rimColors, 0, null, 0, 0, rim)
        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, used, pieceVerts, 0, pieceSource, 0, null, 0, null, 0, 0, pieces)
        canvas.restore()
    }

    // A square of half side `h` about a centre, turned by the angle with cosine `c` and sine `s`.
    private fun quad(into: FloatArray, at: Int, cx: Float, cy: Float, h: Float, c: Float, s: Float) {
        val a = h * c
        val b = h * s
        triangles(into, at, cx - a + b, cy - b - a, cx + a + b, cy + b - a, cx + a - b, cy + b + a, cx - a - b, cy - b + a)
    }

    // A piece's place in the picture, in the same corner order as `quad`.
    private fun corners(into: FloatArray, at: Int, left: Float, top: Float, right: Float, bottom: Float) =
        triangles(into, at, left, top, right, top, right, bottom, left, bottom)

    // Four corners, from the upper left round to the lower left, as the two triangles that make the square.
    private fun triangles(into: FloatArray, at: Int, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, x4: Float, y4: Float) {
        into[at] = x1
        into[at + 1] = y1
        into[at + 2] = x2
        into[at + 3] = y2
        into[at + 4] = x3
        into[at + 5] = y3
        into[at + 6] = x1
        into[at + 7] = y1
        into[at + 8] = x3
        into[at + 9] = y3
        into[at + 10] = x4
        into[at + 11] = y4
    }

    private fun drawSlot(canvas: Canvas, centre: Float, y: Float, sheetWidth: Float, shown: Float) {
        if (shown <= 0f) return
        val half = sheetWidth / 2f + Ui.dp(context, 18)
        val thick = Ui.dp(context, 7).toFloat()
        slot.color = Ui.CARD
        slot.alpha = (255 * shown).toInt()
        to.set(centre - half, y - thick, centre + half, y + thick)
        canvas.drawRoundRect(to, thick, thick, slot)
        glow.color = Ui.EMBER
        glow.alpha = (255 * shown).toInt()
        val line = Ui.dp(context, 1).toFloat()
        to.set(centre - half + thick, y - line, centre + half - thick, y + line)
        canvas.drawRoundRect(to, line, line, glow)
    }

    private companion object {
        // Pieces across the picture (401: three times as many as before, about nine times as many pieces in all).
        const val COLS = 90
        const val PER_PIECE = 12 // numbers for one piece: two triangles of three points
        const val GAP = 0.1f // of a piece's side
        const val EDGE = 0.07f
        const val LOOSE_OVER = 18f // sides of a piece, the distance six larger ones had
        const val RADIANS = 0.017453292f // in one degree
        // The slot's height down the page.
        const val SLOT = 0.62f
    }
}
