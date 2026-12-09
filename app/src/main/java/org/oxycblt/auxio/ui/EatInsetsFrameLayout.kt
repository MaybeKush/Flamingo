/*
 * Copyright (c) 2025 Auxio Project
 * EatInsetsFrameLayout.kt is part of Auxio.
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
 
package org.oxycblt.auxio.ui

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Picture
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.SparseArray
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.Window
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.annotation.AttrRes
import androidx.core.animation.doOnEnd
import androidx.core.view.children
import com.google.android.material.color.MaterialColors
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.min
import org.oxycblt.auxio.ui.acrylic.AcrylicDrawable
import org.oxycblt.auxio.ui.acrylic.acrylicPage
import org.oxycblt.auxio.ui.acrylic.isAcrylic
import org.oxycblt.auxio.ui.glass.isGlass
import org.oxycblt.auxio.ui.glass.isSeeThrough
import org.oxycblt.auxio.ui.retro.pixelSteps

/**
 * A [FrameLayout] that works around the pre-Android 10 behavior of propagating mutated insets to
 * sibling views. Wrap this around views that to isolate mutated window insets.
 *
 * Given [pages], it also lets the user drag sideways between them.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
class EatInsetsFrameLayout
@JvmOverloads
constructor(context: Context, attrs: AttributeSet? = null, @AttrRes defStyleAttr: Int = 0) :
    FrameLayout(context, attrs, defStyleAttr) {
    interface Pages {
        val current: Int

        /** The page after (1) or before (-1) the current one, if there is one. */
        fun neighbour(direction: Int): Int?

        fun open(page: Int)

        /** Where the bars over the bottom of the page start, in window coordinates. */
        fun coveredFrom(): Int
    }

    /** What a sideways swipe moves between, null disables it. */
    var pages: Pages? = null

    /** The page being dragged in. A view of its own, so the glass bars can look through it. */
    val peek: View =
        object : View(context) {
            override fun onDraw(canvas: Canvas) = drawPeek(canvas)
        }
    private val slop: Int = ViewConfiguration.get(context).scaledTouchSlop
    private val flingSpeed: Int = ViewConfiguration.get(context).scaledMinimumFlingVelocity * 6
    // What each page looked like when it was last left
    private val snapshots = SparseArray<Bitmap>()
    // What's under the bars, only kept in glass where they show it
    private val strips = SparseArray<Picture>()
    private val fillPaint =
        Paint().apply {
            color =
                MaterialColors.getColor(
                    context,
                    com.google.android.material.R.attr.colorSurface,
                    0xFF000000.toInt(),
                )
        }
    private val snapshotPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var __downX = 0f
    private var __downY = 0f
    private var __tracking = false
    private var __dragging = false
    private var __startX = 0f
    private var __offset = 0f
    private var __cover: Int? = null
    private var __coverAlpha = 255
    private var __anim: ValueAnimator? = null
    private var __velocity: VelocityTracker? = null
    private val __fadeCover = Runnable {
        __anim =
            ValueAnimator.ofInt(255, 0).apply {
                duration = 120
                pixelSteps(context)
                addUpdateListener {
                    __coverAlpha = it.animatedValue as Int
                    updatePeek()
                }
                doOnEnd { dropCover() }
                start()
            }
    }

    init {
        clipToPadding = false
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        // Last, so it draws over the page it covers
        peek.visibility = View.INVISIBLE
        addView(
            peek,
            LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (pages == null) return false
        track(ev)
        return __dragging
    }

    // Also gets the whole swipe when nothing under the finger wanted it, like on an empty page
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (pages == null) return false
        track(event)
        return true
    }

    /** Keeps a picture of the current page, to show the next time it's dragged back in. */
    fun snapshot() {
        val pages: Pages = pages ?: return
        if (Build.VERSION.SDK_INT < 26 || __cover != null || __offset != 0f || width == 0) return
        val window: Window = window() ?: return
        val at = IntArray(2)
        getLocationInWindow(at)
        val bottom: Int = min(at[1] + height, pages.coveredFrom())
        // Mostly covered by the player, not worth keeping
        if (bottom - at[1] < height / 2) return
        val page: Int = pages.current
        // 565 would band the blobs
        val config: Bitmap.Config =
            if (context.isSeeThrough) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
        val shot: Bitmap = Bitmap.createBitmap(width, bottom - at[1], config)
        // Reads the screen itself, drawing the views by hand would choke on the covers
        val blobs = if (context.isAcrylic) acrylicPage() else null
        val backdropAt = IntArray(2)
        blobs?.first?.getLocationInWindow(backdropAt)
        runCatching {
            PixelCopy.request(
                window,
                Rect(at[0], at[1], at[0] + width, bottom),
                shot,
                { result ->
                    if (result != PixelCopy.SUCCESS || blobs == null) return@request
                    keyOutBackdrop(
                        shot,
                        page,
                        blobs.second,
                        at[0] - backdropAt[0],
                        at[1] - backdropAt[1],
                    )
                },
                Handler(Looper.getMainLooper()),
            )
        }
            .onSuccess {
                if (blobs == null) snapshots.put(page, shot)
                recordStrip(page)
            }
    }

    // The blobs are one layer on the activity and don't slide, so the picture can't carry them
    private fun keyOutBackdrop(
        shot: Bitmap,
        page: Int,
        blobs: AcrylicDrawable,
        left: Int,
        top: Int,
    ) {
        thread {
            val width: Int = shot.width
            val height: Int = shot.height
            val backdrop: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            blobs.renderInto(backdrop, left, top)
            val front = IntArray(width)
            val back = IntArray(width)
            for (y in 0 until height) {
                shot.getPixels(front, 0, width, 0, y, width, 1)
                backdrop.getPixels(back, 0, width, 0, y, width, 1)
                for (x in 0 until width) front[x] = keyed(front[x], back[x])
                shot.setPixels(front, 0, width, 0, y, width, 1)
            }
            backdrop.recycle()
            post { snapshots.put(page, shot) }
        }
    }

    // Same as the backdrop goes see-through, close to it goes partly see-through
    private fun keyed(pixel: Int, under: Int): Int {
        val diff: Int =
            maxOf(
                abs(Color.red(pixel) - Color.red(under)),
                abs(Color.green(pixel) - Color.green(under)),
                abs(Color.blue(pixel) - Color.blue(under)),
            )
        if (diff <= KEY_FROM) return Color.TRANSPARENT
        if (diff >= KEY_TO) return pixel or 0xFF000000.toInt()
        val alpha: Float = (diff - KEY_FROM) / (KEY_TO - KEY_FROM).toFloat()
        // Takes the backdrop back out, so it blends right over whatever it lands on
        val red: Int = ((Color.red(pixel) - Color.red(under) * (1f - alpha)) / alpha).toInt()
        val green: Int = ((Color.green(pixel) - Color.green(under) * (1f - alpha)) / alpha).toInt()
        val blue: Int = ((Color.blue(pixel) - Color.blue(under) * (1f - alpha)) / alpha).toInt()
        return Color.argb(
            (alpha * 255).toInt(),
            red.coerceIn(0, 255),
            green.coerceIn(0, 255),
            blue.coerceIn(0, 255),
        )
    }

    /** Takes down the picture that covers for a page while it loads. */
    fun dropCover() {
        removeCallbacks(__fadeCover)
        __cover = null
        updatePeek()
    }

    private fun drawPeek(canvas: Canvas) {
        val side: Int = if (__offset < 0) 1 else -1
        val page: Int = __cover ?: pages?.neighbour(side) ?: return
        drawPage(canvas, page)
    }

    // Sits next to the dragged page, or over the one that's loading
    private fun updatePeek() {
        val side: Int = if (__offset < 0) 1 else -1
        val covering: Boolean = __cover != null
        val dragged: Boolean = __offset != 0f && pages?.neighbour(side) != null
        peek.visibility = if (covering || dragged) View.VISIBLE else View.INVISIBLE
        peek.translationX = if (covering) 0f else __offset + side * width
        peek.alpha = if (covering) __coverAlpha / 255f else 1f
        peek.invalidate()
    }

    override fun onDetachedFromWindow() {
        __anim?.removeAllListeners()
        __anim?.cancel()
        dropCover()
        super.onDetachedFromWindow()
    }

    override fun dispatchApplyWindowInsets(insets: WindowInsets): WindowInsets {
        super.dispatchApplyWindowInsets(insets)
        return insets
    }

    private fun track(ev: MotionEvent) {
        __velocity?.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Finish off the last swipe if it's still sliding, end() on a done one would rerun
                // it
                __anim?.takeIf { it.isStarted }?.end()
                __velocity?.recycle()
                __velocity = VelocityTracker.obtain().apply { addMovement(ev) }
                __downX = ev.x
                __downY = ev.y
                __tracking = true
                __dragging = false
            }
            // Pinching is for zoom
            MotionEvent.ACTION_POINTER_DOWN -> if (!__dragging) __tracking = false
            MotionEvent.ACTION_MOVE ->
                if (__dragging) {
                    drag(ev.x - __startX)
                } else if (__tracking) {
                    val dx: Float = ev.x - __downX
                    val dy: Float = ev.y - __downY
                    // Mostly up and down belongs to the list
                    if (abs(dy) > slop * 2 && abs(dy) > abs(dx)) __tracking = false
                    else if (abs(dx) > slop * 2 && abs(dx) > abs(dy) * 2) {
                        parent?.requestDisallowInterceptTouchEvent(true)
                        // A page still loading would be kept as a black picture
                        val loading: Boolean = __cover != null
                        dropCover()
                        if (!loading) snapshot()
                        __dragging = true
                        __startX = ev.x
                    }
                }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                if (__dragging) settle(ev.actionMasked == MotionEvent.ACTION_UP)
                __tracking = false
                __dragging = false
            }
        }
    }

    private fun drag(dx: Float) {
        val side: Int = if (dx < 0) 1 else -1
        // Nothing that way, so it only gives a little
        slide(if (pages?.neighbour(side) == null) dx * 0.2f else dx)
    }

    private fun slide(offset: Float) {
        __offset = offset
        for (child in children) if (child !== peek) child.translationX = offset
        updatePeek()
    }

    private fun settle(released: Boolean) {
        __velocity?.computeCurrentVelocity(1000)
        val speed: Float = __velocity?.xVelocity ?: 0f
        val side: Int = if (__offset < 0) 1 else -1
        val next: Int? = pages?.neighbour(side)
        val flung: Boolean = abs(speed) > flingSpeed
        val onward: Boolean = (speed < 0) == (__offset < 0)
        // Flicked that way, or dragged far enough and not flicked back
        val far: Boolean = abs(__offset) > width * 0.35f
        val go: Boolean = released && next != null && __offset != 0f && (if (flung) onward else far)
        __anim =
            ValueAnimator.ofFloat(__offset, if (go) -side * width.toFloat() else 0f).apply {
                duration = 220
                interpolator = DecelerateInterpolator(1.5f)
                addUpdateListener { slide(it.animatedValue as Float) }
                doOnEnd { if (go && next != null) arrive(next) }
                start()
            }
    }

    // The real page takes a moment to show up, its picture covers until then
    private fun arrive(page: Int) {
        __cover = page
        __coverAlpha = 255
        slide(0f)
        pages?.open(page)
        postDelayed(__fadeCover, 150)
    }

    private fun drawPage(canvas: Canvas, page: Int) {
        val shot: Bitmap? = snapshots[page]
        // The picture stops where the bars start
        val top: Float = shot?.height?.toFloat() ?: 0f
        // Acrylic pages are see-through, a fill would show up as a block over the blobs
        if (!context.isAcrylic)
            canvas.drawRect(0f, top, width.toFloat(), height.toFloat(), fillPaint)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            strips[page]?.let { drawStrip(canvas, it, top) }
        if (shot == null) return
        canvas.drawBitmap(shot, 0f, 0f, snapshotPaint)
    }

    private fun drawStrip(canvas: Canvas, strip: Picture, top: Float) {
        if (!canvas.isHardwareAccelerated && strip.requiresHardwareAcceleration()) return
        canvas.save()
        canvas.clipRect(0f, top, width.toFloat(), height.toFloat())
        canvas.drawPicture(strip)
        canvas.restore()
    }

    // The screen copy can't see under the bars, and glass bars show that part, so it's drawn by
    // hand
    private fun recordStrip(page: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !context.isGlass) return
        val content: View = getChildAt(0) ?: return
        val strip = Picture()
        val canvas: Canvas = strip.beginRecording(width, height)
        canvas.translate(content.left.toFloat(), content.top.toFloat())
        runCatching { content.draw(canvas) }
        strip.endRecording()
        strips.put(page, strip)
    }

    private companion object {
        const val KEY_FROM = 10
        const val KEY_TO = 32
    }

    private fun window(): Window? {
        var current: Context = context
        while (current is ContextWrapper) {
            if (current is Activity) return current.window
            current = current.baseContext
        }
        return null
    }
}
