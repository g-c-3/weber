package io.github.g_c_3.ardour

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.PI
import kotlin.math.sin

// The broken hex of the Stealth button (DECISIONS.md 396): three outer pieces, three inner ones, and a soft beam that burns
// outward from the outer ring while the button is on, like a sun (397). The numbers are those of the agreed drawings.
class HexMark(context: Context) {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.BUTT
    }
    // White, so the colours of the beam's own corners are shown as they are.
    private val beam = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1 }
    private val path = Path()
    private val unit = Ui.dp(context, 8) * 1.2f / HEIGHT

    // The beam is a ring of triangles: each step has one corner under the outer ring and one further out, which is clear.
    private val corners = FloatArray((STEPS + 1) * 4)
    // One colour is needed for each corner; the platform's own length check counts the numbers, so the array is as long.
    private val shades = IntArray(corners.size)

    // How far the flames reach is the same wave on every call for the same moment; the three waves have speeds that do not
    // divide into each other, so the movement does not visibly repeat. Whole numbers of waves go round the ring, so it joins.
    private fun wave(step: Int, seconds: Double): Float {
        val a = 2.0 * PI * step / STEPS
        return (0.45 * sin(3 * a + seconds * 1.4) + 0.35 * sin(7 * a - seconds * 2.5 + 1.3) + 0.2 * sin(12 * a + seconds * 3.6 + 4.0)).toFloat()
    }

    // The beam in the colour rgb; strength 0 draws nothing, 1 is the full beam.
    fun drawBeam(canvas: Canvas, cx: Float, cy: Float, rgb: Int, strength: Float, seconds: Double) {
        if (strength <= 0f) return
        for (step in 0..STEPS) {
            val at = step % STEPS
            val side = at / PER_SIDE
            val along = (at % PER_SIDE) / PER_SIDE.toFloat()
            val next = (side + 1) % SIDES
            val x = (EDGE[side * 2] + (EDGE[next * 2] - EDGE[side * 2]) * along) * unit
            val y = (EDGE[side * 2 + 1] + (EDGE[next * 2 + 1] - EDGE[side * 2 + 1]) * along) * unit
            val w = wave(at, seconds)
            val reach = REACH + FLICKER * w
            val i = step * 4
            corners[i] = cx + x * ROOT
            corners[i + 1] = cy + y * ROOT
            corners[i + 2] = cx + x * reach
            corners[i + 3] = cy + y * reach
            val alpha = (255 * strength * (0.7f + 0.2f * w)).toInt().coerceIn(0, 255)
            shades[step * 2] = (alpha shl 24) or (rgb and 0xFFFFFF)
            shades[step * 2 + 1] = rgb and 0xFFFFFF
        }
        canvas.drawVertices(Canvas.VertexMode.TRIANGLE_STRIP, corners.size, corners, 0, null, 0, shades, 0, null, 0, 0, beam)
    }

    // The six pieces, the outer three in one colour and the inner three in another.
    fun drawRings(canvas: Canvas, cx: Float, cy: Float, outer: Int, inner: Int) {
        line.strokeWidth = STROKE * unit
        line.color = outer
        drawPieces(canvas, cx, cy, OUTER)
        line.color = inner
        drawPieces(canvas, cx, cy, INNER)
    }

    // The hex as a small still mark for a Stealth tab (tab list, tab strip, link sheet); r is about half its height.
    fun drawMark(canvas: Canvas, cx: Float, cy: Float, r: Float, outer: Int, inner: Int) {
        canvas.save()
        val scale = r / (HEIGHT * unit)
        canvas.scale(scale, scale, cx, cy)
        drawRings(canvas, cx, cy, outer, inner)
        canvas.restore()
    }

    // The outer ring alone, which leaves room inside for a number.
    fun drawOuter(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        canvas.save()
        val scale = r / (HEIGHT * unit)
        canvas.scale(scale, scale, cx, cy)
        line.strokeWidth = STROKE * unit
        line.color = color
        drawPieces(canvas, cx, cy, OUTER)
        canvas.restore()
    }

    // Each piece is three points: x and y in turn.
    private fun drawPieces(canvas: Canvas, cx: Float, cy: Float, pieces: FloatArray) {
        path.rewind()
        var i = 0
        while (i < pieces.size) {
            path.moveTo(cx + pieces[i] * unit, cy + pieces[i + 1] * unit)
            path.lineTo(cx + pieces[i + 2] * unit, cy + pieces[i + 3] * unit)
            path.lineTo(cx + pieces[i + 4] * unit, cy + pieces[i + 5] * unit)
            i += 6
        }
        canvas.drawPath(path, line)
    }

    private companion object {
        // The drawing's units: the shape is about this far from its centre to its top.
        const val HEIGHT = 112f
        const val STROKE = 24f
        const val SIDES = 6
        const val PER_SIDE = 12
        const val STEPS = SIDES * PER_SIDE

        // Where the flames start and how far they reach, as shares of the outline: at the most 1.7, inside the button.
        const val ROOT = 0.94f
        const val REACH = 1.48f
        const val FLICKER = 0.22f

        // The closed outline the beam starts from.
        val EDGE = floatArrayOf(0f, -102f, 98f, -55f, 88f, 51f, 0f, 111f, -88f, 51f, -98f, -55f)
        val OUTER = floatArrayOf(
            -79f, -64f, 0f, -102f, 79f, -64f,
            -95f, -37f, -88f, 51f, -16f, 100f,
            95f, -37f, 88f, 51f, 16f, 100f,
        )
        val INNER = floatArrayOf(
            -8f, -48f, -41f, -25f, -45f, 18f,
            8f, -48f, 41f, -25f, 45f, 18f,
            -38f, 30f, 0f, 48f, 38f, 30f,
        )
    }
}
