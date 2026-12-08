/*
 * Copyright (c) 2026 Auxio Project
 * EqualizerSettings.kt is part of Auxio.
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
 
package org.oxycblt.auxio.playback.eq

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.pow
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.oxycblt.auxio.R
import org.oxycblt.auxio.util.getSystemServiceCompat

data class EqNode(val hz: Float, val db: Float)

data class EqProfile(
    val enabled: Boolean = false,
    /** Sorted by frequency. */
    val nodes: List<EqNode> = eqNodes(0f, 0f, 0f, 0f, 0f),
    /** Multiplies the volume of everything. */
    val multiplier: Float = 1f,
    val bassDb: Float = 0f,
    val trebleDb: Float = 0f,
    /** -1 is all left, 1 is all right. */
    val balance: Float = 0f,
    /** Stereo width, 1 leaves it alone. */
    val width: Float = 1f,
    val mono: Boolean = false,
    val limiter: Boolean = true,
    val preset: String? = "Flat",
)

/** Where the sound is coming out. */
data class EqDevice(val key: String, val label: String)

private val PRESET_HZ = floatArrayOf(60f, 230f, 910f, 3600f, 14000f)

fun eqNodes(vararg db: Float): List<EqNode> = db.mapIndexed { i, gain ->
    EqNode(PRESET_HZ[i], gain)
}

/**
 * Saved equalizer state: a default profile, one for each output that has its own, and the user's
 * presets. Change it from the main thread, the audio thread only reads [active].
 */
