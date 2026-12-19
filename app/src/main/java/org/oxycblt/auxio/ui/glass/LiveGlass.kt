/*
 * Copyright (c) 2026 Auxio Project
 * LiveGlass.kt is part of Auxio.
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
 
package org.oxycblt.auxio.ui.glass

import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RecordingCanvas
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.view.ViewParent
import android.view.ViewTreeObserver
import androidx.annotation.RequiresApi
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import org.oxycblt.auxio.ui.addSquircle
import org.oxycblt.auxio.ui.squircleReach

// The blur runs on a shrunk copy, way cheaper and looks the same
private const val SHRINK = 0.5f
// Buttons stay clearer so the bending shows, bars have text to keep readable
private const val LENS_BLUR_DP = 3f
private const val BAR_BLUR_DP = 9f
// Width of the curved edge, and how far it drags the picture
private const val BAND_DP = 18f
private const val BEND_DP = 26f

/**
 * Real glass. Blurs and bends whatever [sources] are showing behind it. Needs Android 12, bending
 * needs 13, older phones keep the [GlassDrawable] fake.
 *
 * @param sources Views behind the glass, bottom one first. The host can't be inside any of them
 * @param targets One lens behind each of these, or one over the whole host if empty
 * @param tint Laid over the glass
 * @param corner Radius for lenses that aren't buttons
 * @param bar For bars at the bottom of the screen, only their top edge curves
 * @param header For bars a list scrolls under from below, only their bottom edge curves
 * @param shown How much of the [sources] is left in the glass, 0 to 1
 * @param melt How far the glass has faded out, 0 to 1. The bottom edge goes first
 */
