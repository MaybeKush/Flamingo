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
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatEditText
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.oxycblt.auxio.R
import org.oxycblt.auxio.ui.retro.SfxDialogBuilder

/** Log in to or out of one scrobbling service. */
@AndroidEntryPoint
class ScrobbleDialog : DialogFragment() {
    @Inject lateinit var scrobbler: Scrobbler
    private var __logIn: (suspend () -> Unit)? = null
    private var __status: TextView? = null
    private var __root: LinearLayout? = null
    private var __web: WebView? = null
    private var __poll: Job? = null
    // Waiting to be allowed on Last.fm's page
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
        __root = root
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
                scrobbler.login(service, "", token.text.toString().trim())
                done()
            }
        } else if (service == ScrobbleService.LASTFM) {
            if (scrobbler.hasLastfmLogin) {
                __status = note(R.string.lng_scrobble_browser)
                __logIn = { openLogin() }
            } else {
                __status = note(R.string.lng_scrobble_no_key)
            }
        } else {
            val name = field(R.string.lbl_scrobble_name)
            val password = field(R.string.lbl_scrobble_password, true)
            __status = note(R.string.lng_scrobble_password_kept)
            __logIn = {
                scrobbler.login(service, name.text.toString().trim(), password.text.toString())
                done()
            }
        }

        if (service == ScrobbleService.LASTFM && !scrobbler.hasLastfmLogin)
            return builder
                .setView(root)
                .setPositiveButton(R.string.lbl_ok, null)
                .create()
        return builder
            .setView(root)
            .setPositiveButton(R.string.lbl_log_in, null)
            .setNegativeButton(R.string.lbl_cancel, null)
            .create()
    }

    override fun onStart() {
        super.onStart()
        val button = positiveButton() ?: return
        // Back where it was after a turn, the page starts over
        val token: String? = __token
        if (token != null) return showWindow(token, button)
        val logIn: suspend () -> Unit = __logIn ?: return
        // Set here so a failed login doesn't close the dialog
        button.setOnClickListener { attempt(button, logIn) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_TOKEN, __token)
    }

    override fun onDestroyView() {
        __poll?.cancel()
        __web?.destroy()
        __web = null
        __root = null
        super.onDestroyView()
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

    private suspend fun openLogin() {
        val token: String = scrobbler.requestToken()
        // A fresh login, whoever was in here before shouldn't be picked
        CookieManager.getInstance().removeAllCookies(null)
        showWindow(token, positiveButton() ?: return)
    }

    // Last.fm's own page in the dialog, the login finishes as soon as it's been allowed there
    private fun showWindow(token: String, button: Button) {
        val root: LinearLayout = __root ?: return
        __token = token
        __logIn = null
        val dp: Float = resources.displayMetrics.density
        val web =
            WebView(root.context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                webViewClient =
                    object : WebViewClient() {
                        // Pages only, nothing gets to open other apps from in here
                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest,
                        ): Boolean = request.url.scheme != "https" && request.url.scheme != "http"
                    }
                loadUrl(scrobbler.authUrl(token))
            }
        __web?.destroy()
        __web = web
        root.removeAllViews()
        root.setPadding(0, 0, 0, 0)
        // Where a failed login says why
        val status =
            TextView(root.context).apply {
                setText(R.string.lng_scrobble_browser)
                alpha = 0.7f
                val pad: Int = (24 * dp).toInt()
                setPadding(pad, (8 * dp).toInt(), pad, (8 * dp).toInt())
            }
        __status = status
        root.addView(status)
        root.addView(
            web,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (480 * dp).toInt()),
        )
        button.visibility = View.GONE
        poll(token)
    }

    // The token only starts working once it's been allowed, so keep asking
    private fun poll(token: String) {
        __poll?.cancel()
        __poll =
            lifecycleScope.launch {
                var tries = 0
                while (isActive && tries++ < MAX_POLLS) {
                    delay(POLL_MS)
                    try {
                        scrobbler.loginWithToken(token)
                        done()
                        return@launch
                    } catch (e: ScrobbleAuthException) {
                        // Not allowed yet
                    } catch (e: IOException) {
                        // Offline for a moment
                    } catch (e: ScrobbleRejectedException) {
                        fail(e)
                        break
                    }
                }
                __token = null
            }
    }

    private fun done() {
        CookieManager.getInstance().removeAllCookies(null)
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
        private const val POLL_MS = 2000L
        // A token lasts an hour
        private const val MAX_POLLS = 1800

        fun of(service: ScrobbleService) =
            ScrobbleDialog().apply {
                arguments = Bundle().apply { putInt(ARG_SERVICE, service.ordinal) }
            }
    }
}
