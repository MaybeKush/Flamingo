/*
 * Copyright (c) 2026 Auxio Project
 * PlayerMorph.kt is part of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
 
package org.oxycblt.auxio.playback.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.text.Layout
import android.text.TextPaint
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import java.text.Bidi
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.oxycblt.auxio.R
import org.oxycblt.auxio.image.CoverView
import org.oxycblt.auxio.ui.anchorX
import org.oxycblt.auxio.ui.copyPicture
import org.oxycblt.auxio.ui.retro.PixelFrame
import org.oxycblt.auxio.ui.retro.isRetro
import org.oxycblt.auxio.util.getColorCompat

/** Carries the cover and titles between the mini player and the full one as the sheet moves. */
class PlayerMorph(private val sheet: ViewGroup, private val bar: View, private val panel: View) {
    private val __texts = mutableListOf<TextCopy>()
    private val __hidden = LinkedHashMap<View, Float>()
    private var __cover: CoverCopy? = null

    fun update(ratio: Float) {
        if (ratio <= 0.001f || ratio >= 0.999f) {
            stop()
            return
        }
        if (__texts.isEmpty() && __cover == null) start()
        // Front loaded, so pulling the player down changes it right away
        val eased: Float = ratio * ratio
        __hidden.keys.forEach { it.alpha = 0f }
        // Text gets down faster than the cover grows, or they'd run into each other
        val drop: Float = ratio.pow(1.3f)
        __texts.forEach { it.place(eased, drop) }
        __cover?.place(eased)
    }

    fun stop() {
        if (__texts.isEmpty() && __cover == null) return
        __texts.forEach { sheet.overlay.remove(it) }
        __cover?.let { sheet.overlay.remove(it) }
        __hidden.forEach { (view, alpha) -> view.alpha = alpha }
        __texts.clear()
        __hidden.clear()
        __cover = null
    }

    private fun start() {
        startCover()
        // After the cover, so they're on top of it
        carry(R.id.playback_song, R.id.playback_song)
        carry(R.id.playback_info, R.id.playback_artist)
    }

    private fun startCover() {
        val pager: ViewPager2 = panel.findViewById(R.id.playback_pager) ?: return
        val page: RecyclerView.ViewHolder? =
            (pager.getChildAt(0) as? RecyclerView)?.findViewHolderForAdapterPosition(
                pager.currentItem,
            )
        val fullCover: View = page?.itemView?.findViewById(R.id.cover) ?: return
        val miniCover: View = bar.findViewById(R.id.playback_cover) ?: return
        if (fullCover.width == 0 || miniCover.width == 0) return

        var picture: Drawable? = pictureOf(fullCover) ?: pictureOf(miniCover)
        // Retro's frame travels without a picture too
        if (picture == null && sheet.context.isRetro)
            picture = ColorDrawable(sheet.context.getColorCompat(R.color.sel_cover_bg).defaultColor)
        if (picture != null) {
            // Everything drawn on the cover goes along, so the swap shows nothing
            val onCover: List<View> = onCoverOf(pager)
            // Grown to fit what hangs off the cover's edge
            val decorArea = RectF(rectOf(pager))
            onCover.forEach { decorArea.union(drawnRectOf(it)) }
            val copy =
                CoverCopy(
                    sheet.context,
                    picture,
                    decorOf(decorArea, onCover),
                    decorArea,
                    rectOf(miniCover),
                    rectOf(fullCover),
                    (miniCover as? CoverView)?.cornerPx ?: 0f,
                    (fullCover as? CoverView)?.cornerPx ?: 0f,
                    (miniCover as? CoverView)?.frameCopy(),
                    (fullCover as? CoverView)?.frameCopy(),
                )
            copy.layout(0, 0, sheet.width, sheet.height)
            sheet.overlay.add(copy)
            __cover = copy
            hide(miniCover)
            hide(pager)
            onCover.forEach { hide(it) }
        }
    }

