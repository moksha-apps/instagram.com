package applet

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

internal const val VIDEO_CACHE_MIB = 48
internal const val MAX_MEDIA_MIB = 500

internal fun mediaFile(profile: String) = "playback." + ownerKey(profile)

internal class MediaSettings(private val store: Store) {
    private var key = ""
    var autoplay by mutableStateOf(Autoplay.ALWAYS)
        private set
    var quality by mutableStateOf(Quality.AUTO)
        private set
    var captions by mutableStateOf(true)
        private set
    var textScale by mutableIntStateOf(100)
        private set
    var cacheMiB by mutableIntStateOf(64)
        private set

    val mediaMiB get() = cacheMiB + VIDEO_CACHE_MIB

    /** Whether lists show smaller pictures on mobile data. */
    var fullOnWifi by mutableStateOf(false)
        private set

    /** Whether the applet's own movements are left out, whatever the phone is set to. */
    var calm by mutableStateOf(false)
        private set

    fun bind(owner: String?) {
        key = owner?.let(::ownerKey).orEmpty()
        autoplay = Autoplay.entries.firstOrNull { it.name == store.read(null) { getString("$key.autoplay", null) } } ?: Autoplay.ALWAYS
        quality = Quality.entries.firstOrNull { it.name == store.read(null) { getString("$key.quality", null) } } ?: Quality.AUTO
        captions = store.read(true) { getBoolean("$key.captions", true) }
        textScale = store.read(100) { getInt("$key.text", 100) }.coerceIn(100, 130)
        cacheMiB = store.read(64) { getInt("$key.pictures", 64) }.coerceIn(16, MAX_MEDIA_MIB - VIDEO_CACHE_MIB)
        fullOnWifi = store.read(false) { getBoolean("$key.wifiPictures", false) }
        calm = store.read(false) { getBoolean("$key.calm", false) }
    }

    /** Says whether the choice was kept. Nothing changes when it can't be. */
    fun choose(auto: Autoplay = autoplay, rate: Quality = quality, scale: Int = textScale, cache: Int = cacheMiB, wifi: Boolean = fullOnWifi, still: Boolean = calm, showCaptions: Boolean = captions): Boolean {
        if (key.isEmpty() || !store.free()) return false
        autoplay = auto
        quality = rate
        textScale = scale
        cacheMiB = cache
        fullOnWifi = wifi
        captions = showCaptions
        calm = still
        store.write {
            putString("$key.autoplay", auto.name)
            putString("$key.quality", rate.name)
            putInt("$key.text", scale)
            putInt("$key.pictures", cache)
            putBoolean("$key.wifiPictures", wifi)
            putBoolean("$key.captions", showCaptions)
            putBoolean("$key.calm", still)
        }
        return true
    }
}
