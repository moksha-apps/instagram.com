package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
        Unread(app)
        if (sounds.isEmpty()) return@Page if (!app.store.sound) Unit else Blank("No saved audio", "Open a reel’s audio and tap Save audio. It is kept here for this account.")
        LazyColumn(Modifier.fillMaxSize()) {
            items(sounds, key = { it.id }) { sound ->
                fun mine() = app.fronted && live.account.verifiedScope == owner
                ItemRow(sound.title, moving(Modifier).clickable { if (mine()) app.sound(Sound(sound.id, sound.title, sound.artist, "")) }, sound.artist,
                    lead = { Box(Modifier.size(48.dp).background(colors.cream, Control), Alignment.Center) { Icon(Icons.Music, colors.quiet) } }) {
                    Tap(Icons.Close, "Remove ${sound.title}") {
                        if (mine()) {
                            app.library.keepSound(owner, sound, false)
                            app.tell("Removed from saved audio here", "Undo") { if (mine()) app.library.keepSound(owner, sound, true) }
                        }
                    }
                }
            }
            item { Note("The last 100 sounds you saved in this app. The list stays on this phone.") }
        }
    }
}