@Singleton
class EqualizerSettings @Inject constructor(@ApplicationContext private val context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("equalizer", Context.MODE_PRIVATE)
    private val __audio: AudioManager = context.getSystemServiceCompat(AudioManager::class)
    private val __handler = Handler(Looper.getMainLooper())
    private val __profiles = mutableMapOf<String, EqProfile>()
    private val __separate = mutableSetOf<String>()
    private val __presets = linkedMapOf<String, EqProfile>()
    private val __checkDevice = Runnable { checkDevice() }
    private val __save = Runnable { save() }

    /** Swapped whole on every change. */
    @Volatile
    var active = EqProfile()
        private set

    var device: EqDevice = currentDevice()
        private set

    var onDeviceChanged: (() -> Unit)? = null

    /** Whether the current output has settings of its own. */
    val separate: Boolean
        get() = device.key in __separate

    val presetNames: List<String>
        get() = BUILT_IN.keys.toList() + __presets.keys

    init {
        load()
        active = stored()
        __audio.registerAudioDeviceCallback(
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                    refreshDevice()
                }

                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                    refreshDevice()
                }
            },
            __handler,
        )
    }

    /** Safe to call from any thread. */
    fun refreshDevice() {
        __handler.removeCallbacks(__checkDevice)
        __handler.post(__checkDevice)
        // Android can take a moment to move the sound over
        __handler.postDelayed(__checkDevice, 1500)
    }

    fun update(change: (EqProfile) -> EqProfile) {
        val next: EqProfile = change(active)
        if (next == active) return
        __profiles[profileKey()] = next
        active = next
        // Dragging calls this nonstop
        __handler.removeCallbacks(__save)
        __handler.postDelayed(__save, 400)
    }

    fun setSeparate(separate: Boolean) {
        if (separate) {
            __separate.add(device.key)
            // Starts off as a copy of what was playing
            if (device.key !in __profiles) __profiles[device.key] = active
        } else __separate.remove(device.key)
        active = stored()
        save()
    }

    fun isBuiltIn(name: String): Boolean = name in BUILT_IN

    fun applyPreset(name: String) {
        val preset: EqProfile = BUILT_IN[name] ?: __presets[name] ?: return
        update {
            it.copy(
                nodes = preset.nodes,
                multiplier = preset.multiplier,
                bassDb = preset.bassDb,
                trebleDb = preset.trebleDb,
                preset = name,
            )
        }
    }

    fun savePreset(name: String) {
        __presets[name] = active.copy(preset = name)
        update { it.copy(preset = name) }
        save()
    }

    fun deletePreset(name: String) {
        __presets.remove(name)
        update { if (it.preset == name) it.copy(preset = null) else it }
        save()
    }

    private fun checkDevice() {
        val now: EqDevice = currentDevice()
        if (now == device) return
        device = now
        active = stored()
        onDeviceChanged?.invoke()
    }

    private fun profileKey(): String = if (separate) device.key else DEFAULT

    private fun stored(): EqProfile = __profiles[profileKey()] ?: __profiles[DEFAULT] ?: EqProfile()

    private fun currentDevice(): EqDevice {
        var outputs: List<AudioDeviceInfo> = emptyList()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val media: AudioAttributes =
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            outputs = __audio.getAudioDevicesForAttributes(media)
        }
        // Older phones can't say where music goes, so guess by what's plugged in
        if (outputs.isEmpty())
            outputs = __audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        val best: AudioDeviceInfo? = outputs.minByOrNull { rank(it.type) }
        val name: String = best?.productName?.toString().orEmpty()
        return when (best?.let { rank(it.type) }) {
            0 -> EqDevice("wired", context.getString(R.string.lbl_eq_wired))
            1 -> EqDevice("usb:$name", name)
            2 -> EqDevice("bt:$name", name)
            3 -> EqDevice("hdmi", "HDMI")
            else -> EqDevice("speaker", context.getString(R.string.lbl_eq_speaker))
        }
    }

    private fun rank(type: Int): Int =
        when (type) {
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_LINE_ANALOG -> 0
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_ACCESSORY -> 1
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_HEARING_AID -> 2
            AudioDeviceInfo.TYPE_HDMI,
            AudioDeviceInfo.TYPE_HDMI_ARC -> 3
            else -> 4
        }

    private fun load() {
        val saved: String? = prefs.getString("state", null)
        if (saved == null) {
            loadOld()
            return
        }
        try {
            val root = JSONObject(saved)
            val profiles: JSONObject = root.getJSONObject("profiles")
            for (key in profiles.keys()) __profiles[key] = read(profiles.getJSONObject(key))
            val separate: JSONArray = root.getJSONArray("separate")
            for (i in 0 until separate.length()) __separate.add(separate.getString(i))
            val presets: JSONArray = root.getJSONArray("presets")
            for (i in 0 until presets.length()) {
                val preset: EqProfile = read(presets.getJSONObject(i))
                __presets[preset.preset ?: continue] = preset
            }
        } catch (e: JSONException) {
            __profiles.clear()
        }
    }

    // The five slider equalizer from before
    private fun loadOld() {
        if (prefs.all.isEmpty()) return
        val nodes: List<EqNode> = PRESET_HZ.mapIndexed { i, hz ->
            EqNode(hz, prefs.getFloat("band$i", 0f))
        }
        __profiles[DEFAULT] =
            EqProfile(
                enabled = prefs.getBoolean("enabled", false),
                nodes = nodes,
                multiplier = 10f.pow(prefs.getFloat("preamp", 0f) / 20f),
                preset = prefs.getString("preset", null),
            )
    }

    private fun save() {
        val profiles = JSONObject()
        for ((key, profile) in __profiles) profiles.put(key, write(profile))
        val root: JSONObject =
            JSONObject()
                .put("profiles", profiles)
                .put("separate", JSONArray(__separate.toList()))
                .put("presets", JSONArray(__presets.values.map { write(it) }))
        prefs.edit().putString("state", root.toString()).apply()
    }

    private fun write(profile: EqProfile): JSONObject {
        val nodes = JSONArray()
        for (node in profile.nodes) {
            nodes.put(JSONObject().put("hz", node.hz.toDouble()).put("db", node.db.toDouble()))
        }
        return JSONObject()
            .put("enabled", profile.enabled)
            .put("nodes", nodes)
            .put("multiplier", profile.multiplier.toDouble())
            .put("bass", profile.bassDb.toDouble())
            .put("treble", profile.trebleDb.toDouble())
            .put("balance", profile.balance.toDouble())
            .put("width", profile.width.toDouble())
            .put("mono", profile.mono)
            .put("limiter", profile.limiter)
            .put("preset", profile.preset)
    }

    private fun read(json: JSONObject): EqProfile {
        val nodes: JSONArray = json.getJSONArray("nodes")
        return EqProfile(
            enabled = json.getBoolean("enabled"),
            nodes =
                (0 until nodes.length()).map {
                    val node: JSONObject = nodes.getJSONObject(it)
                    EqNode(node.getDouble("hz").toFloat(), node.getDouble("db").toFloat())
                },
            multiplier = json.getDouble("multiplier").toFloat(),
            bassDb = json.getDouble("bass").toFloat(),
            trebleDb = json.getDouble("treble").toFloat(),
            balance = json.getDouble("balance").toFloat(),
            width = json.getDouble("width").toFloat(),
            mono = json.getBoolean("mono"),
            limiter = json.getBoolean("limiter"),
            preset = if (json.has("preset")) json.getString("preset") else null,
        )
    }

    private companion object {
        const val DEFAULT = "default"

        val BUILT_IN: Map<String, EqProfile> =
            linkedMapOf(
                    "Flat" to eqNodes(0f, 0f, 0f, 0f, 0f),
                    "Bass boost" to eqNodes(6f, 4f, 0f, 0f, 0f),
                    "Treble boost" to eqNodes(0f, 0f, 0f, 4f, 6f),
                    "Vocal" to eqNodes(-2f, 0f, 3f, 3f, 0f),
                    "Rock" to eqNodes(4f, 2f, -1f, 2f, 4f),
                    "Pop" to eqNodes(-1f, 2f, 4f, 2f, -1f),
                    "Classical" to eqNodes(3f, 2f, -1f, 2f, 3f),
                    "Jazz" to eqNodes(3f, 1f, -1f, 1f, 3f),
                    "Electronic" to eqNodes(5f, 2f, 0f, 2f, 5f),
                    "Loudness" to eqNodes(6f, 3f, 0f, 3f, 6f),
                )
                .mapValues { EqProfile(nodes = it.value, preset = it.key) }
    }
}
