/*
 * Copyright (c) 2026 Auxio Project
 * PlaybackMaskableFrameLayout.kt is part of Auxio.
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
import android.util.AttributeSet
import android.view.MotionEvent
import com.google.android.material.carousel.MaskableFrameLayout
import com.google.android.material.shape.ShapeAppearanceModel
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import org.oxycblt.auxio.ui.UISettings
import org.oxycblt.auxio.ui.edgeToEdgeCover
import org.oxycblt.auxio.ui.retro.isRetro

@AndroidEntryPoint
class PlaybackMaskableFrameLayout
@JvmOverloads
constructor(context: Context, attrs: AttributeSet? = null, defStyleRes: Int = -1) :
    MaskableFrameLayout(context, attrs, defStyleRes) {
    @Inject lateinit var uiSettings: UISettings

    // The player cover picks its own corners, round mode doesn't apply to it
    val coverCorner: Float
        get() =
            if (uiSettings.edgeToEdgeCover(resources)) 0f
            else COVER_CORNER_DP * resources.displayMetrics.density

    init {
        // The pixel frame makes its own corners
        val mask: Float = if (context.isRetro) 0f else coverCorner
        shapeAppearanceModel = ShapeAppearanceModel.builder().setAllCornerSizes(mask).build()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        // MaskableFrameLayout is weird and decides to register clicks even when masked.
        // Avoid this so that we can still have steppers work in the pager.
        if (
            event.actionMasked == MotionEvent.ACTION_DOWN && !maskRectF.contains(event.x, event.y)
        ) {
            return false
        }
        return super.dispatchTouchEvent(event)
    }

    private companion object {
        const val COVER_CORNER_DP = 28f
    }
}
