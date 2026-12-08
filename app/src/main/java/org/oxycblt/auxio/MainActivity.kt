/*
 * Copyright (c) 2021 Auxio Project
 * MainActivity.kt is part of Auxio.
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
 
package org.oxycblt.auxio

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import org.oxycblt.auxio.databinding.ActivityMainBinding
import org.oxycblt.auxio.list.recycler.EdgeDeadSpace
import org.oxycblt.auxio.migrate.DataFolder
import org.oxycblt.auxio.music.MusicSettings
import org.oxycblt.auxio.music.MusicViewModel
import org.oxycblt.auxio.music.locations.LocationMode
import org.oxycblt.auxio.playback.PlaybackViewModel
import org.oxycblt.auxio.playback.state.DeferredPlayback
import org.oxycblt.auxio.ui.UISettings
import org.oxycblt.auxio.util.openAllFilesAccess
import org.oxycblt.auxio.util.showToast
import org.oxycblt.auxio.util.systemBarInsetsCompat
import org.oxycblt.musikr.fs.Location
import timber.log.Timber as L

/**
 * Auxio's single [AppCompatActivity].
 *
 * @author Alexander Capehart (OxygenCobalt)
 *
 * TODO: Add error screens
 * TODO: Custom language support
 * TODO: Use proper material attributes (Not the weird dimen attributes I currently have)
 * TODO: Migrate to material animation system
 * TODO: Unit testing
 * TODO: Fix UID naming
 * TODO: Leverage FlexibleListAdapter more in dialogs (Disable item anims)
 * TODO: Improve multi-threading support in shared objects
 */
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    private val playbackModel: PlaybackViewModel by viewModels()
    private val musicModel: MusicViewModel by viewModels()
    @Inject lateinit var musicSettings: MusicSettings
    @Inject lateinit var uiSettings: UISettings
    @Inject lateinit var dataFolder: DataFolder
    private var __folderDialog: AlertDialog? = null
    private val __folderPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
            if (it != null) dataFolder.onFolderPicked(it)
        }
    private val __audioPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            musicModel.refresh()
        }
    private var __swallowingTouch = false
    private var __firstFrameDrawn = false
    private var __waitingForFrame = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupTheme()
        // Inflate the views after setting up the theme so that the theme attributes are applied.
        val binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        // Scrollbars sit right outside it
        window.decorView.setTag(R.id.tag_edge_dead_space, EdgeDeadSpace { deadSpacePx() })
        setupEdgeToEdge(binding.root)
        L.d("Activity created")
    }

    override fun onStop() {
        super.onStop()
        dataFolder.save()
    }

    override fun onDestroy() {
        super.onDestroy()
        __folderDialog?.dismiss()
        __folderDialog = null
    }

    private fun checkDataFolder() {
        if (__folderDialog?.isShowing == true) return
        when {
            dataFolder.needsChoice -> offerRestore()
            dataFolder.needsMusicAccess -> restoreMusicAccess()
            dataFolder.shouldAsk -> askForFolder()
            else -> dataFolder.save()
        }
    }

    private fun askForFolder() {
        dataFolder.markAsked()
        __folderDialog =
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.lbl_data_folder)
                .setMessage(R.string.lng_data_folder_access)
                .setPositiveButton(R.string.lbl_allow) { _, _ -> openAllFilesAccess() }
                .setNegativeButton(R.string.lbl_not_now, null)
                .show()
    }

    private fun offerRestore() {
        __folderDialog =
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.lbl_data_folder)
                .setMessage(R.string.lng_data_folder_found)
                .setCancelable(false)
                .setPositiveButton(R.string.lbl_restore) { _, _ -> restoreFolder() }
                .setNegativeButton(R.string.lbl_start_fresh) { _, _ -> dataFolder.startFresh() }
                .show()
    }

    // A reinstall loses Android's ok for the music, so it gets asked for again
    private fun restoreMusicAccess() {
        if (musicSettings.locationMode == LocationMode.MEDIA_STORE) {
            dataFolder.finishMusicAccess()
            __audioPermission.launch(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                    Manifest.permission.READ_MEDIA_AUDIO
                else Manifest.permission.READ_EXTERNAL_STORAGE,
            )
            return
        }
        val folder: Uri = dataFolder.lockedFolder ?: return dataFolder.finishMusicAccess()
        val name = Location.Unopened.from(this, folder).path.resolve(this)
        // Opens the picker right on that folder
        val start: Uri =
            DocumentsContract.buildDocumentUri(
                folder.authority,
                DocumentsContract.getTreeDocumentId(folder),
            )
        __folderDialog =
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.lbl_data_folder)
                .setMessage(getString(R.string.lng_data_folder_music, name))
                .setCancelable(false)
                .setPositiveButton(R.string.lbl_allow) { _, _ -> __folderPicker.launch(start) }
                .setNegativeButton(R.string.lbl_skip_folders) { _, _ ->
                    dataFolder.finishMusicAccess()
                }
                .show()
    }

    private fun restoreFolder() {
        __folderDialog =
            MaterialAlertDialogBuilder(this)
                .setMessage(R.string.lng_data_folder_restoring)
                .setCancelable(false)
                .show()
        dataFolder.restore {
            __folderDialog?.dismiss()
            showToast(R.string.lng_data_folder_failed)
        }
    }

    override fun onResume() {
        super.onResume()
        if (__firstFrameDrawn) startPlayback() else startPlaybackAfterFirstFrame()
        checkDataFolder()
    }

    // Service builds the player and session on the main thread, don't let it delay the first frame
    private fun startPlaybackAfterFirstFrame() {
        if (__waitingForFrame) return
        __waitingForFrame = true
        val decor: View = window.decorView
        decor.viewTreeObserver.addOnDrawListener(
            object : ViewTreeObserver.OnDrawListener {
                override fun onDraw() {
                    decor.post {
                        decor.viewTreeObserver.removeOnDrawListener(this)
                        __firstFrameDrawn = true
                        // Skip if we got backgrounded meanwhile, the next resume starts it
                        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                            startPlayback()
                    }
                }
            },
        )
    }

    private fun startPlayback() {
        startService(
            Intent(this, AuxioService::class.java)
                .setAction(AuxioService.ACTION_START)
                .putExtra(AuxioService.INTENT_KEY_START_ID, IntegerTable.START_ID_ACTIVITY),
        )

        if (!startIntentAction(intent)) {
            // No intent action to do, just restore the previously saved state.
            playbackModel.playDeferred(DeferredPlayback.RestoreState(false))
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) __swallowingTouch = inDeadSpace(event)
        if (!__swallowingTouch) return super.dispatchTouchEvent(event)
        // The whole gesture is dropped, so back swipes can't click anything near the edges
        if (
            event.actionMasked == MotionEvent.ACTION_UP ||
                event.actionMasked == MotionEvent.ACTION_CANCEL
        )
            __swallowingTouch = false
        return true
    }

    private fun inDeadSpace(event: MotionEvent): Boolean {
        val sizePx: Int = deadSpacePx()
        if (sizePx <= 0) return false
        val decor: View = window.decorView
        return event.x < sizePx || event.x > decor.width - sizePx || event.y > decor.height - sizePx
    }

    private fun deadSpacePx(): Int =
        if (!usesGestureNavigation()) 0
        else (uiSettings.edgeDeadSpaceDp * resources.displayMetrics.density).toInt()

    private fun usesGestureNavigation(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        // Gesture nav has side gesture zones, button nav has none
        val root: WindowInsetsCompat =
            ViewCompat.getRootWindowInsets(window.decorView) ?: return false
        val gestures = root.getInsets(WindowInsetsCompat.Type.systemGestures())
        return gestures.left > 0 || gestures.right > 0
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        startIntentAction(intent)
    }

    private fun setupTheme() {
        // Flamingo is always dark: black base, hot pink accent
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
        setTheme(R.style.Theme_Flamingo)
    }

    private fun setupEdgeToEdge(contentView: View) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        contentView.setOnApplyWindowInsetsListener { view, insets ->
            // Automatically inset the view to the left/right, as component support for
            // these insets are highly lacking.
            val bars = insets.systemBarInsetsCompat
            view.updatePadding(left = bars.left, right = bars.right)
            insets
        }
    }

    /**
     * Transform an [Intent] given to [MainActivity] into a [DeferredPlayback] that can be used in
     * the playback system.
     *
     * @param intent The (new) [Intent] given to this [MainActivity], or null if there is no intent.
     * @return true If the analogous [DeferredPlayback] to the given [Intent] was started, false
     *   otherwise.
     */
    private fun startIntentAction(intent: Intent?): Boolean {
        if (intent == null) {
            // Nothing to do.
            L.d("No intent to handle")
            return false
        }

        if (intent.getBooleanExtra(KEY_INTENT_USED, false)) {
            // Don't commit the action, but also return that the intent was applied.
            // This is because onStart can run multiple times, and thus we really don't
            // want to return false and override the original delayed action with a
            // RestoreState action.
            L.d("Already used this intent")
            return true
        }
        intent.putExtra(KEY_INTENT_USED, true)

        val action =
            when (intent.action) {
                Intent.ACTION_VIEW -> DeferredPlayback.Open(intent.data ?: return false)
                Auxio.INTENT_KEY_SHORTCUT_SHUFFLE -> DeferredPlayback.ShuffleAll
                else -> {
                    L.w("Unexpected intent ${intent.action}")
                    return false
                }
            }
        L.d("Translated intent to $action")
        playbackModel.playDeferred(action)
        return true
    }

    private companion object {
        const val KEY_INTENT_USED = BuildConfig.APPLICATION_ID + ".key.FILE_INTENT_USED"
    }
}
