/*
 * Copyright (c) 2022 Auxio Project
 * PlaybackBottomSheetBehavior.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.RectF
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.graphics.ColorUtils
import com.google.android.material.R as MR
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import org.oxycblt.auxio.R
import org.oxycblt.auxio.ui.BaseBottomSheetBehavior
import org.oxycblt.auxio.ui.UISettings
import org.oxycblt.auxio.ui.edgeToEdgeCover
import org.oxycblt.auxio.ui.glass.GlassDrawable
import org.oxycblt.auxio.ui.glass.GlassTint
import org.oxycblt.auxio.ui.glass.isGlass
import org.oxycblt.auxio.ui.retro.Sfx
import org.oxycblt.auxio.ui.retro.addSheetSfx
import org.oxycblt.auxio.ui.retro.isRetro
import org.oxycblt.auxio.util.getAttrColorCompat
import org.oxycblt.auxio.util.getColorCompat
import org.oxycblt.auxio.util.getDimenPixels
import org.oxycblt.auxio.util.replaceSystemBarInsetsCompat
import org.oxycblt.auxio.util.systemBarInsetsCompat

/**
 * The [BaseBottomSheetBehavior] for the playback bottom sheet. This bottom sheet
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
class PlaybackBottomSheetBehavior<V : View>(context: Context, attributeSet: AttributeSet?) :
    BaseBottomSheetBehavior<V>(context, attributeSet) {
    lateinit var sheetBackgroundDrawable: MaterialShapeDrawable
    /** How far into the status bar the expanded sheet reaches, only with the full cover. */
    var topShift = 0
        private set

    fun makeBackgroundDrawable(context: Context) {
        sheetBackgroundDrawable =
            MaterialShapeDrawable.createWithElevationOverlay(context).apply {
                fillColor = context.getAttrColorCompat(MR.attr.colorSurfaceContainerLow)
                if (context.isRetro) {
                    strokeColor = context.getColorCompat(R.color.retro_outline)
                    strokeWidth = 3 * context.resources.displayMetrics.density
                }
                // Only the rim, the pane under this does the filling
                if (context.isGlass) {
                    fillColor = ColorStateList.valueOf(Color.TRANSPARENT)
                    strokeColor = ColorStateList.valueOf(GlassTint.RIM)
                    strokeWidth = context.resources.displayMetrics.density
                }
                shapeAppearanceModel =
                    if (uiSettings.roundMode) {
                        ShapeAppearanceModel.builder(
                                context,
                                R.style.ShapeAppearance_Auxio_BottomSheet,
                                MR.style.ShapeAppearanceOverlay_Material3_Corner_Top,
                            )
                            .build()
                    } else {
                        ShapeAppearanceModel.Builder().build()
                    }
            }
    }

    init {
        isHideable = true
        addSheetSfx(Sfx.PLAYER_SHOW, Sfx.PLAYER_HIDE)
    }

    override fun getIdealBarHeight(context: Context) =
        context.getDimenPixels(R.dimen.size_touchable_large)

    // Hack around issue where the playback sheet will try to intercept nested scrolling events
    // before the queue sheet.
    override fun onInterceptTouchEvent(parent: CoordinatorLayout, child: V, event: MotionEvent) =
        super.onInterceptTouchEvent(parent, child, event) && state != STATE_EXPANDED

    // Note: This is an extension to Auxio's vendored BottomSheetBehavior
    override fun isHideableWhenDragging() = false

    override fun createBackground(context: Context, uiSettings: UISettings) =
        LayerDrawable(
            arrayOf(
                // Add another colored background so that there is always an obscuring
                // element even as the actual "background" element is faded out.
                if (context.isGlass) glassPane()
                else
                    MaterialShapeDrawable(sheetBackgroundDrawable.shapeAppearanceModel).apply {
                        fillColor = sheetBackgroundDrawable.fillColor
                    },
                sheetBackgroundDrawable,
            ),
        )

    private fun glassPane() =
        GlassDrawable(
            glassTint(0f),
            corner =
                sheetBackgroundDrawable.shapeAppearanceModel.topLeftCornerSize.getCornerSize(
                    RectF(),
                ),
        )

    /** As dark as the mini player at rest, as light as the player before that fades in. */
    fun glassTint(ratio: Float): Int {
        // No live glass on the mini player before Android 12
        val rest: Int =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) GlassTint.BAR_PANE
            else GlassTint.PANE
        val at: Float = (ratio / 0.6f).coerceIn(0f, 1f)
        return ColorUtils.blendARGB(rest, GlassTint.PLAYER, at * at * (3f - 2f * at))
    }

    override fun applyWindowInsets(child: View, insets: WindowInsets): WindowInsets {
        super.applyWindowInsets(child, insets)
        // Offset our expanded panel by the size of the playback bar, as that is shown when
        // we slide up the panel.
        val bars = insets.systemBarInsetsCompat
        topShift = if (uiSettings.edgeToEdgeCover(child.resources)) bars.top else 0
        expandedOffset = bars.top - topShift
        return insets.replaceSystemBarInsetsCompat(
            bars.left,
            bars.top,
            bars.right,
            expandedOffset + bars.bottom,
        )
    }
}
