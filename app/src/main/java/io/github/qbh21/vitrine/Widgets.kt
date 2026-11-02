package io.github.qbh21.vitrine

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.os.Environment
import android.os.StatFs
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.net.Inet4Address

/**
 * The TV's built-in showroom photos (4K JPEGs that ship for the shop demo mode on many MediaTek/MStar TVs),
 * shown in the Photos tile. TVs without them get an empty tile with a note.
 */
object Photos {
    private val dirs = listOf("/vendor/etc/store_mode/picture", "/product/etc/store_mode/picture").map(::File)

    fun files(): List<File> = dirs.flatMap { dir ->
        dir.listFiles { f -> f.name.endsWith(".jpg", ignoreCase = true) }?.toList() ?: emptyList()
    }.sortedBy { it.name }

    /** Decodes [file] at roughly [width] px wide (a 4K photo is read at 1/8 size) to keep memory low. */
    fun decode(file: File, width: Int): ImageBitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= width) sample *= 2
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        })?.asImageBitmap()
    } catch (e: Exception) {
        null
    }
}

object Storage {
    /** Free and total internal storage, in GB. */
    fun gb(): Pair<Double, Double> =
        StatFs(Environment.getDataDirectory().path).let { it.availableBytes / 1e9 to it.totalBytes / 1e9 }
}

/**
 * The TV's inputs as Android lists them (the tuner, HDMI, AV). Picking one
 * opens the TV app on it, the same way the stock input menu does.
 */
object Sources {
    enum class Kind { Tuner, Hdmi, Av, Other }

    /** [state] is TvInputManager's: connected, connected but in standby, or nothing plugged in. */
    class Source(val label: String, val kind: Kind, val device: String?, val state: Int, val intent: Intent)

    fun load(context: Context): List<Source> = try {
        val tv = context.getSystemService(TvInputManager::class.java)
        val inputs = tv.tvInputList
        // An HDMI-CEC device (the soundbar, a console) is listed as a child of its port: show its name on the port's row
        val devices = inputs.filter { it.parentId != null }.associate { it.parentId to it.loadLabel(context).toString() }
        inputs.filter { it.parentId == null && !it.isHidden(context) }.map { info ->
            val kind = when (info.type) {
                TvInputInfo.TYPE_TUNER -> Kind.Tuner
                TvInputInfo.TYPE_HDMI -> Kind.Hdmi
                TvInputInfo.TYPE_COMPOSITE, TvInputInfo.TYPE_COMPONENT, TvInputInfo.TYPE_SVIDEO, TvInputInfo.TYPE_SCART -> Kind.Av
                else -> Kind.Other
            }
            val label = info.loadCustomLabel(context)?.toString()?.takeIf { it.isNotBlank() } ?: info.loadLabel(context).toString()
            val uri = if (kind == Kind.Tuner) TvContract.buildChannelsUriForInput(info.id) else TvContract.buildChannelUriForPassthroughInput(info.id)
            Source(label, kind, devices[info.id], tv.getInputState(info.id), Intent(Intent.ACTION_VIEW, uri))
        }.distinctBy { it.label }.sortedWith(compareBy({ it.kind }, { it.label }))
    } catch (e: Exception) {
        emptyList()
    }
}

/** The TV's media volume; with the soundbar on HDMI-CEC, Android passes changes on to it. */
object Volume {
    class Level(val value: Int, val max: Int, val muted: Boolean)

    private fun audio(context: Context) = context.getSystemService(AudioManager::class.java)

    fun read(context: Context): Level = audio(context).let {
        Level(it.getStreamVolume(AudioManager.STREAM_MUSIC), it.getStreamMaxVolume(AudioManager.STREAM_MUSIC), it.isStreamMute(AudioManager.STREAM_MUSIC))
    }

    fun step(context: Context, up: Boolean) =
        audio(context).adjustStreamVolume(AudioManager.STREAM_MUSIC, if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0)

    fun toggleMute(context: Context) = audio(context).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0)
}

object Network {
    enum class Kind(val label: String) { Wifi("Wi-Fi"), Ethernet("Ethernet"), Offline("Offline") }

    /** How the TV is connected right now (reads the state only; Vitrine has no internet access itself). */
    fun kind(context: Context): Kind {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return Kind.Offline
        return if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) Kind.Ethernet else Kind.Wifi
    }

    /** The TV's IPv4 address on its current connection. */
    fun ip(context: Context): String? {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        return cm.getLinkProperties(cm.activeNetwork)?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address }?.hostAddress
    }
}

/**
 * Wi-Fi for the panel's Network page. Vitrine targets Android 9 so these older WifiManager calls still work
 * for it (apps targeting 10+ can't switch Wi-Fi or join networks), and Android only shows Wi-Fi scans to an
 * app with location permission while the TV's location setting is on (see the README).
 */
