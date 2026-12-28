package applet

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal enum class Autoplay(val label: String) {
    ALWAYS("On Wi-Fi and mobile data"), WIFI("Only on Wi-Fi"), MANUAL("Tap to play");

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

    fun bind(owner: String?) {
        key = owner?.let(::ownerKey).orEmpty()
        autoplay = Autoplay.entries.firstOrNull { it.name == store.getString("$key.autoplay", null) } ?: Autoplay.ALWAYS
        quality = Quality.entries.firstOrNull { it.name == store.getString("$key.quality", null) } ?: Quality.AUTO
        textScale = store.getInt("$key.text", 100).coerceIn(100, 130)
        cacheMiB = store.getInt("$key.pictures", 64).coerceIn(16, 128)
    }

    fun choose(auto: Autoplay = autoplay, rate: Quality = quality, scale: Int = textScale, cache: Int = cacheMiB) {
        if (key.isEmpty()) return
        autoplay = auto
        quality = rate
        textScale = scale
        cacheMiB = cache
        store.edit().putString("$key.autoplay", auto.name).putString("$key.quality", rate.name)
            .putInt("$key.text", scale).putInt("$key.pictures", cache).apply()
    }
}

@Composable
internal fun MediaSheet(app: App) {
    val settings = app.mediaSettings
    SheetTitle("Media and text")
    Label("For this account on this phone. Instagram settings stay the same.", Modifier.padding(16.dp), 15, colors.quiet)
    SheetTitle("Autoplay posts and reels")
    for (auto in Autoplay.entries) Option(auto.label, auto == settings.autoplay) { settings.choose(auto = auto) }
    SheetTitle("Reel quality")
    Label("Uses the versions Instagram makes available. Automatic prefers 720 pixels wide.", Modifier.padding(horizontal = 16.dp), 15, colors.quiet)
    for (rate in Quality.entries) Option(rate.label, rate == settings.quality) { settings.choose(rate = rate) }
    SheetTitle("Text size")
    for (scale in listOf(100, 115, 130)) Option(if (scale == 100) "Phone default" else "$scale%", settings.textScale == scale) {
        settings.choose(scale = scale)
    }
    SheetTitle("Picture cache")
    for (limit in listOf(16, 64, 128)) Option("$limit MB", settings.cacheMiB == limit) {
        settings.choose(cache = limit)
        app.images.limit(limit)
    }
    SheetRow("Clear cached pictures and videos", Icons.Trash) {
        app.ask("Clear cached media?", "Pictures and videos will download again when you view them. Drafts, messages and sign-ins are kept.", "Clear") {
            app.speaker.stop()
            app.playback.forget()
            app.images.forget()
            app.tell("Media cache cleared")
        }
    }
}