    private fun carry(miniId: Int, fullId: Int) {
        val mini: TextView = bar.findViewById(miniId) ?: return
        val full: TextView = panel.findViewById(fullId) ?: return
        if (mini.width == 0 || full.width == 0) return
        val copy = TextCopy(sheet.context, TextEnd(mini, ::rectOf), TextEnd(full, ::rectOf))
        copy.layout(0, 0, sheet.width, sheet.height)
        sheet.overlay.add(copy)
        __texts.add(copy)
        // Could be in the middle of fading in, it'd stay that way
        __hidden[mini] = 1f
        __hidden[full] = 1f
    }

    private fun hide(view: View) {
        if (view !in __hidden) __hidden[view] = view.alpha
    }

    // Whatever is drawn over the cover, the stars added in code included
    private fun onCoverOf(pager: View): List<View> {
        val content: ViewGroup = pager.parent as? ViewGroup ?: return listOf()
        val area: RectF = rectOf(pager)
        val over = mutableListOf<View>()
        for (i in content.indexOfChild(pager) + 1 until content.childCount) {
            val view: View = content.getChildAt(i)
            if (!view.isVisible || view.alpha == 0f || view.width == 0) continue
            // The titles fly on their own, they'd show twice
            if (view.id == R.id.playback_song || view.id == R.id.playback_artist) continue
            if (RectF.intersects(area, drawnRectOf(view))) over.add(view)
        }
        return over
    }

    private fun pictureOf(cover: View): Drawable? =
        copyPicture(
            ((cover as? ImageView) ?: ((cover as? ViewGroup)?.getChildAt(0) as? ImageView))
                ?.drawable,
        )

    // Where it's drawn, so moved and scaled views count. The bar and panel's own motion doesn't
    private fun rectOf(view: View): RectF {
        val box = RectF(0f, 0f, view.width.toFloat(), view.height.toFloat())
        // Its own scroll moves what's in it, not the view. Centered one line text has a huge one
        box.offset(view.scrollX.toFloat(), view.scrollY.toFloat())
        var current: View = view
        var transformed = true
        while (current !== sheet) {
            if (current === panel || current === bar) transformed = false
            if (transformed) current.matrix.mapRect(box)
            box.offset(
                (current.left - current.scrollX).toFloat(),
                (current.top - current.scrollY).toFloat(),
            )
            current = current.parent as? View ?: break
        }
        return box
    }

    private fun drawnRectOf(view: View): RectF = rectOf(view)

    // Fades, badges and buttons over the pager in one picture
    private fun decorOf(area: RectF, views: List<View>): Bitmap? {
        if (views.isEmpty() || area.width() < 1f || area.height() < 1f) return null
        val bitmap: Bitmap =
            runCatching {
                Bitmap.createBitmap(
                    area.width().toInt(),
                    area.height().toInt(),
                    Bitmap.Config.ARGB_8888,
                )
            }
                .getOrNull() ?: return null
        val canvas = Canvas(bitmap)
        for (view in views) {
            val at: RectF = drawnRectOf(view)
            val saved: Int =
                if (view.alpha < 1f) canvas.saveLayerAlpha(null, (255 * view.alpha).toInt())
                else canvas.save()
            canvas.translate(at.left - area.left, at.top - area.top)
            // Views drawn smaller than their layout, the stars and more row in Retro
            if (view.width > 0 && view.height > 0)
                canvas.scale(at.width() / view.width, at.height() / view.height)
            // Some backgrounds only draw on the GPU, those just stay out
            runCatching { view.draw(canvas) }
            canvas.restoreToCount(saved)
        }
        return bitmap
    }
}

