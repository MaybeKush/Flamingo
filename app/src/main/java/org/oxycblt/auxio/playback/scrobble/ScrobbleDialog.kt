/*
 * Copyright (c) 2026 Auxio Project
 * ScrobbleDialog.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.scrobble

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.net.toUri
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.launch
import org.oxycblt.auxio.R
import org.oxycblt.auxio.ui.retro.SfxDialogBuilder
import org.oxycblt.auxio.util.startIntent

/** Log in to or out of one scrobbling service. */
@AndroidEntryPoint
class ScrobbleDialog : DialogFragment() {
    @Inject lateinit var scrobbler: Scrobbler
    private var __logIn: (suspend () -> Unit)? = null
    private var __status: TextView? = null
    // Waiting to be allowed in the browser
    private var __token: String? = null

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context: Context = requireContext()
        val service: ScrobbleService =
            ScrobbleService.entries[requireArguments().getInt(ARG_SERVICE)]
        val builder = SfxDialogBuilder(context).setTitle(service.label)
        val user: String? = scrobbler.user(service)
        __logIn = null
        __token = savedInstanceState?.getString(KEY_TOKEN)
        // Also the way out of a login that stopped working
        if (user != null)
            builder.setNeutralButton(R.string.lbl_log_out) { _, _ ->
                scrobbler.logout(service)
                changed()
            }

        if (user != null && !scrobbler.needsLogin(service)) {
            return builder
                .setMessage(getString(R.string.fmt_scrobble_user, user))
                .setPositiveButton(R.string.lbl_ok, null)
                .create()
        }

        val dp: Float = resources.displayMetrics.density
        val root =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                val pad: Int = (24 * dp).toInt()
                setPadding(pad, (8 * dp).toInt(), pad, 0)
            }
        fun field(hint: Int, hidden: Boolean = false): AppCompatEditText {
            val input =
                AppCompatEditText(context).apply {
                    setHint(hint)
                    inputType =
                        InputType.TYPE_CLASS_TEXT or
                            if (hidden) InputType.TYPE_TEXT_VARIATION_PASSWORD
                            else InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                }
            root.addView(input)
            return input
        }
        fun note(text: Int): TextView {
            val view =
                TextView(context).apply {
                    setText(text)
                    alpha = 0.7f
                    setPadding(0, 0, 0, (8 * dp).toInt())
                }
            root.addView(view)
            return view
        }

        if (service == ScrobbleService.LISTENBRAINZ) {
            note(R.string.lng_scrobble_token)
            val token = field(R.string.lbl_scrobble_token, true)
            __status = note(R.string.lng_scrobble_token_kept)
            __logIn = {
                scrobbler.login(service, "", token.text.toString().trim(), "", "")
                done()
            }
        } else if (service == ScrobbleService.LASTFM && scrobbler.hasBrowserLogin) {
            __status = note(R.string.lng_scrobble_browser)
            __logIn = { openBrowser() }
        } else {
            val lastfm: Boolean = service == ScrobbleService.LASTFM
            if (lastfm) note(R.string.lng_scrobble_key)
            val key = if (lastfm) field(R.string.lbl_scrobble_key) else null
            val secret = if (lastfm) field(R.string.lbl_scrobble_secret, true) else null
            val name = field(R.string.lbl_scrobble_name)
            val password = field(R.string.lbl_scrobble_password, true)
            __status = note(R.string.lng_scrobble_password_kept)
            __logIn = {
                scrobbler.login(
                    service,
                    name.text.toString().trim(),
                    password.text.toString(),
                    key?.text?.toString()?.trim().orEmpty(),
                    secret?.text?.toString()?.trim().orEmpty(),
                )
                done()
            }
        }

        return builder
            .setView(root)
            .setPositiveButton(R.string.lbl_log_in, null)
            .setNegativeButton(R.string.lbl_cancel, null)
            .create()
    }

    override fun onStart() {
        super.onStart()
        val logIn: suspend () -> Unit = __logIn ?: return
        val button = positiveButton() ?: return
        // Set here so a failed login doesn't close the dialog
        button.setOnClickListener { attempt(button, logIn) }
    }

    override fun onResume() {
        super.onResume()
        // Back from the browser
        val token: String = __token ?: return
        val button: Button = positiveButton() ?: return
        attempt(button) { finishBrowserLogin(token) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_TOKEN, __token)
    }

    private fun positiveButton(): Button? =
        (dialog as? AlertDialog)?.getButton(AlertDialog.BUTTON_POSITIVE)

    private fun attempt(button: Button, action: suspend () -> Unit) {
        if (!button.isEnabled) return
        button.isEnabled = false
        __status?.setText(R.string.lng_scrobble_working)
        lifecycleScope.launch {
            try {
                action()
            } catch (e: IOException) {
                fail(e)
            } catch (e: ScrobbleRejectedException) {
                fail(e)
            } catch (e: IllegalArgumentException) {
                // Odd characters in a pasted token
                fail(e)
            }
            button.isEnabled = true
        }
    }

    private suspend fun openBrowser() {
        val token: String = scrobbler.requestToken()
        __token = token
        __status?.setText(R.string.lng_scrobble_browser)
        // Not openInBrowser, that one logs the link
        val intent = Intent(Intent.ACTION_VIEW, scrobbler.authUrl(token).toUri())
        context?.startIntent(intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private suspend fun finishBrowserLogin(token: String) {
        try {
            scrobbler.loginWithToken(token)
            done()
        } catch (e: ScrobbleAuthException) {
            __status?.setText(R.string.lng_scrobble_not_allowed)
        } catch (e: ScrobbleRejectedException) {
            // Expired
            __token = null
            throw e
        }
    }

    private fun done() {
        changed()
        dismissAllowingStateLoss()
    }

    private fun fail(e: Exception) {
        val context: Context = context ?: return
        __status?.text = context.getString(R.string.fmt_scrobble_failed, e.message.orEmpty())
    }

    private fun changed() {
        if (isAdded) parentFragmentManager.setFragmentResult(CHANGED, Bundle.EMPTY)
    }

    companion object {
        const val CHANGED = "scrobble_changed"
        private const val ARG_SERVICE = "service"
        private const val KEY_TOKEN = "token"

        fun of(service: ScrobbleService) =
            ScrobbleDialog().apply {
                arguments = Bundle().apply { putInt(ARG_SERVICE, service.ordinal) }
            }
    }
}
