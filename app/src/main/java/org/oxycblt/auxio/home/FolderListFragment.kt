/*
 * Copyright (c) 2026 Auxio Project
 * FolderListFragment.kt is part of Auxio.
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

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dagger.hilt.android.AndroidEntryPoint
import org.oxycblt.auxio.R
import org.oxycblt.auxio.util.collectImmediately

/** Every folder that has music in it. */
@AndroidEntryPoint
class FolderListFragment : Fragment() {
    private val homeModel: HomeViewModel by activityViewModels()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_home_overview, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val recycler = view as RecyclerView
        val adapter = FolderAdapter { homeModel.showFolder(it.key) }
        recycler.layoutManager = LinearLayoutManager(requireContext())
        recycler.adapter = adapter
        collectImmediately(homeModel.folders, adapter::update)
    }

    private class FolderAdapter(private val onClick: (Folder) -> Unit) :
        RecyclerView.Adapter<FolderAdapter.Holder>() {
        private var folders: List<Folder> = listOf()

        @SuppressLint("NotifyDataSetChanged")
        fun update(newFolders: List<Folder>) {
            if (newFolders == folders) return
            folders = newFolders
            notifyDataSetChanged()
        }

        override fun getItemCount() = folders.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            Holder(
                LayoutInflater.from(parent.context).inflate(R.layout.item_folder, parent, false),
            )

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val folder: Folder = folders[position]
            val context = holder.itemView.context
            holder.name.text = folder.path.name ?: folder.path.volume.resolveName(context)
            val songs: String =
                context.resources.getQuantityString(
                    R.plurals.fmt_song_count,
                    folder.count,
                    folder.count,
                )
            holder.info.text = "$songs · ${folder.path.resolve(context)}"
            holder.itemView.setOnClickListener { onClick(folder) }
        }

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val name: TextView = view.findViewById(R.id.folder_name)
            val info: TextView = view.findViewById(R.id.folder_info)
        }
    }
}
