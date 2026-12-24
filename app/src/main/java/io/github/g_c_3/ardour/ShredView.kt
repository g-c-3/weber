package io.github.g_c_3.ardour

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.random.Random

// Quick clean animation (DECISIONS.md 157, 339): a picture of the page lifts into a sheet, feeds down through a slot and comes
// out below as strips of that same picture, which drop and fade; then the page shows again. `area` is the page's place in this
// view. The picture is held in memory only and dropped with the view. Touches pass through.
class ShredView(context: Context, private val picture: Bitmap, private val area: Rect, private val onDone: (View) -> Unit) : View(context) {
    private class Strip(val spread: Float, val tilt: Float, val delay: Float, val speed: Float)

    private val paper = Paint()
    private val image = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val slot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val zone = Ui.dp(context, 72).toFloat()
    private val fade = Paint().apply {
        shader = LinearGradient(0f, area.bottom - zone, 0f, area.bottom.toFloat(), Ui.PAPER and 0x00FFFFFF, Ui.PAPER, Shader.TileMode.CLAMP)
    }
    private val from = Rect()
    private val to = RectF()
    private val random = Random(System.nanoTime())
    private val strips = List(STRIPS) {
        Strip(random.nextFloat() - 0.5f, (random.nextFloat() - 0.5f) * 9f, random.nextFloat() * 0.3f, 0.8f + random.nextFloat() * 0.5f)
    }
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

        if (fed > 0f) drawStrips(canvas, x, slotY, sheetWidth, sheetHeight, fed, top + height)
        drawSlot(canvas, left + width / 2f, slotY, sheetWidth, lift * (1f - smooth(part(0.82f, 0.92f))))

        // The strips dissolve before the bottom edge.
        if (lift >= 1f) canvas.drawRect(left, top + height - zone, left + width, top + height, fade)
        canvas.restoreToCount(layer)
    }

    // The part that has gone through: the sheet's lower end, cut into strips that hang from the slot, then drop.
    private fun drawStrips(canvas: Canvas, x: Float, slotY: Float, sheetWidth: Float, sheetHeight: Float, fed: Float, bottom: Float) {
        val out = fed.coerceAtMost(sheetHeight)
        val sheetTopRow = picture.height * (1f - out / sheetHeight)
        val stripWidth = sheetWidth / STRIPS
        val gap = Ui.dp(context, 1).toFloat()
        val through = (fed / sheetHeight).coerceAtMost(1f)
        for ((i, s) in strips.withIndex()) {
            val drop = part(0.66f + s.delay * 0.4f, 0.96f)
            val y = slotY + drop * drop * (bottom - slotY) * s.speed
            val sx = x + i * stripWidth + s.spread * Ui.dp(context, 14) * through
            from.set(picture.width * i / STRIPS, sheetTopRow.toInt(), picture.width * (i + 1) / STRIPS, picture.height)
            to.set(sx, y, sx + stripWidth - gap, y + out)
            image.alpha = (255 * (1f - drop)).toInt()
            canvas.save()
            canvas.rotate(s.tilt * through * (0.5f + drop), sx + stripWidth / 2f, y)
            canvas.drawBitmap(picture, from, to, image)
            canvas.restore()
        }
        image.alpha = 255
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
        const val STRIPS = 24
        // The slot's height down the page.
        const val SLOT = 0.62f
    }
}
