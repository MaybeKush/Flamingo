/*
 * Copyright (c) 2026 Auxio Project
 * SquircleViewInflater.kt is part of Auxio.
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

import android.content.Context
import android.util.AttributeSet
import android.view.View
import androidx.appcompat.widget.AppCompatButton
import com.google.android.material.button.MaterialButton
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.theme.MaterialComponentsViewInflater

/**
 * Shapes every button from a layout, dialog buttons too. XML can't name our own corner shape. Named
 * by the base theme (Retro has its own), keep it in the proguard rules.
 */
class SquircleViewInflater : MaterialComponentsViewInflater() {
    override fun createButton(context: Context, attrs: AttributeSet): AppCompatButton =
        super.createButton(context, attrs).also { (it as? MaterialButton)?.squircle() }

    // Views written with their full name don't reach the method above
    override fun createView(context: Context, name: String, attrs: AttributeSet): View? =
        when (name) {
            MaterialButton::class.java.canonicalName ->
                MaterialButton(context, attrs).also { it.squircle() }
            FloatingActionButton::class.java.canonicalName ->
                FloatingActionButton(context, attrs).also { it.squircle() }
            else -> null
        }
}
