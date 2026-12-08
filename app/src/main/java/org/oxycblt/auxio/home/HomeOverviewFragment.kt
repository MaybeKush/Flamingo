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

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dagger.hilt.android.AndroidEntryPoint
import org.oxycblt.auxio.R
import org.oxycblt.auxio.ui.LayoutArea

/** The list of categories shown when the user goes back from the default Home list. */
@AndroidEntryPoint
class HomeOverviewFragment : Fragment() {
    private val homeModel: HomeViewModel by activityViewModels()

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
