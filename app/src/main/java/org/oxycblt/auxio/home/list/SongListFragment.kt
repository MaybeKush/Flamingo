/*
 * Copyright (c) 2021 Auxio Project
 * SongListFragment.kt is part of Auxio.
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
 
package org.oxycblt.auxio.home.list

import android.os.Bundle
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.LinearLayoutManager
import dagger.hilt.android.AndroidEntryPoint
import java.util.Calendar
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.FragmentHomeListBinding
import org.oxycblt.auxio.home.HomeViewModel
import org.oxycblt.auxio.list.ListFragment
import org.oxycblt.auxio.list.ListViewModel
import org.oxycblt.auxio.list.SelectableListListener
import org.oxycblt.auxio.list.adapter.SelectionIndicatorAdapter
import org.oxycblt.auxio.list.recycler.FastScrollRecyclerView
import org.oxycblt.auxio.list.recycler.ListZoom
import org.oxycblt.auxio.list.recycler.PinchZoomListener
import org.oxycblt.auxio.list.recycler.SongViewHolder
import org.oxycblt.auxio.list.recycler.ZoomController
import org.oxycblt.auxio.list.recycler.applyZoomSpan
import org.oxycblt.auxio.list.sort.Sort
import org.oxycblt.auxio.music.IndexingState
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.playback.PlaybackViewModel
import org.oxycblt.auxio.playback.formatDurationMsPopup
import org.oxycblt.auxio.stats.SongStats
import org.oxycblt.auxio.stats.statsKey
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.MusicParent
import org.oxycblt.musikr.Song

/**
 * A [ListFragment] that shows a list of [Song]s.
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
@AndroidEntryPoint
class SongListFragment :
    ListFragment<Song, FragmentHomeListBinding>(),
    FastScrollRecyclerView.PopupProvider,
    FastScrollRecyclerView.Listener {
    private val homeModel: HomeViewModel by activityViewModels()
    override val listModel: ListViewModel by activityViewModels()
    override val musicModel: MusicViewModel by activityViewModels()
    override val playbackModel: PlaybackViewModel by activityViewModels()
    private val songAdapter = SongAdapter(this)
    private var __lastLocate = 0L
    private val songZoom by lazy {
        ZoomController(requireContext(), "list_zoom_songs", default = ListZoom.LIBRARY_DEFAULT) {
            songAdapter.zoom = it
            binding?.homeRecycler?.applyZoomSpan(it)
        }
    }

    override fun onCreateBinding(inflater: LayoutInflater) =
        FragmentHomeListBinding.inflate(inflater)

    override fun onBindingCreated(binding: FragmentHomeListBinding, savedInstanceState: Bundle?) {
        super.onBindingCreated(binding, savedInstanceState)

        binding.homeRecycler.apply {
            id = R.id.home_song_recycler
            adapter = songAdapter
            popupProvider = this@SongListFragment
            listener = this@SongListFragment
            addOnItemTouchListener(PinchZoomListener(context) { songZoom.step(it) })
        }
        songAdapter.zoom = songZoom.level
        binding.homeRecycler.applyZoomSpan(songZoom.level)

        binding.homeNoMusicPlaceholder.apply {
            setImageResource(R.drawable.ic_song_48)
            contentDescription = getString(R.string.lbl_songs)
        }
        binding.homeNoMusicMsg.text = getString(R.string.lng_empty_songs)

        binding.homeNoMusicAction.setOnClickListener { homeModel.startChooseMusicLocations() }

        collectImmediately(homeModel.stats) { songAdapter.stats = it }
        collectImmediately(homeModel.locateRequest, ::handleLocate)
        collectImmediately(homeModel.songList, ::updateSongs)
        collectImmediately(homeModel.listQuery, ::updateQuery)
        collectImmediately(homeModel.empty, musicModel.indexingState, ::updateNoMusicIndicator)
        collectImmediately(listModel.selected, ::updateSelection)
        collectImmediately(
            playbackModel.song,
            playbackModel.parent,
            playbackModel.isPlaying,
            ::updatePlayback,
        )
    }

    override fun onDestroyBinding(binding: FragmentHomeListBinding) {
        super.onDestroyBinding(binding)
        binding.homeRecycler.apply {
            adapter = null
            popupProvider = null
            listener = null
        }
    }

    override fun getPopupData(pos: Int): FastScrollRecyclerView.PopupProvider.PopupData? {
        val song = songAdapter.currentList.getOrNull(pos) ?: return null
        // Change how we display the popup depending on the current sort mode.
        // Note: We don't use the more correct individual artist name here, as sorts are largely
        // based off the names of the parent objects and not the child objects.
        return when (homeModel.songSort.mode) {
            // Name -> Use name
            is Sort.Mode.ByName ->
                FastScrollRecyclerView.PopupProvider.PopupData(song.name.thumb() ?: "?")

            // Artist -> Use name of first artist
            is Sort.Mode.ByArtist ->
                FastScrollRecyclerView.PopupProvider.PopupData(
                    song.album.artists[0].name.thumb() ?: "?",
                )

            // Album -> Use Album Name
            is Sort.Mode.ByAlbum ->
                FastScrollRecyclerView.PopupProvider.PopupData(song.album.name.thumb() ?: "?")

            // Date -> Use song first, *then* year of the range minimum
            is Sort.Mode.ByDate -> {
                val year = (song.date?.year ?: song.album.dates?.min?.year) ?: return null
                FastScrollRecyclerView.PopupProvider.PopupData(getString(R.string.fmt_number, year))
            }

            // Duration -> Use compact bucket duration
            is Sort.Mode.ByDuration ->
                FastScrollRecyclerView.PopupProvider.PopupData(
                    song.durationMs.formatDurationMsPopup(),
                )

            // Last added -> Use year
            is Sort.Mode.ByDateAdded -> {
                val calendar = Calendar.getInstance()
                calendar.timeInMillis = song.addedMs
                FastScrollRecyclerView.PopupProvider.PopupData(
                    getString(R.string.fmt_number, calendar.get(Calendar.YEAR)),
                )
            }

            // Unsupported sort, error gracefully
            else -> null
        }
    }

    override fun onFastScrollingChanged(isFastScrolling: Boolean) {
        homeModel.setFastScrolling(isFastScrolling)
    }

    override fun displayedItems(): List<Music> = songAdapter.currentList

    override fun onRealClick(item: Song) {
        if (homeModel.playsShownList) {
            playbackModel.playFromList(item, homeModel.songList.value)
            return
        }
        playbackModel.play(item, homeModel.playWith)
    }

    override fun onOpenMenu(item: Song) {
        listModel.openMenu(R.menu.song, item, homeModel.playWith)
    }

    private fun updateSongs(songs: List<Song>) {
        songAdapter.update(
            homeModel.shownSongs(requireContext()),
            homeModel.songInstructions.consume(),
        )
    }

    private fun updateQuery(query: String?) {
        songAdapter.update(homeModel.shownSongs(requireContext()), null)
    }

    private fun updateNoMusicIndicator(empty: Boolean, indexingState: IndexingState?) {
        val binding = requireBinding()
        binding.homeRecycler.isInvisible = empty
        binding.homeNoMusic.isInvisible = !empty
        binding.homeNoMusicAction.isVisible =
            indexingState == null || (empty && indexingState is IndexingState.Completed)
    }

    private fun updateSelection(selection: List<Music>) {
        songAdapter.setSelected(selection.filterIsInstanceTo(mutableSetOf()))
    }

    private fun updatePlayback(song: Song?, parent: MusicParent?, isPlaying: Boolean) {
        // Strong highlight only for playback that is from all songs, faded for anything else
        songAdapter.setPlaying(song.takeIf { parent == null }, isPlaying)
        songAdapter.setSecondary(song.takeIf { parent != null })
    }

    private fun handleLocate(request: Long) {
        if (request == 0L || request == __lastLocate) return
        __lastLocate = request
        // Old requests are stale, only act on fresh ones
        if (SystemClock.elapsedRealtime() - request > 1500) return
        val song = playbackModel.song.value ?: return
        val pos = homeModel.shownSongs(requireContext()).indexOf(song)
        if (pos == -1) return
        val recycler = requireBinding().homeRecycler
        (recycler.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(
            pos,
            recycler.height / 3,
        )
        homeModel.reportLocated()
    }

    /**
     * A [SelectionIndicatorAdapter] that shows a list of [Song]s using [SongViewHolder].
     *
     * @param listener An [SelectableListListener] to bind interactions to.
     */
    private class SongAdapter(private val listener: SelectableListListener<Song>) :
        SelectionIndicatorAdapter<Song, SongViewHolder>(SongViewHolder.DIFF_CALLBACK) {
        var zoom = ListZoom.DEFAULT
            set(value) {
                field = value
                // Same holders keep their rows, a full reset reshuffles them and every cover
                // reloads
                notifyItemRangeChanged(0, itemCount)
            }

        var stats: Map<String, SongStats> = emptyMap()
            set(value) {
                field = value
                notifyDataSetChanged()
            }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            SongViewHolder.from(parent)

        override fun onBindViewHolder(holder: SongViewHolder, position: Int) {
            val song = getItem(position)
            // Key building allocates a path string, skip it while there's no stats at all
            val songStats: SongStats? = if (stats.isNotEmpty()) stats[song.statsKey()] else null
            holder.bind(song, listener, zoom, songStats, showMenu = false)
        }
    }
}
