package applet

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*

internal enum class Autoplay(val label: String, val short: String) {
    ALWAYS("On Wi-Fi and mobile data", "Always"), WIFI("Only on Wi-Fi", "On Wi-Fi"), MANUAL("Tap to play", "Off");

    fun allows(wifi: Boolean) = this == ALWAYS || this == WIFI && wifi
}

internal enum class Quality(val label: String) {
    AUTO("Automatic"), LOWER("Use less data"), HIGH("Highest available");

    fun choose(normal: String, sizes: List<Pic>): String = when (this) {
        AUTO -> normal
        LOWER -> sizes.minByOrNull { it.width }?.url ?: normal
        HIGH -> sizes.maxByOrNull { it.width }?.url ?: normal
    }
}

internal fun mediaFile(profile: String) = "playback." + ownerKey(profile)

internal class MediaSettings(context: Context, profile: String) {
    private val store = context.getSharedPreferences(mediaFile(profile), Context.MODE_PRIVATE)
    private var key = ""
    var autoplay by mutableStateOf(Autoplay.ALWAYS)
        private set
    var quality by mutableStateOf(Quality.AUTO)
        private set
    var textScale by mutableIntStateOf(100)
        private set
    var cacheMiB by mutableIntStateOf(64)
        private set

    /** Whether lists show smaller pictures on mobile data. */
    var fullOnWifi by mutableStateOf(false)
        private set

    /** Whether the applet's own movements are left out, whatever the phone is set to. */
    var calm by mutableStateOf(false)
        private set

    fun bind(owner: String?) {
        key = owner?.let(::ownerKey).orEmpty()
        autoplay = Autoplay.entries.firstOrNull { it.name == kept(null) { store.getString("$key.autoplay", null) } } ?: Autoplay.ALWAYS
        quality = Quality.entries.firstOrNull { it.name == kept(null) { store.getString("$key.quality", null) } } ?: Quality.AUTO
        textScale = kept(100) { store.getInt("$key.text", 100) }.coerceIn(100, 130)
        cacheMiB = kept(64) { store.getInt("$key.pictures", 64) }.coerceIn(16, 128)
        fullOnWifi = kept(false) { store.getBoolean("$key.wifiPictures", false) }
        calm = kept(false) { store.getBoolean("$key.calm", false) }
    }

    fun choose(auto: Autoplay = autoplay, rate: Quality = quality, scale: Int = textScale, cache: Int = cacheMiB, wifi: Boolean = fullOnWifi, still: Boolean = calm) {
        if (key.isEmpty()) return
        autoplay = auto
        quality = rate
        textScale = scale
        cacheMiB = cache
        fullOnWifi = wifi
        calm = still
        store.edit().putString("$key.autoplay", auto.name).putString("$key.quality", rate.name)
            .putInt("$key.text", scale).putInt("$key.pictures", cache).putBoolean("$key.wifiPictures", wifi).putBoolean("$key.calm", still).apply()
    }
}