/** The full cover the way it looks in the player, the fades and buttons on it included. */
private class CoverCopy(
    context: Context,
    private val picture: Drawable,
    private val decor: Bitmap?,
    private val decorAt: RectF,
    private val from: RectF,
    private val to: RectF,
    private val fromCorner: Float,
    private val toCorner: Float,
    private val fromFrame: Drawable?,
    private val toFrame: Drawable?,
) : View(context) {
    private var __fraction = 1f
    private val __box = RectF()
    private val __bounds = Rect()
    private val __decorBox = RectF()
    private val __clip = Path()
    private val __paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val __retro: Boolean = context.isRetro
    // Pixel art keeps one frame the whole way, it only grows
    private val __pixelFrame: PixelFrame? = (toFrame ?: fromFrame) as? PixelFrame
    private val __fromUnit: Float = (fromFrame as? PixelFrame)?.unit ?: 0f
    private val __toUnit: Float = (toFrame as? PixelFrame)?.unit ?: 0f

    fun place(fraction: Float) {
        __fraction = fraction
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val f: Float = __fraction
        __box.set(
            mix(from.left, to.left, f),
            mix(from.top, to.top, f),
            mix(from.right, to.right, f),
            mix(from.bottom, to.bottom, f),
        )
        val corner: Float = mix(fromCorner, toCorner, f)
        __box.roundOut(__bounds)
        // Mini player's frame hands over to the full one on the way
        val grown: Float = ((f - 0.25f) / 0.75f).coerceIn(0f, 1f)
        // An edge to edge player cover has none, so there it shrinks away
        val unit: Float = mix(__fromUnit, __toUnit, f)
        val pixelFrame: PixelFrame? = __pixelFrame?.takeIf { unit >= 0.5f }
        canvas.save()
        __clip.reset()
        // Retro's stepped frame clips the picture itself
        if (pixelFrame != null) {
            pixelFrame.place(__bounds, unit)
            __clip.set(pixelFrame.outer)
        } else {
            __clip.addRoundRect(__box, corner, corner, Path.Direction.CW)
        }
        canvas.clipPath(__clip)
        drawCropped(canvas)
        canvas.restore()
        if (__pixelFrame != null) pixelFrame?.draw(canvas)
        else {
            drawFrame(canvas, fromFrame, 1f - grown)
            drawFrame(canvas, toFrame, grown)
        }
        val bitmap: Bitmap = decor ?: return
        // Shrinks with the cover and is gone by halfway
        val alpha: Float =
            if (__retro) (if (f >= 0.75f) 1f else 0f) else ((f - 0.5f) / 0.5f).coerceIn(0f, 1f)
        if (alpha == 0f) return
        val sx: Float = __box.width() / to.width()
        val sy: Float = __box.height() / to.height()
        __decorBox.set(
            __box.left + (decorAt.left - to.left) * sx,
            __box.top + (decorAt.top - to.top) * sy,
            __box.left + (decorAt.right - to.left) * sx,
            __box.top + (decorAt.bottom - to.top) * sy,
        )
        __paint.alpha = (255 * alpha).toInt()
        canvas.drawBitmap(bitmap, null, __decorBox, __paint)
    }

    private fun drawFrame(canvas: Canvas, frame: Drawable?, alpha: Float) {
        if (frame == null || alpha <= 0f) return
        frame.bounds = __bounds
        if (alpha >= 1f) {
            frame.draw(canvas)
            return
        }
        val saved: Int = canvas.saveLayerAlpha(__box, (255 * alpha).toInt())
        frame.draw(canvas)
        canvas.restoreToCount(saved)
    }

    // Center crop, same as the cover itself
    private fun drawCropped(canvas: Canvas) {
        val w: Int = picture.intrinsicWidth
        val h: Int = picture.intrinsicHeight
        if (w <= 0 || h <= 0) {
            picture.setBounds(
                __box.left.toInt(),
                __box.top.toInt(),
                __box.right.toInt(),
                __box.bottom.toInt(),
            )
            picture.draw(canvas)
            return
        }
        val scale: Float = max(__box.width() / w, __box.height() / h)
        val left: Float = __box.centerX() - w * scale / 2
        val top: Float = __box.centerY() - h * scale / 2
        picture.setBounds(
            left.toInt(),
            top.toInt(),
            (left + w * scale).toInt(),
            (top + h * scale).toInt(),
        )
        picture.draw(canvas)
    }

    private fun mix(a: Float, b: Float, fraction: Float) = a + (b - a) * fraction
}

