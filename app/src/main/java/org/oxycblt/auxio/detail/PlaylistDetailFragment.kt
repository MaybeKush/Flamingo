/*
 * Copyright (c) 2023 Auxio Project
 * PlaylistDetailFragment.kt is part of Auxio.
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
 
package org.oxycblt.auxio.detail

import android.content.Context
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.widget.ImageView
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.target
import coil3.request.transformations
import com.google.android.material.R as MR
import dagger.hilt.android.AndroidEntryPoint
import java.io.File
import javax.inject.Inject
import org.oxycblt.auxio.R
import org.oxycblt.auxio.databinding.FragmentDetailBinding
import org.oxycblt.auxio.databinding.ViewListSearchBinding
import org.oxycblt.auxio.detail.list.PlaylistDetailListAdapter
import org.oxycblt.auxio.detail.list.PlaylistDragCallback
import org.oxycblt.auxio.image.CoverOverrides
import org.oxycblt.auxio.image.ImageSettings
import org.oxycblt.auxio.image.coil.PixelateTransformation
import org.oxycblt.auxio.image.covers.playlistCoverFile
import org.oxycblt.auxio.list.Item
import org.oxycblt.auxio.list.ListFragment
import org.oxycblt.auxio.list.menu.Menu
import org.oxycblt.auxio.music.PlaylistDecision
import org.oxycblt.auxio.music.PlaylistMessage
import org.oxycblt.auxio.music.resolve
import org.oxycblt.auxio.playback.PlaybackDecision
import org.oxycblt.auxio.playback.formatDurationMs
import org.oxycblt.auxio.search.ListSearch
import org.oxycblt.auxio.search.songsMatching
import org.oxycblt.auxio.ui.DialogAwareNavigationListener
import org.oxycblt.auxio.ui.glass.isSeeThrough
import org.oxycblt.auxio.ui.morph
import org.oxycblt.auxio.ui.retro.isRetro
import org.oxycblt.auxio.util.collect
import org.oxycblt.auxio.util.collectImmediately
import org.oxycblt.auxio.util.context
import org.oxycblt.auxio.util.getAttrColorCompat
import org.oxycblt.auxio.util.getPlural
import org.oxycblt.auxio.util.navigateSafe
import org.oxycblt.auxio.util.safeLaunch
import org.oxycblt.auxio.util.showToast
import org.oxycblt.musikr.Music
import org.oxycblt.musikr.MusicParent
import org.oxycblt.musikr.Playlist
import org.oxycblt.musikr.Song
import org.oxycblt.musikr.playlist.m3u.M3U
import timber.log.Timber as L

/**
 * A [ListFragment] that shows information for a particular [Playlist].
 *
 * @author Alexander Capehart (OxygenCobalt)
 */
