/*
 * Copyright (c) 2026 Auxio Project
 * HomeOverviewFragment.kt is part of Auxio.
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
 
package org.oxycblt.auxio.home

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.children
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dagger.hilt.android.AndroidEntryPoint
import org.oxycblt.auxio.R
import org.oxycblt.auxio.ui.LayoutArea
import org.oxycblt.auxio.ui.acrylic.AcrylicDrawable
import org.oxycblt.auxio.ui.acrylic.AcrylicPalette
import org.oxycblt.auxio.ui.acrylic.AcrylicTheme
import org.oxycblt.auxio.ui.acrylic.AcrylicViewModel
import org.oxycblt.auxio.ui.acrylic.acrylicPage
import org.oxycblt.auxio.ui.acrylic.isAcrylic
import org.oxycblt.auxio.ui.acrylic.onPlacesChanged
import org.oxycblt.auxio.ui.acrylic.swatchOver
import org.oxycblt.auxio.util.collectImmediately

/** The list of categories shown when the user goes back from the default Home list. */
@AndroidEntryPoint
class HomeOverviewFragment : Fragment() {
    private val homeModel: HomeViewModel by activityViewModels()
    private val acrylicModel: AcrylicViewModel by activityViewModels()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val recycler: RecyclerView =
            inflater.inflate(R.layout.fragment_home_overview, container, false) as RecyclerView
        recycler.layoutManager = LinearLayoutManager(requireContext())
        val categories: List<HomeCategory> =
            LayoutArea.HOME_CATEGORIES.order(requireContext(), HomeCategory.entries) { it.name }
        recycler.adapter =
            CategoryAdapter(categories) {
                if (it == HomeCategory.PLAYLISTS) homeModel.requestPlaylists()
                else homeModel.showCategory(it)
            }
        return recycler
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (!view.context.isAcrylic) return
        val recycler = view as RecyclerView
        recycler.onPlacesChanged({ recycler.children.toList() }) {
            tintIcons(recycler, acrylicModel.palette.value)
        }
        if (AcrylicTheme.following)
            collectImmediately(acrylicModel.palette) { tintIcons(recycler, it) }
    }

    // Each icon stands out against the blobs behind its row
    private fun tintIcons(recycler: RecyclerView, songPalette: AcrylicPalette) {
        val (page: View, blobs: AcrylicDrawable) = recycler.acrylicPage() ?: return
        val palette: AcrylicPalette =
            if (AcrylicTheme.following) songPalette else AcrylicPalette.DEFAULT
        for (row in recycler.children) {
            val icon: ImageView = row.findViewById(R.id.category_icon) ?: continue
            icon.imageTintList =
                ColorStateList.valueOf(icon.swatchOver(page, palette, blobs::colorAt).content)
        }
    }

    private class CategoryAdapter(
        private val categories: List<HomeCategory>,
        private val onClick: (HomeCategory) -> Unit,
    ) : RecyclerView.Adapter<CategoryAdapter.Holder>() {
        override fun getItemCount() = categories.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            Holder(
                LayoutInflater.from(parent.context)
                    .inflate(R.layout.item_home_category, parent, false),
            )

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val category: HomeCategory = categories[position]
            holder.icon.setImageResource(category.iconRes)
            holder.title.setText(category.titleRes)
            holder.itemView.setOnClickListener { onClick(category) }
        }

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val icon: ImageView = view.findViewById(R.id.category_icon)
            val title: TextView = view.findViewById(R.id.category_title)
        }
    }
}