/** One end of a text's trip. Read on every frame, so a marquee or a new song just goes along. */
private class TextEnd(private val view: TextView, private val rectOf: (View) -> RectF) {
    val paint = TextPaint()
    val box = RectF()
    var text = ""
    var x = 0f
    var baseline = 0f
    var left = 0f
    var right = 0f
    // How far behind the marquee's second copy is, 0 without one
    var second = 0f
    var isRtl = false
    var isCut = false
    private var __scroll = Float.NaN

    val size: Float
        get() = view.textSize

    val color: Int
        get() = view.currentTextColor

    val fullText: String
        get() = view.text.toString()

    val fadeLength: Float
        get() = view.horizontalFadingEdgeLength.toFloat()

    fun read() {
        val layout: Layout = view.layout ?: return
        box.set(rectOf(view))
        paint.set(view.paint)
        // Letters would wobble while scaling without it
        paint.isSubpixelText = true
        // An ellipsized layout fills up what it cut with these
        text =
            layout.text
                .subSequence(layout.getLineStart(0), layout.getLineVisibleEnd(0))
                .toString()
                .replace("\uFEFF", "")
        isRtl = layout.getParagraphDirection(0) == Layout.DIR_RIGHT_TO_LEFT
        left = box.left + view.totalPaddingLeft
        right = box.right - view.totalPaddingRight
        baseline = box.top + view.totalPaddingTop + layout.getLineBaseline(0)

        var scroll = 0f
        var ghost = 0f
        if (widthOf(text) > right - left) {
            val probe = MarqueeProbe(view.scrollX.toFloat())
            view.draw(probe)
            scroll = probe.scroll
            ghost = probe.second
        }
        // Went all the way around, the second copy is now the first
        if (second > 0f && scroll < MARQUEE_JUMP_PX && __scroll > second - MARQUEE_JUMP_PX)
            __scroll -= second
        // Hidden views stop and restart their marquee, so catch up instead of jumping
        val behind: Float = scroll - __scroll
        __scroll =
            if (__scroll.isNaN() || abs(behind) < MARQUEE_JUMP_PX) scroll
            else __scroll + behind * 0.2f
        // A stopped marquee puts its dots back, those can wait until it's scrolled back too
        val isCatchingUp: Boolean = abs(scroll - __scroll) >= 1f
        isCut = layout.getEllipsisCount(0) > 0 && !isCatchingUp
        if (isCatchingUp) text = fullText
        if (ghost > 0f || !isCatchingUp) second = ghost
        x = box.left + anchorX(view) - __scroll
    }

    fun pillCopy(): Drawable? = view.background?.constantState?.newDrawable()?.mutate()

    // The view's own paint, so the copy is as wide as the real text
    fun widthOf(part: String): Float = view.paint.measureText(part)

    private companion object {
        const val MARQUEE_JUMP_PX = 12f
    }
}

/** The marquee's position isn't public, but it's what a TextView moves the canvas by. */
private class MarqueeProbe(private val ownScroll: Float) :
    Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)) {
    var scroll = 0f
    var second = 0f

    override fun translate(dx: Float, dy: Float) {
        super.translate(dx, dy)
        // The background gets moved by the view's scroll and back
        if (dy != 0f || abs(dx) == ownScroll) return
        if (dx < 0f) scroll = -dx else if (scroll > 0f) second = dx
    }
}