@AndroidEntryPoint
class PlaylistDetailFragment :
    DetailFragment<Playlist, Song>(), PlaylistDetailListAdapter.Listener {
    @Inject lateinit var imageLoader: ImageLoader
    @Inject lateinit var imageSettings: ImageSettings
    private val __onCoverChanged: () -> Unit = {
        detailModel.currentPlaylist.value?.let {
            bindBackdrop(it, detailModel.editedPlaylist.value ?: it.songs)
            showAcrylicColors(detailModel.editedPlaylist.value ?: it.songs)
        }
    }
    // Information about what playlist to display is initially within the navigation arguments
    // as a UID, as that is the only safe way to parcel an playlist.
    private val args: PlaylistDetailFragmentArgs by navArgs()
    private val playlistListAdapter = PlaylistDetailListAdapter(this)
    private var touchHelper: ItemTouchHelper? = null
    private var editNavigationListener: DialogAwareNavigationListener? = null
    private var getContentLauncher: ActivityResultLauncher<String>? = null
    private var pendingImportTarget: Playlist? = null
    private var __search: ListSearch? = null
    private var __wasEditing = false

    override fun getDetailListAdapter() = playlistListAdapter

    override fun displayedItems(): List<Music> = shownList().filterIsInstance<Music>()

    override fun getLocateItems(): List<Item> = shownList()

    override fun getToolbarParent() = detailModel.currentPlaylist.value

    override fun onBindingCreated(binding: FragmentDetailBinding, savedInstanceState: Bundle?) {
        super.onBindingCreated(binding, savedInstanceState)

        editNavigationListener = DialogAwareNavigationListener(detailModel::dropPlaylistEdit)

        getContentLauncher =
            registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                if (uri == null) {
                    L.w("No URI returned from file picker")
                    return@registerForActivityResult
                }

                L.d("Received playlist URI $uri")
                musicModel.importPlaylist(uri, pendingImportTarget)
            }

        // --- UI SETUP ---
        CoverOverrides.listen(__onCoverChanged)
        if (binding.detailBackdrop != null) {
            // Both would paint over the art
            binding.detailAppbar?.background = null
            // Pixel art stops the art right where the list starts
            if (requireContext().isRetro)
                binding.detailHeader?.addOnLayoutChangeListener { header, _, _, _, _, _, _, _, _ ->
                    val backdrop: View = binding.detailBackdrop ?: return@addOnLayoutChangeListener
                    val bottom: Int = header.bottom
                    if (bottom > 0 && backdrop.layoutParams.height != bottom)
                        backdrop.post { backdrop.updateLayoutParams { height = bottom } }
                }
            // Acrylic and glass already put their own page there
            if (!requireContext().isSeeThrough)
                binding.detailCoordinator?.setBackgroundColor(
                    requireContext().getAttrColorCompat(MR.attr.colorSurface).defaultColor,
                )
        }

        binding.detailEditToolbar.apply {
            setNavigationOnClickListener { detailModel.dropPlaylistEdit() }
            setOnMenuItemClickListener(this@PlaylistDetailFragment)
        }

        val searchBar = ViewListSearchBinding.inflate(layoutInflater, binding.detailToolbar, false)
        searchBar.root.apply {
            id = R.id.list_search_toolbar
            // Same hidden state MultiToolbar gives the ones from the layout
            alpha = 0f
            scaleX = 0.9f
            scaleY = 0.9f
            isInvisible = true
        }
        binding.detailToolbar.addView(searchBar.root)
        __search = ListSearch(searchBar, R.string.lng_search_playlist, homeModel::searchList)
        binding.detailSearchButton?.apply {
            isVisible = true
            setOnClickListener { homeModel.searchList("") }
        }
        binding.detailNormalToolbar.showMenuItem(R.id.action_search)

        touchHelper =
            ItemTouchHelper(PlaylistDragCallback(detailModel)).also {
                it.attachToRecyclerView(binding.detailRecycler)
            }

        // --- VIEWMODEL SETUP ---
        // DetailViewModel handles most initialization from the navigation argument.
        detailModel.setPlaylist(args.playlistUid)
        collectImmediately(
            detailModel.currentPlaylist,
            detailModel.editedPlaylist,
            ::updatePlaylist,
        )
        collectImmediately(detailModel.playlistSongList, ::updateList)
        collectImmediately(detailModel.editedPlaylist, ::updateEditedList)
        collectImmediately(homeModel.listQuery, ::updateSearch)
        collect(detailModel.toShow.flow, ::handleShow)
        collect(listModel.menu.flow, ::handleMenu)
        collectImmediately(listModel.selected, ::updateSelection)
        collect(musicModel.playlistDecision.flow, ::handlePlaylistDecision)
        collect(musicModel.playlistMessage.flow, ::handlePlaylistMessage)
        collectImmediately(
            playbackModel.song,
            playbackModel.parent,
            playbackModel.isPlaying,
            ::updatePlayback,
        )
        collect(playbackModel.playbackDecision.flow, ::handlePlaybackDecision)
    }

    override fun onMenuItemClick(item: MenuItem): Boolean {
        if (super.onMenuItemClick(item)) {
            return true
        }

        if (item.itemId == R.id.action_search) {
            homeModel.searchList("")
            return true
        }

        if (item.itemId == R.id.action_dedupe) {
            val removed = detailModel.removePlaylistDuplicates()
            android.widget.Toast.makeText(
                    requireContext(),
                    getString(R.string.fmt_duplicates_removed, removed),
                    android.widget.Toast.LENGTH_SHORT,
                )
                .show()
            return true
        }

        if (item.itemId == R.id.action_save) {
            detailModel.savePlaylistEdit()
            return true
        }

        if (item.itemId == R.id.action_album_art) {
            val playlist: Playlist = detailModel.currentPlaylist.value ?: return true
            val activity = requireActivity()
            CoverSearch(activity).show(playlist.name.resolve(activity)) { bytes ->
                savePlaylistCover(activity.applicationContext, playlist, bytes)
            }
            return true
        }

        return false
    }

    override fun onStart() {
        super.onStart()
        // Once we add the destination change callback, we will receive another initialization call,
        // so handle that by resetting the flag.
        requireNotNull(editNavigationListener) { "NavigationListener was not available" }
            .attach(findNavController())
    }

    override fun onStop() {
        super.onStop()
        requireNotNull(editNavigationListener) { "NavigationListener was not available" }
            .release(findNavController())
    }

    override fun onDestroyBinding(binding: FragmentDetailBinding) {
        super.onDestroyBinding(binding)
        CoverOverrides.unlisten(__onCoverChanged)
        binding.detailNormalToolbar.setOnMenuItemClickListener(null)
        touchHelper = null
        __search?.hideKeyboard()
        __search = null
        binding.detailRecycler.adapter = null
        // Avoid possible race conditions that could cause a bad replace instruction to be consumed
        // during list initialization and crash the app. Could happen if the user is fast enough.
        detailModel.playlistSongInstructions.consume()
        editNavigationListener = null
    }

    override fun onPlayParent(parent: Playlist) {
        playbackModel.play(parent)
    }

    override fun onShuffleParent(parent: Playlist) {
        playbackModel.shuffle(parent)
    }

    override fun onRealClick(item: Song) {
        __search?.hideKeyboard()
        // Search results still play with the whole playlist queued
        playbackModel.play(item, detailModel.playInPlaylistWith)
    }

    override fun onStartEdit() {
        detailModel.startPlaylistEdit()
    }

    override fun onPickUp(viewHolder: RecyclerView.ViewHolder) {
        requireNotNull(touchHelper) { "ItemTouchHelper was not available" }.startDrag(viewHolder)
    }

    override fun onOpenParentMenu() {
        val currentPlaylist = detailModel.currentPlaylist.value ?: return
        listModel.openMenu(R.menu.detail_playlist, currentPlaylist)
    }

    override fun onOpenMenu(item: Song) {
        listModel.openMenu(R.menu.playlist_song, item, detailModel.playInPlaylistWith)
    }

    override fun onOpenSortMenu() {
        findNavController().navigateSafe(PlaylistDetailFragmentDirections.sort())
    }

    private fun updatePlaylist(playlist: Playlist?, editedPlaylist: List<Song>?) {
        if (playlist == null) {
            // Playlist we were showing no longer exists.
            findNavController().navigateUp()
            return
        }
        val binding = requireBinding()
        binding.detailNormalToolbar.title = playlist.name.resolve(requireContext())
        binding.detailEditToolbar.title =
            getString(R.string.fmt_editing, playlist.name.resolve(requireContext()))

        if (editedPlaylist != null) {
            L.d("Binding edited playlist image")
            binding.detailCover.bind(
                editedPlaylist,
                binding.context.getString(R.string.desc_playlist_image, playlist.name),
                R.drawable.ic_playlist_24,
                playlist.uid.toString().hashCode(),
            )
        } else {
            binding.detailCover.bind(playlist)
        }

        bindBackdrop(playlist, editedPlaylist ?: playlist.songs)
        showAcrylicColors(editedPlaylist ?: playlist.songs)

        binding.detailType.text = binding.context.getString(R.string.lbl_playlist)
        binding.detailName.text = playlist.name.resolve(binding.context)
        // Nothing about a playlist is applicable to the sub-head text.
        binding.detailSubhead.isVisible = false

        val songs = editedPlaylist ?: playlist.songs
        val durationMs = editedPlaylist?.sumOf { it.durationMs } ?: playlist.durationMs
        // The song count of the playlist maps to the info text.
        binding.detailInfo.text =
            if (songs.isNotEmpty()) {
                binding.context.getString(
                    R.string.fmt_two,
                    binding.context.getPlural(R.plurals.fmt_song_count, songs.size),
                    durationMs.formatDurationMs(true),
                )
            } else {
                binding.context.getString(R.string.def_song_count)
            }

        val playable = playlist.songs.isNotEmpty() && editedPlaylist == null
        if (!playable) {
            L.d("Playlist is being edited or is empty, disabling playback options")
        }

        binding.detailPlayButton?.apply {
            isEnabled = playable
            setOnClickListener { playbackModel.play(playlist) }
        }
        binding.detailShuffleButton?.apply {
            isEnabled = playable
            setOnClickListener { playbackModel.shuffle(playlist) }
        }
        binding.detailSearchButton?.isEnabled = editedPlaylist == null
        setToolbarPlaybackButtonsEnabled(playable)
        updatePlayback(
            playbackModel.song.value,
            playbackModel.parent.value,
            playbackModel.isPlaying.value,
        )
    }

    private fun updateList(list: List<Item>) {
        playlistListAdapter.update(shownList(list), detailModel.playlistSongInstructions.consume())
    }

    // No edit header while searching, editing a filtered list would move the wrong songs
    private fun shownList(list: List<Item> = detailModel.playlistSongList.value): List<Item> {
        val query: String = homeModel.listQuery.value ?: return list
        return list.filterIsInstance<Song>().songsMatching(requireContext(), query)
    }

    private fun updateSearch(query: String?) {
        val binding = requireBinding()
        __search?.show(query)
        // Out of the way of the results
        if (query != null) binding.detailAppbar?.setExpanded(false)
        playlistListAdapter.update(shownList(), null) {
            if (query != null) binding.detailRecycler.scrollToPosition(0)
        }
        updateMultiToolbar()
    }

    override fun pickedArt(): File? =
        detailModel.currentPlaylist.value
            ?.let { requireContext().playlistCoverFile(it.uid.toString()) }
            ?.takeIf { it.exists() }

    // Art goes edge to edge, the picked one or else the first song's
    private fun bindBackdrop(playlist: Playlist, songs: List<Song>) {
        val binding = requireBinding()
        val backdrop: ImageView = binding.detailBackdrop ?: return
        val context: Context = requireContext()
        val picked: File = context.playlistCoverFile(playlist.uid.toString())
        val art: Any? =
            if (picked.exists()) picked
            else songs.firstNotNullOfOrNull { CoverOverrides.forSong(context, it) ?: it.cover }
        // No art at all keeps the usual placeholder
        backdrop.isVisible = art != null
        binding.detailCover.isInvisible = art != null
        binding.detailScrim?.isVisible = art == null
        if (art == null) return
        val request: ImageRequest.Builder = ImageRequest.Builder(context).data(art).target(backdrop)
        if (art is File) request.memoryCacheKeyExtra("mtime", art.lastModified().toString())
        val grid: Int = imageSettings.pixelCovers
        if (grid > 0) request.transformations(PixelateTransformation(grid))
        imageLoader.enqueue(request.build())
    }

    private fun updateEditedList(editedPlaylist: List<Song>?) {
        val editing: Boolean = editedPlaylist != null
        if (editing == __wasEditing) {
            playlistListAdapter.setEditing(editing)
        } else {
            __wasEditing = editing
            requireBinding().detailRecycler.morph { playlistListAdapter.setEditing(editing) }
        }
        listModel.dropSelection()

        if (editedPlaylist != null) {
            L.d("Updating save button state")
            requireBinding()
                .detailEditToolbar
                .setMenuItemEnabled(
                    R.id.action_save,
                    editedPlaylist != detailModel.currentPlaylist.value?.songs,
                )
        }

        updateMultiToolbar()
    }

    private fun handleShow(show: Show?) {
        when (show) {
            is Show.SongDetails -> {
                L.d("Navigating to ${show.song}")
                findNavController()
                    .navigateSafe(PlaylistDetailFragmentDirections.showSong(show.song.uid))
            }
            is Show.SongAlbumDetails -> {
                L.d("Navigating to the album of ${show.song}")
                findNavController()
                    .navigateSafe(PlaylistDetailFragmentDirections.showAlbum(show.song.album.uid))
            }
            is Show.AlbumDetails -> {
                L.d("Navigating to ${show.album}")
                findNavController()
                    .navigateSafe(PlaylistDetailFragmentDirections.showAlbum(show.album.uid))
            }
            is Show.ArtistDetails -> {
                L.d("Navigating to ${show.artist}")
                findNavController()
                    .navigateSafe(PlaylistDetailFragmentDirections.showArtist(show.artist.uid))
            }
            is Show.SongArtistDecision -> {
                L.d("Navigating to artist choices for ${show.song}")
                findNavController()
                    .navigateSafe(PlaylistDetailFragmentDirections.showArtistChoices(show.song.uid))
            }
            is Show.AlbumArtistDecision -> {
                L.d("Navigating to artist choices for ${show.album}")
                findNavController()
                    .navigateSafe(
                        PlaylistDetailFragmentDirections.showArtistChoices(show.album.uid),
                    )
            }
            is Show.PlaylistDetails -> {
                L.d("Navigated to this playlist")
                detailModel.toShow.consume()
            }
            is Show.GenreDetails -> {
                error("Unexpected show command $show")
            }
            null -> {}
        }
    }

    private fun handleMenu(menu: Menu?) {
        if (menu == null) return
        val directions =
            when (menu) {
                is Menu.ForSong -> PlaylistDetailFragmentDirections.openSongMenu(menu.parcel)
                is Menu.ForPlaylist ->
                    PlaylistDetailFragmentDirections.openPlaylistMenu(menu.parcel)
                is Menu.ForSelection ->
                    PlaylistDetailFragmentDirections.openSelectionMenu(menu.parcel)
                is Menu.ForArtist,
                is Menu.ForAlbum,
                is Menu.ForGenre -> error("Unexpected menu $menu")
            }
        findNavController().navigateSafe(directions)
    }

    private fun updateSelection(selected: List<Music>) {
        playlistListAdapter.setSelected(selected.toSet())

        updateMultiToolbar()
    }

    private fun handlePlaylistDecision(decision: PlaylistDecision?) {
        if (decision == null) return
        val directions =
            when (decision) {
                is PlaylistDecision.Import -> {
                    L.d("Importing playlist")
                    pendingImportTarget = decision.target
                    requireNotNull(getContentLauncher) {
                            "Content picker launcher was not available"
                        }
                        .safeLaunch(requireContext(), M3U.MIME_TYPE)
                    musicModel.playlistDecision.consume()
                    return
                }
                is PlaylistDecision.Rename -> {
                    L.d("Renaming ${decision.playlist}")
                    PlaylistDetailFragmentDirections.renamePlaylist(
                        decision.playlist.uid,
                        decision.template,
                        decision.applySongs.map { it.uid }.toTypedArray(),
                        decision.reason,
                    )
                }
                is PlaylistDecision.Export -> {
                    L.d("Exporting ${decision.playlist}")
                    PlaylistDetailFragmentDirections.exportPlaylist(decision.playlist.uid)
                }
                is PlaylistDecision.Delete -> {
                    L.d("Deleting ${decision.playlist}")
                    PlaylistDetailFragmentDirections.deletePlaylist(decision.playlist.uid)
                }
                is PlaylistDecision.Add -> {
                    L.d("Adding ${decision.songs.size} songs to a playlist")
                    PlaylistDetailFragmentDirections.addToPlaylist(
                        decision.songs.map { it.uid }.toTypedArray(),
                    )
                }
                is PlaylistDecision.New -> error("Unexpected playlist decision $decision")
            }
        findNavController().navigateSafe(directions)
    }

    private fun handlePlaylistMessage(message: PlaylistMessage?) {
        if (message == null) return
        requireContext().showToast(message.stringRes)
        musicModel.playlistMessage.consume()
    }

    private fun updatePlayback(song: Song?, parent: MusicParent?, isPlaying: Boolean) {
        // Prefer songs that are playing from this playlist.
        playlistListAdapter.setPlaying(
            song.takeIf { parent == detailModel.currentPlaylist.value },
            isPlaying,
        )
        playlistListAdapter.setSecondary(
            song.takeIf { parent != detailModel.currentPlaylist.value },
        )
    }

    private fun handlePlaybackDecision(decision: PlaybackDecision?) {
        if (decision == null) return
        val directions =
            when (decision) {
                is PlaybackDecision.PlayFromArtist -> {
                    L.d("Launching play from artist dialog for $decision")
                    PlaylistDetailFragmentDirections.playFromArtist(decision.song.uid)
                }
                is PlaybackDecision.PlayFromGenre -> {
                    L.d("Launching play from artist dialog for $decision")
                    PlaylistDetailFragmentDirections.playFromGenre(decision.song.uid)
                }
            }
        findNavController().navigateSafe(directions)
    }

    private fun updateMultiToolbar() {
        val id =
            when {
                detailModel.editedPlaylist.value != null -> {
                    L.d("Currently editing playlist, showing edit toolbar")
                    R.id.detail_edit_toolbar
                }
                homeModel.listQuery.value != null -> R.id.list_search_toolbar
                else -> {
                    L.d("Using normal toolbar")
                    R.id.detail_normal_toolbar
                }
            }

        requireBinding().detailToolbar.setVisible(id)
    }
}
