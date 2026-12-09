/*
 * Copyright (c) 2026 Auxio Project
 * RetroViewInflater.kt is part of Auxio.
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
 
package org.oxycblt.auxio.ui.retro

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.ImageView
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.AppCompatImageButton
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.theme.MaterialComponentsViewInflater

/**
 * android:src and android:drawableStart skip [PixelResources], so those get set a second time.
 * Named by the Retro theme, keep it in the proguard rules.
 */
class RetroViewInflater : MaterialComponentsViewInflater() {
    override fun createImageView(context: Context, attrs: AttributeSet): AppCompatImageView =
        super.createImageView(context, attrs).also { it.pixelate(attrs) }

    override fun createImageButton(context: Context, attrs: AttributeSet): AppCompatImageButton =
        super.createImageButton(context, attrs).also { it.pixelate(attrs) }

    override fun createTextView(context: Context, attrs: AttributeSet): AppCompatTextView =
        super.createTextView(context, attrs).also {
            val start: Int = attrs.getAttributeResourceValue(ANDROID, "drawableStart", 0)
            if (start in PIXEL_ICONS)
                it.setCompoundDrawablesRelativeWithIntrinsicBounds(start, 0, 0, 0)
        }

    override fun createButton(context: Context, attrs: AttributeSet): AppCompatButton =
        super.createButton(context, attrs).also { (it as? MaterialButton)?.pixelBevel() }

    // Views written with their full name don't reach the methods above
    override fun createView(context: Context, name: String, attrs: AttributeSet): View? {
        if (name == MaterialButton::class.java.canonicalName)
            return MaterialButton(context, attrs).also { it.pixelBevel() }
        val view: ImageView =
            when (name) {
                "android.widget.ImageView" -> AppCompatImageView(context, attrs)
                "android.widget.ImageButton" -> AppCompatImageButton(context, attrs)
                FloatingActionButton::class.java.canonicalName ->
                    FloatingActionButton(context, attrs)
                else -> return null
            }
        view.pixelate(attrs)
        return view
    }

    private fun ImageView.pixelate(attrs: AttributeSet) {
        val source: Int = attrs.getAttributeResourceValue(ANDROID, "src", 0)
        if (source in PIXEL_ICONS) setImageResource(source)
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
    }
}