@RequiresApi(Build.VERSION_CODES.S)
private class LiveGlass(
    private val host: View,
    private val sources: List<View>,
    private val targets: List<View>,
    private val tint: Int,
    private val corner: () -> Float,
    private val bar: Boolean,
    private val header: Boolean,
    private val shown: () -> Float,
    private val melt: () -> Float,
) : Drawable(), ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
    private class Lens {
        val rect = RectF()
        var corner = 0f
        var squircle = false
        var alpha = 1f
        val node = RenderNode("lens")
        var shape: List<Float>? = null
    }

    private val density: Float = Resources.getSystem().displayMetrics.density
    private val wall = GlassDrawable(GlassTint.PAGE)
    private val content = RenderNode("behind")
    private val lenses = mutableListOf<Lens>()
    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tint }
    private val rimPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = density
            color = GlassTint.RIM
        }
    private val meltPaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private val path = Path()
    private val at = IntArray(2)
    private val hostAt = IntArray(2)
    private var __count = 0
    private var __state = 0

    init {
        GlassWall.watch(this)
        val blur: Float = (if (bar || header) BAR_BLUR_DP else LENS_BLUR_DP) * density * SHRINK
        content.setRenderEffect(RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP))
        host.addOnAttachStateChangeListener(this)
        if (host.isAttachedToWindow) onViewAttachedToWindow(host)
    }

    override fun onViewAttachedToWindow(v: View) {
        v.viewTreeObserver.addOnPreDrawListener(this)
    }

    override fun onViewDetachedFromWindow(v: View) {
        v.viewTreeObserver.removeOnPreDrawListener(this)
    }

    // Only redraw when something behind or under us actually changed
    override fun onPreDraw(): Boolean {
        if (!host.isShown) return true
        measure()
        var state = (__count * 31 + shown().hashCode()) * 31 + melt().hashCode()
        for (i in 0 until __count) {
            val lens: Lens = lenses[i]
            state = state * 31 + lens.rect.hashCode()
            state = state * 31 + lens.alpha.hashCode()
            state = state * 31 + lens.corner.hashCode()
        }
        host.getLocationInWindow(hostAt)
        var dirty = false
        for (source in sources) {
            source.getLocationInWindow(at)
            state = state * 31 + (at[0] - hostAt[0])
            state = state * 31 + (at[1] - hostAt[1])
            state = state * 31 + source.alpha.hashCode()
            state = state * 31 + source.isShown.hashCode()
            if (source.isShown && source.isDirty) dirty = true
        }
        if (dirty || state != __state) {
            __state = state
            invalidateSelf()
        }
        return true
    }

    private fun measure() {
        __count = 0
        if (targets.isEmpty()) {
            val lens: Lens = next()
            lens.rect.set(bounds)
            lens.corner = corner()
            lens.squircle = false
            lens.alpha = 1f
            return
        }
        host.getLocationInWindow(hostAt)
        for (target in targets) {
            if (target.visibility != View.VISIBLE || target.width == 0 || target.alpha == 0f)
                continue
            target.getLocationInWindow(at)
            val lens: Lens = next()
            // The window position is the turned and scaled corner, so go by the middle
            val width: Float = target.width * target.scaleX
            val height: Float = target.height * target.scaleY
            val turn: Double = Math.toRadians(target.rotation.toDouble())
            val centerX: Float =
                at[0] - hostAt[0] + (cos(turn) * width / 2 - sin(turn) * height / 2).toFloat()
            val centerY: Float =
                at[1] - hostAt[1] + (sin(turn) * width / 2 + cos(turn) * height / 2).toFloat()
            lens.rect.set(
                centerX - width / 2,
                centerY - height / 2,
                centerX + width / 2,
                centerY + height / 2,
            )
            lens.alpha = target.alpha
            lens.squircle = target is MaterialButton
            if (target is MaterialButton) {
                lens.rect.top += target.insetTop * target.scaleY
                lens.rect.bottom -= target.insetBottom * target.scaleY
            } else if (target is Chip) {
                // The touch area is taller than the chip drawn in it
                val gap: Float = max(0f, (target.height - target.chipMinHeight) / 2f)
                lens.rect.top += gap
                lens.rect.bottom -= gap
                lens.corner = target.shapeAppearanceModel.topLeftCornerSize.getCornerSize(lens.rect)
            } else {
                lens.corner = corner()
            }
        }
    }

    private fun next(): Lens {
        if (__count == lenses.size) lenses.add(Lens())
        return lenses[__count++]
    }

    override fun draw(canvas: Canvas) {
        val gone: Float = melt()
        if (gone >= 1f) return
        if (!canvas.isHardwareAccelerated) return drawFlat(canvas)
        measure()
        if (__count == 0) return

        val pad: Float = BEND_DP * density
        val region = RectF(lenses[0].rect)
        for (i in 1 until __count) region.union(lenses[i].rect)
        region.inset(-pad, -pad)
        if (region.width() <= 2 * pad || region.height() <= 2 * pad) return
        record(region)

        val layer: Int = if (gone > 0f) canvas.saveLayer(RectF(bounds), null) else -1
        for (i in 0 until __count) {
            val lens: Lens = lenses[i]
            val rect: RectF = lens.rect
            if (rect.isEmpty) continue
            val left: Int = (rect.left - pad).toInt()
            val top: Int = (rect.top - pad).toInt()
            val node: RenderNode = lens.node
            node.setPosition(
                left,
                top,
                ceil(rect.right + pad).toInt(),
                ceil(rect.bottom + pad).toInt(),
            )
            node.alpha = lens.alpha
            val recording: RecordingCanvas = node.beginRecording()
            recording.translate(region.left - left, region.top - top)
            recording.scale(1 / SHRINK, 1 / SHRINK)
            recording.drawRenderNode(content)
            node.endRecording()

            val radius: Float = min(lens.corner, min(rect.width(), rect.height()) / 2)
            canvas.save()
            canvas.clipRect(rect)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                bend(lens, left, top, radius, pad)
                canvas.drawRenderNode(node)
            } else {
                path.rewind()
                path.addLens(lens, radius)
                canvas.clipPath(path)
                canvas.drawRenderNode(node)
                canvas.drawPath(path, tintPaint)
                canvas.drawPath(path, rimPaint)
            }
            canvas.restore()
        }
        if (layer < 0) return
        val top: Int = Color.argb(1f - gone, 1f, 1f, 1f)
        val bottom: Int = Color.argb(max(0f, 1f - gone * 5), 1f, 1f, 1f)
        meltPaint.shader =
            LinearGradient(
                0f,
                bounds.top.toFloat(),
                0f,
                bounds.bottom.toFloat(),
                top,
                bottom,
                Shader.TileMode.CLAMP,
            )
        canvas.drawRect(bounds, meltPaint)
        canvas.restoreToCount(layer)
    }

    // Copies of the screen can't blur, tint and rim keep the glass from popping in after
    private fun drawFlat(canvas: Canvas) {
        measure()
        for (i in 0 until __count) {
            val rect: RectF = lenses[i].rect
            val radius: Float = min(lenses[i].corner, min(rect.width(), rect.height()) / 2)
            path.rewind()
            path.addLens(lenses[i], radius)
            canvas.drawPath(path, tintPaint)
            if (!bar && !header) canvas.drawPath(path, rimPaint)
        }
    }

    private fun Path.addLens(lens: Lens, radius: Float) =
        if (lens.squircle) addSquircle(lens.rect)
        else addRoundRect(lens.rect, radius, radius, Path.Direction.CW)

    // What's behind the glass, wall first so there are no holes
    private fun record(region: RectF) {
        val width: Int = ceil(region.width() * SHRINK).toInt()
        val height: Int = ceil(region.height() * SHRINK).toInt()
        content.setPosition(0, 0, width, height)
        val canvas: RecordingCanvas = content.beginRecording()
        canvas.scale(SHRINK, SHRINK)
        canvas.translate(-region.left, -region.top)
        host.getLocationInWindow(hostAt)
        val screen = Resources.getSystem().displayMetrics
        canvas.save()
        canvas.translate(-hostAt[0].toFloat(), -hostAt[1].toFloat())
        wall.setBounds(
            0,
            0,
            max(screen.widthPixels, host.rootView.width),
            max(screen.heightPixels, host.rootView.height),
        )
        wall.draw(canvas)
        canvas.restore()
        val kept: Float = shown()
        for (source in sources) {
            val alpha: Float = source.alpha * kept
            if (!source.isShown || source.width == 0 || alpha == 0f) continue
            source.getLocationInWindow(at)
            canvas.save()
            canvas.translate((at[0] - hostAt[0]).toFloat(), (at[1] - hostAt[1]).toFloat())
            canvas.clipRect(0, 0, source.width, source.height)
            if (alpha < 1f) {
                canvas.saveLayerAlpha(
                    0f,
                    0f,
                    source.width.toFloat(),
                    source.height.toFloat(),
                    (alpha * 255).toInt(),
                )
                source.draw(canvas)
                canvas.restore()
            } else {
                source.draw(canvas)
            }
            canvas.restore()
        }
        content.endRecording()
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun bend(lens: Lens, left: Int, top: Int, radius: Float, pad: Float) {
        val box = RectF(lens.rect)
        box.offset(-left.toFloat(), -top.toFloat())
        // Edges pushed outside the clip don't curve
        if (bar) box.bottom += pad * 2
        if (header) box.top -= pad * 2
        if ((bar || header) && radius == 0f) box.inset(-pad * 2, 0f)
        val reachX: Float = if (lens.squircle) squircleReach(box.width(), box.height()) else 0f
        val reachY: Float = if (lens.squircle) squircleReach(box.height(), box.width()) else 0f
        val shape = listOf(box.left, box.top, box.right, box.bottom, radius, reachX)
        if (shape == lens.shape) return
        lens.shape = shape
        val shader = RuntimeShader(REFRACTION)
        shader.setFloatUniform("box", box.left, box.top, box.right, box.bottom)
        shader.setFloatUniform("radius", radius)
        shader.setFloatUniform("reach", reachX, reachY)
        val thin: Float = min(box.width(), box.height()) / 2
        shader.setFloatUniform("band", min(BAND_DP * density, thin))
        shader.setFloatUniform("bend", min(BEND_DP * density, thin))
        shader.setFloatUniform("line", density)
        shader.setColorUniform("tint", tint)
        lens.node.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"))
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

// Reach is how far a squircle's corners go (see Squircle.kt), 0 for plain rounded ones.
// Near the edge it looks further in, like a thick rounded rim would. Colors split a little
private const val REFRACTION =
    """
uniform shader content;
uniform float4 box;
uniform float radius;
uniform float2 reach;
uniform float band;
uniform float bend;
uniform float line;
layout(color) uniform half4 tint;

float edge(float2 p) {
    float2 half_size = (box.zw - box.xy) * 0.5;
    float2 past = abs(p - box.xy - half_size) - half_size;
    if (reach.x > 0.0) {
        float2 c = max(past + reach, 0.0) / reach;
        float2 cubed = c * c * c;
        float size = max(pow(dot(cubed, c), 0.25), 0.001);
        return (size - 1.0) / max(length(cubed / reach) / (size * size * size), 0.0001);
    }
    float2 q = past + radius;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
}

half4 main(float2 p) {
    float d = edge(p);
    if (d > 0.5) return half4(0.0);
    float2 slope = float2(
        edge(p + float2(1.0, 0.0)) - edge(p - float2(1.0, 0.0)),
        edge(p + float2(0.0, 1.0)) - edge(p - float2(0.0, 1.0)));
    float2 normal = slope / max(length(slope), 0.001);
    float curve = 1.0 - clamp(-d / band, 0.0, 1.0);
    float2 shift = -normal * bend * curve * curve;

    half3 color = half3(
        content.eval(p + shift * 1.12).r,
        content.eval(p + shift).g,
        content.eval(p + shift * 0.88).b);
    color = mix(color, tint.rgb, tint.a);

    float facing = abs(dot(normal, normalize(float2(-0.35, -1.0))));
    float rim = clamp(1.0 - abs(d + line) / line, 0.0, 1.0);
    color += half(curve * curve * curve * facing * 0.16 + rim * (0.14 + facing * 0.34));

    return half4(color, 1.0) * half(clamp(0.5 - d, 0.0, 1.0));
}
"""

/** Puts real glass behind this view, if the phone can do it. */
fun View.liveGlass(
    vararg sources: View?,
    targets: List<View> = listOf(),
    tint: Int = GlassTint.LENS,
    corner: () -> Float = { 0f },
    bar: Boolean = false,
    header: Boolean = false,
    shown: () -> Float = { 1f },
    melt: () -> Float = { 0f },
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    // Glass inside what it's looking through would draw itself forever
    val parents: List<ViewParent> = generateSequence<ViewParent>(parent) { it.parent }.toList()
    val behind: List<View> =
        sources.filterNotNull().filterNot { source -> parents.any { it === source } }
    background = LiveGlass(this, behind, targets, tint, corner, bar, header, shown, melt)
}