@Suppress("DEPRECATION")
object Wifi {
    enum class Security { Open, Wep, Psk, Sae, Enterprise }

    /** One nearby network (the strongest access point of that name). [level] is 0-3 bars. */
    class Nearby(val ssid: String, val level: Int, val security: Security, val saved: Boolean, val connected: Boolean, val band: String)

    private fun wm(context: Context) = context.applicationContext.getSystemService(WifiManager::class.java)

    fun enabled(context: Context) = wm(context).isWifiEnabled

    /**
     * Whether Android shows Vitrine the networks nearby: only with location permission while the TV's location
     * setting is on. On TVs without GPS, Google Play services may keep it off unless its location service is accepted.
     */
    fun canList(context: Context) =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
            context.getSystemService(LocationManager::class.java).isLocationEnabled

    fun setEnabled(context: Context, on: Boolean) = wm(context).setWifiEnabled(on)

    /** Asks for a fresh scan; Android allows a few every two minutes, and results arrive a few seconds later. */
    fun scan(context: Context) = runCatching { wm(context).startScan() }.getOrDefault(false)

    fun connectedSsid(context: Context): String? {
        val info = wm(context).connectionInfo ?: return null
        if (info.networkId == -1) return null
        return info.ssid?.removeSurrounding("\"")?.takeIf { it.isNotBlank() && it != WifiManager.UNKNOWN_SSID }
    }

    private fun saved(context: Context) = runCatching { wm(context).configuredNetworks }.getOrNull().orEmpty()

    fun nearby(context: Context): List<Nearby> {
        val savedNames = saved(context).map { it.SSID.removeSurrounding("\"") }.toSet()
        val current = connectedSsid(context)
        val results = runCatching { wm(context).scanResults }.getOrNull().orEmpty()
        return results.filter { !it.SSID.isNullOrBlank() }.groupBy { it.SSID }.map { (ssid, aps) ->
            val best = aps.maxBy { it.level }
            Nearby(ssid, WifiManager.calculateSignalLevel(best.level, 4), security(best.capabilities), ssid in savedNames, ssid == current,
                if (best.frequency > 4900) "5 GHz" else "2.4 GHz")
        }.sortedWith(compareByDescending<Nearby> { it.connected }.thenByDescending { it.saved }.thenByDescending { it.level }.thenBy { it.ssid.lowercase() })
    }

    private fun security(caps: String) = when {
        "EAP" in caps -> Security.Enterprise
        "SAE" in caps && "PSK" !in caps -> Security.Sae
        "PSK" in caps -> Security.Psk
        "WEP" in caps -> Security.Wep
        else -> Security.Open
    }

    /** A connection attempt Android accepted: the network's id, and whether Vitrine added it (so a failed one can be removed). */
    class Attempt(val id: Int, val added: Boolean)

    /**
     * Joins [net]: by its saved settings when [password] is null, otherwise as a new network. Null when
     * Android refuses (a network saved by the TV's own settings can only be changed there).
     */
    fun connect(context: Context, net: Nearby, password: String?): Attempt? {
        val wm = wm(context)
        val existing = saved(context).firstOrNull { it.SSID == "\"${net.ssid}\"" }
        val attempt = if (password == null && existing != null) Attempt(existing.networkId, false) else {
            val config = WifiConfiguration().apply {
                SSID = "\"${net.ssid}\""
                when (net.security) {
                    Security.Open -> allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE)
                    Security.Wep -> {
                        allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE)
                        allowedAuthAlgorithms.set(WifiConfiguration.AuthAlgorithm.OPEN)
                        allowedAuthAlgorithms.set(WifiConfiguration.AuthAlgorithm.SHARED)
                        wepKeys[0] = if (password.orEmpty().matches(HexWep)) password else "\"$password\""
                        wepTxKeyIndex = 0
                    }
                    Security.Psk -> preSharedKey = "\"$password\""
                    Security.Sae -> { setSecurityParams(WifiConfiguration.SECURITY_TYPE_SAE); preSharedKey = "\"$password\"" }
                    Security.Enterprise -> return null
                }
            }
            Attempt(wm.addNetwork(config), true)
        }
        if (attempt.id == -1) return null
        if (!wm.enableNetwork(attempt.id, true)) { forget(context, attempt); return null }
        wm.reconnect()
        return attempt
    }

    fun forget(context: Context, attempt: Attempt) { if (attempt.added) wm(context).removeNetwork(attempt.id) }

    /** Forgets a saved network; false when it was saved by the TV's own settings (only they can remove it). */
    fun forget(context: Context, ssid: String): Boolean {
        val config = saved(context).firstOrNull { it.SSID == "\"$ssid\"" } ?: return false
        return wm(context).removeNetwork(config.networkId)
    }

    private val HexWep = Regex("[0-9A-Fa-f]{10}|[0-9A-Fa-f]{26}|[0-9A-Fa-f]{58}")
}
