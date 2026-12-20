/*
 * Copyright (c) 2021 Auxio Project
 * AuxioRecyclerView.kt is part of Auxio.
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
 
package org.oxycblt.auxio.list.recycler

import android.content.Context
import android.graphics.Rect
import android.os.Parcelable
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.view.WindowInsets
import android.view.animation.AnimationUtils
import androidx.annotation.AttrRes
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import kotlin.math.abs
import org.oxycblt.auxio.R
import org.oxycblt.auxio.image.coil.ScrollGate
import org.oxycblt.auxio.ui.retro.PixelBeat
import org.oxycblt.auxio.ui.retro.PixelItemAnimator
import org.oxycblt.auxio.ui.retro.TouchFps
import org.oxycblt.auxio.ui.retro.isRetro
import org.oxycblt.auxio.util.systemBarInsetsCompat

/**
 * A [RecyclerView] with a few QoL extensions, such as:
 * - Automatic edge-to-edge support
 * - Automatic [setHasFixedSize] setup
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
open class AuxioRecyclerView
@JvmOverloads
constructor(context: Context, attrs: AttributeSet? = null, @AttrRes defStyleAttr: Int = 0) :
    RecyclerView(context, attrs, defStyleAttr) {
    private val initialPaddingBottom = paddingBottom
    private var savedState: Parcelable? = null
    private var __lastScroll = 0L

    init {
        // Prevent children from being clipped by window insets
        clipToPadding = false
        // Auxio's non-dialog RecyclerViews never change their size based on adapter contents,
        // so we can enable fixed-size optimizations.
        setHasFixedSize(true)
        // Keep more rows bound-but-detached so scrolling back and forth skips rebinding them
        setItemViewCacheSize(ITEM_CACHE_SIZE)
        // Change animations cross-fade the whole row on every rebind, which only costs frames
        if (context.isRetro) itemAnimator = PixelItemAnimator()
        (itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
    }

    // The fling after letting go reposts itself every frame, so it waits for the next beat instead
    override fun postOnAnimation(action: Runnable) {
        if (!TouchFps.on || scrollState != SCROLL_STATE_SETTLING) {
            super.postOnAnimation(action)
            return
        }
        postOnAnimationDelayed(
            action,
            PixelBeat.untilNext(AnimationUtils.currentAnimationTimeMillis()),
        )
    }

    final override fun setHasFixedSize(hasFixedSize: Boolean) {
        // Prevent a this leak by marking setHasFixedSize as final.
        super.setHasFixedSize(hasFixedSize)
    }

    final override fun addItemDecoration(decor: ItemDecoration) {
        super.addItemDecoration(decor)
    }

    override fun onScrolled(dx: Int, dy: Int) {
        super.onScrolled(dx, dy)
        if (dy == 0) return
        val now: Long = SystemClock.uptimeMillis()
        val elapsed: Long = (now - __lastScroll).coerceIn(1L, 100L)
        __lastScroll = now
        if (abs(dy).toFloat() / elapsed > FAST_DP_PER_MS * resources.displayMetrics.density)
            ScrollGate.hurry()
        // MainFragment listens here to hide the nav bar and player while scrolling down
        // Only the finger brings them back, not the app moving a list itself, but that still
        // tells how much scroll is left upward
        val byApp: Boolean = dy < 0 && scrollState == SCROLL_STATE_IDLE
        val moved: Int = if (byApp) 0 else dy
        val upRoom: Int = computeVerticalScrollOffset()
        val shown: Boolean = onScreen()
        // Any view up the tree can listen, MainFragment on the root, Home for its title bars
        var listener: View? = this
        while (listener != null) {
            (listener.getTag(R.id.tag_scroll_hook) as? ScrollHook)?.onScroll(moved, upRoom, shown)
            listener = listener.parent as? View
        }
    }

    // Pages waiting beside the shown one scroll too when the room around the lists changes
    private fun onScreen(): Boolean {
        val shown = Rect()
        return getGlobalVisibleRect(shown) && shown.width() > width / 2
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        // Update the RecyclerView's padding such that the bottom insets are applied
        // while still preserving bottom padding.
        updatePadding(bottom = initialPaddingBottom + insets.systemBarInsetsCompat.bottom)
        if (savedState != null) {
            // State restore happens before we get insets, so there will be scroll drift unless
            // we restore the state after the insets are applied.
            // We must only do this once, otherwise we'll get jumpy behavior.
            super.onRestoreInstanceState(savedState)
            savedState = null
        }
        return insets
    }

    override fun onRestoreInstanceState(state: Parcelable?) {
        super.onRestoreInstanceState(state)
        savedState = state
    }
}

/** How wide the touch dead space at the sides of the window is, 0 when it isn't in effect. */
fun interface EdgeDeadSpace {
    fun widthPx(): Int
}

/**
 * Gets the vertical scroll amount of any [AuxioRecyclerView] in the window, with how much is left
 * to scroll upward and if that list is the one on screen.
 */
fun interface ScrollHook {
    fun onScroll(dy: Int, upRoom: Int, onScreen: Boolean)
}

private const val ITEM_CACHE_SIZE = 20
// About 30 rows a second
private const val FAST_DP_PER_MS = 2f
