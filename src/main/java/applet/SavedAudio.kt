package applet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** A shortcut, never a media URL or a copy of the sound. */
internal data class SavedSound(val id: String, val title: String, val artist: String) {
    fun encode() = "$id\n$title\n$artist"

    companion object {
        fun from(id: String, title: String, artist: String): SavedSound? {
            fun clean(text: String) = text.filterNot(Char::isISOControl).trim().take(100)
            return if (Site.hasSound(id)) SavedSound(id, clean(title).ifEmpty { "Original audio" }, clean(artist)) else null
        }

        fun decode(value: String): SavedSound? {
            val parts = value.split('\n', limit = 3)
            return if (parts.size == 3) from(parts[0], parts[1], parts[2]) else null
        }
    }
}

internal class SavedAudioScreen : Screen {
    override val key = "saved-audio"
    override val bare = true

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Saved audio") {
        val owner = live.account.verifiedScope ?: return@Page
        val sounds = app.library.sounds
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Label("Shortcuts to the last 100 sounds you saved here for this account. Open a sound to check its current status on Instagram.",
                    Modifier.padding(16.dp), 15, colors.quiet)
            }
            if (sounds.isEmpty()) item {
                Blank("No audio saved here", "Tap the audio title on a reel, then choose Save audio.")
            }
            items(sounds, key = { it.id }) { sound ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        SheetRow(listOf(sound.title, sound.artist).filter(String::isNotEmpty).joinToString(" · "), Icons.Music) {
                            if (app.fronted && live.account.verifiedScope == owner)
                                app.sound(Sound(sound.id, sound.title, sound.artist, ""))
                        }
                    }
                    Tap(Icons.Close, "Remove ${sound.title} shortcut from this phone") {
                        if (app.fronted && live.account.verifiedScope == owner) {
                            app.library.keepSound(owner, sound, false)
                            app.tell("Shortcut removed from this phone", "Undo") {
                                if (app.fronted && live.account.verifiedScope == owner) app.library.keepSound(owner, sound, true)
                            }
                        }
                    }
                }
            }
        }
    }
}