/** A line of text that turns from how the mini player shows it into how the full one does. */
private class TextCopy(context: Context, private val from: TextEnd, private val to: TextEnd) :
    View(context) {
    private var __fraction = 0f
    private var __drop = 0f
    private val __pill: Drawable? = to.pillCopy()
    private val __retro: Boolean = context.isRetro
    private val __edgeMatrix = Matrix()
    private val __edge =
        LinearGradient(0f, 0f, 1f, 0f, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP)
    private val __edgePaint =
        Paint().apply {
            shader = __edge
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        }

    fun place(fraction: Float, drop: Float) {
        __fraction = fraction
        __drop = drop
        from.read()
        to.read()
        // Only one of them scrolls yet, the other's dots would end up in the middle of it
        if (from.isCut != to.isCut && from.fullText == to.fullText) {
            from.text = from.fullText
            to.text = to.fullText
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val f: Float = __fraction
        val size: Float = mix(from.size, to.size, f)
        val x: Float = mix(from.x, to.x, f)
        val baseline: Float = mix(from.baseline, to.baseline, __drop)
        // Both ends only show so much of a long title
        val left: Float = mix(from.left, to.left, f)
        val right: Float = mix(from.right, to.right, f)

        // What both say stays put, only the rest changes
        val apart: Boolean = (from.isRtl || to.isRtl) && from.text != to.text
        val head: String = if (apart) "" else from.text.commonPrefixWith(to.text)
        val fromTail: String = from.text.substring(head.length)
        val toTail: String = to.text.substring(head.length)
        val headWidth: Float = mix(from.widthOf(head), to.widthOf(head), f)
        val end: Float =
            x +
                headWidth +
                max(
                    if (f < FROM_GONE) from.widthOf(fromTail) * size / from.size else 0f,
                    to.widthOf(toTail) * size / to.size,
                )
        drawPill(canvas, left, min(right, end), baseline, size / to.size)

        val color: Int =
            if (__retro) (if (f >= 0.5f) to.color else from.color)
            else ColorUtils.blendARGB(from.color, to.color, f)
        val solid: Int = ColorUtils.setAlphaComponent(color, 0xFF)
        val cutLeft: Float = left - x
        val cutRight: Float = end - right
        val cut: Boolean = cutLeft > 1f || cutRight > 1f
        val layered: Boolean = cut || Color.alpha(color) < 0xFF
        val top: Float = baseline - size * 2
        val bottom: Float = baseline + size
        val edgeLeft: Float = if (cutLeft > 1f) left else x - size
        val edgeRight: Float = if (cutRight > 1f) right else end + size
        val saved: Int =
            if (layered) canvas.saveLayerAlpha(edgeLeft, top, edgeRight, bottom, Color.alpha(color))
            else canvas.save()
        if (cut) canvas.clipRect(edgeLeft, top, edgeRight, bottom)

        drawLine(canvas, x, baseline, size, head, headWidth, fromTail, toTail, solid, 1f)
        val secondAlpha: Float =
            mix(if (from.second > 0f) 1f else 0f, if (to.second > 0f) 1f else 0f, f)
        if (secondAlpha > 0f) {
            val fromGap: Float = from.second * size / from.size
            val toGap: Float = to.second * size / to.size
            val gap: Float =
                if (fromGap == 0f) toGap else if (toGap == 0f) fromGap else mix(fromGap, toGap, f)
            val alpha: Float = if (!__retro) secondAlpha else if (secondAlpha >= 0.5f) 1f else 0f
            drawLine(
                canvas,
                x + gap,
                baseline,
                size,
                head,
                headWidth,
                fromTail,
                toTail,
                solid,
                alpha,
            )
        }
        if (cut) {
            val length: Float = mix(from.fadeLength, to.fadeLength, f)
            fadeEdge(canvas, left, min(cutLeft, length), top, bottom)
            fadeEdge(canvas, right, -min(cutRight, length), top, bottom)
        }
        canvas.restoreToCount(saved)
    }

    private fun drawLine(
        canvas: Canvas,
        x: Float,
        baseline: Float,
        size: Float,
        head: String,
        headWidth: Float,
        fromTail: String,
        toTail: String,
        color: Int,
        alpha: Float,
    ) {
        val f: Float = __fraction
        val tailX: Float = x + headWidth
        val fromWidth: Float = from.widthOf(fromTail) * size / from.size
        val toWidth: Float = to.widthOf(toTail) * size / to.size
        if (__retro) {
            drawRun(
                canvas,
                if (f >= 0.5f) to else from,
                head,
                x,
                baseline,
                headWidth,
                size,
                color,
                alpha,
            )
            // Nothing fades in pixel art, the rest gets typed out
            val typed: Int = (toTail.length * f / 0.9f).toInt().coerceAtMost(toTail.length)
            if (typed == 0)
                drawRun(canvas, from, fromTail, tailX, baseline, fromWidth, size, color, alpha)
            else {
                val letters: String = toTail.take(typed)
                val width: Float = to.widthOf(letters) * size / to.size
                drawRun(canvas, to, letters, tailX, baseline, width, size, color, alpha)
            }
            return
        }
        // The thin letters stay under the bold ones until those cover them, so it never gets dim
        val thin: Float = ((1f - f) / 0.3f).coerceIn(0f, 1f)
        drawWords(canvas, from, head, x, baseline, size, color, alpha * thin)
        drawWords(canvas, to, head, x, baseline, size, color, alpha * f)
        val leaving: Float = ((FROM_GONE - f) / 0.5f).coerceIn(0f, 1f)
        val coming: Float = (f / 0.6f).coerceIn(0f, 1f)
        drawRun(canvas, from, fromTail, tailX, baseline, fromWidth, size, color, alpha * leaving)
        drawRun(canvas, to, toTail, tailX, baseline, toWidth, size, color, alpha * coming)
    }

    // Word by word, or thin and bold letters drift apart along a long title
    private fun drawWords(
        canvas: Canvas,
        end: TextEnd,
        text: String,
        x: Float,
        baseline: Float,
        size: Float,
        color: Int,
        alpha: Float,
    ) {
        val f: Float = __fraction
        // Right to left words don't go in this order
        val isWhole: Boolean = Bidi.requiresBidi(text.toCharArray(), 0, text.length)
        var start = 0
        var left = 0f
        while (start < text.length) {
            val space: Int = if (isWhole) -1 else text.indexOf(' ', start)
            val next: Int = if (space < 0) text.length else space + 1
            val before: String = text.substring(0, next)
            val right: Float = mix(from.widthOf(before), to.widthOf(before), f)
            drawRun(
                canvas,
                end,
                text.substring(start, next),
                x + left,
                baseline,
                right - left,
                size,
                color,
                alpha,
            )
            start = next
            left = right
        }
    }

    // Drawn at its own size and scaled, so the letters sit the same as in the real view
    private fun drawRun(
        canvas: Canvas,
        end: TextEnd,
        text: String,
        x: Float,
        baseline: Float,
        width: Float,
        size: Float,
        color: Int,
        alpha: Float,
    ) {
        val own: Float = end.paint.measureText(text)
        if (own <= 0f || alpha <= 0f) return
        end.paint.color = ColorUtils.setAlphaComponent(color, (255 * alpha).toInt())
        canvas.save()
        canvas.translate(x, baseline)
        canvas.scale(width / own, size / end.size)
        canvas.drawText(text, 0f, 0f, end.paint)
        canvas.restore()
    }

    private fun drawPill(
        canvas: Canvas,
        left: Float,
        right: Float,
        baseline: Float,
        scale: Float,
    ) {
        val pill: Drawable = __pill ?: return
        val alpha: Float = ((__fraction - 0.5f) / 0.5f).coerceIn(0f, 1f)
        if (alpha == 0f) return
        pill.alpha = (255 * alpha).toInt()
        pill.setBounds(
            (to.box.left - to.left).toInt(),
            (to.box.top - to.baseline).toInt(),
            ((right - left) / scale + to.box.right - to.right).toInt(),
            (to.box.bottom - to.baseline).toInt(),
        )
        canvas.save()
        canvas.translate(left, baseline)
        canvas.scale(scale, scale)
        pill.draw(canvas)
        canvas.restore()
    }

    // Goes from gone at the edge to fully there, a negative length points left
    private fun fadeEdge(canvas: Canvas, edge: Float, length: Float, top: Float, bottom: Float) {
        if (abs(length) < 1f) return
        __edgeMatrix.setScale(length, 1f)
        __edgeMatrix.postTranslate(edge, 0f)
        __edge.setLocalMatrix(__edgeMatrix)
        canvas.drawRect(
            min(edge, edge + length),
            top,
            max(edge, edge + length),
            bottom,
            __edgePaint,
        )
    }

    private fun mix(a: Float, b: Float, fraction: Float) = a + (b - a) * fraction

    private companion object {
        const val FROM_GONE = 0.8f
    }
}
