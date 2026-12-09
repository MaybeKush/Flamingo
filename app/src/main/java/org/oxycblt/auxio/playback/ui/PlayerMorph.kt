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
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import kotlin.math.max
import org.oxycblt.auxio.R
import org.oxycblt.auxio.image.CoverView
import org.oxycblt.auxio.ui.Ghost
import org.oxycblt.auxio.ui.copyPicture
import org.oxycblt.auxio.ui.retro.PixelFrame
import org.oxycblt.auxio.ui.retro.isRetro
import org.oxycblt.auxio.ui.spotOf
import org.oxycblt.auxio.ui.textGhost

/** Carries the cover and titles between the mini player and the full one as the sheet moves. */
class PlayerMorph(private val sheet: ViewGroup, private val bar: View, private val panel: View) {
    private val __ghosts = mutableListOf<Ghost>()
    private val __hidden = LinkedHashMap<View, Float>()
    private var __cover: CoverCopy? = null

    fun update(ratio: Float) {
        if (ratio <= 0.001f || ratio >= 0.999f) {
            stop()
            return
        }
        if (__ghosts.isEmpty() && __cover == null) start()
        // Front loaded, so pulling the player down changes it right away
        val eased: Float = ratio * ratio
        __hidden.keys.forEach { it.alpha = 0f }
        __ghosts.forEach { it.place(eased) }
        __cover?.place(eased)
    }

    fun stop() {
        if (__ghosts.isEmpty() && __cover == null) return
        __ghosts.forEach { sheet.overlay.remove(it.view) }
        __cover?.let { sheet.overlay.remove(it) }
        __hidden.forEach { (view, alpha) -> view.alpha = alpha }
        __ghosts.clear()
        __hidden.clear()
        __cover = null
    }

    private fun start() {
        val pager: ViewPager2 = panel.findViewById(R.id.playback_pager) ?: return
        val page: RecyclerView.ViewHolder? =
            (pager.getChildAt(0) as? RecyclerView)?.findViewHolderForAdapterPosition(
                pager.currentItem,
            )
        val fullCover: View = page?.itemView?.findViewById(R.id.cover) ?: return
        val miniCover: View = bar.findViewById(R.id.playback_cover) ?: return
        if (fullCover.width == 0 || miniCover.width == 0) return

        val picture: Drawable? = pictureOf(fullCover) ?: pictureOf(miniCover)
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
        carry(R.id.playback_song, R.id.playback_song)
        carry(R.id.playback_info, R.id.playback_artist)
        __ghosts.forEach { sheet.overlay.add(it.view) }
    }

    private fun carry(miniId: Int, fullId: Int) {
        val mini: TextView = bar.findViewById(miniId) ?: return
        val full: TextView = panel.findViewById(fullId) ?: return
        if (mini.width == 0 || full.width == 0) return
        __ghosts.add(Ghost(textGhost(full), sheet.spotOf(mini), sheet.spotOf(full)))
        hide(mini)
        hide(full)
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

    private fun rectOf(view: View): RectF {
        val box = Rect(0, 0, view.width, view.height)
        sheet.offsetDescendantRectToMyCoords(view, box)
        return RectF(box)
    }

    // The slider gets moved with x, which the layout offsets don't include
    private fun drawnRectOf(view: View): RectF =
        rectOf(view).apply { offset(view.translationX, view.translationY) }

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
        // Mini player's frame hands over to the full one on the way, pixel art just swaps
        val grown: Float =
            if (__retro) (if (f >= 0.6f) 1f else 0f) else ((f - 0.25f) / 0.75f).coerceIn(0f, 1f)
        canvas.save()
        __clip.reset()
        // Retro's stepped frame clips the picture itself, once it's the one showing
        if (toFrame is PixelFrame && grown >= 0.5f) {
            toFrame.bounds = __bounds
            __clip.set(toFrame.outer)
        } else {
            __clip.addRoundRect(__box, corner, corner, Path.Direction.CW)
        }
        canvas.clipPath(__clip)
        drawCropped(canvas)
        canvas.restore()
        drawFrame(canvas, fromFrame, 1f - grown)
        drawFrame(canvas, toFrame, grown)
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
