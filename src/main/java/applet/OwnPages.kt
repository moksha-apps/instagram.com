package applet

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.runtime.MokshaSettings
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Settings of the applet itself. They are kept on this phone, for one account.

/** Videos, reels and text, at the top of Accessibility. */
@Composable
internal fun Playing(app: App) {
    val settings = app.mediaSettings
    Section("Videos")
    Toggle("Captions on videos", "When the video includes a text track", settings.captions) {
        settings.choose(showCaptions = it)
    }
    Go("Play videos by themselves", settings.autoplay.short) { app.show {
        SheetTitle("Play videos by themselves")
        for (one in Autoplay.entries) ChoiceRow(one.label, one == settings.autoplay) { settings.choose(auto = one); app.hide() }
    } }
    Go("Reel quality", settings.quality.label) { app.show { QualitySheet(app) } }
    Section("Text")
    Go("Text size", sized(settings.textScale)) { app.show {
        SheetTitle("Text size")
        for (scale in listOf(100, 115, 130)) ChoiceRow(sized(scale), settings.textScale == scale) { settings.choose(scale = scale) }
        Note("This is on top of the text size set for the phone.")
    } }
    Section("Movement")
    Toggle("Reduce motion", if (settings.calm) "Pages and sheets change at once" else "Follows Android unless you change it", settings.calm) { settings.choose(still = it) }
}

private fun sized(scale: Int) = if (scale == 100) "Same as phone" else "$scale%"

@Composable
internal fun QualitySheet(app: App, before: () -> Unit = {}) {
    SheetTitle("Quality")
    for (one in Quality.entries) ChoiceRow(one.label, app.mediaSettings.quality == one) {
        if (app.mediaSettings.quality != one) { before(); app.mediaSettings.choose(rate = one) }
        app.hide()
    }
}

/** The switch that leaves suggested posts out of the feed for a month. */
@Composable
internal fun SuggestionPause(app: App) {
    val until = app.library.pausedUntil
    val paused = suggestionsPaused(until, System.currentTimeMillis())
    Section("Suggested posts")
    Toggle("Pause for 30 days", if (paused) "Until " + android.text.format.DateFormat.format("d MMMM", until) else "Home shows only who you follow", paused) {
        if (app.fronted) app.library.pause(if (it) System.currentTimeMillis() + PAUSE_LENGTH else 0L)
    }
}

/** What follows a tap on a link to another website. */
@Composable
internal fun LinkPage(app: App, owner: String) {
    Go("Apps and websites", note = OPENS) { app.reveal(Place("/accounts/website_permissions/"), "Apps and websites", "Here you see which apps and sites can use your account, and can remove them.") }
    Section("Links to other sites")
    Toggle("Show the post under the page", "When this is off, the post starts as one line at the bottom", app.library.showSource) { if (app.fronted) app.library.showSource(owner, it) }
}

private class Sizes(val media: Long, val drafts: Long, val shots: Long, val left: Long) {
    val total get() = media + drafts + shots + left
}

private fun File.total() = walkBottomUp().filter { it.isFile }.sumOf { it.length() }

private suspend fun App.mediaSize() = withContext(Dispatchers.IO) {
    context.cacheDir.resolve("pictures").total() + context.cacheDir.resolve("clips").total()
}

private suspend fun App.sizes(owner: String?): Sizes {
    val profile = accounts.current
    return withContext(Dispatchers.IO) {
        Sizes(mediaSize(), owner?.let { context.draftFolder(profile, it).total() } ?: 0,
            owner?.let { context.shotFolder(profile, it).total() } ?: 0, picker.loose().sumOf { it.total() })
    }
}

private fun megabytes(bytes: Long) = if (bytes in 1..<1_048_576) "Under 1 MB" else "${bytes / 1_048_576} MB"

/** Settings can show the media cache without asking who owns the drafts. */
@Composable
internal fun stored(app: App): String = produceState("", app.visits.top) {
    delay(100)
    value = megabytes(app.mediaSize()) + " of media"
}.value

@Composable
internal fun StoragePage(app: App) {
    val live = app.live ?: return
    val owners = rememberOwners(app, live)
    val owner = live.account.verifiedScope?.takeIf { owners.matched }
    var sizes by remember(owner) { mutableStateOf<Sizes?>(null) }
    var clearing by remember { mutableStateOf(false) }
    var changed by remember { mutableIntStateOf(0) }
    val settings = app.mediaSettings
    val media = sizes?.media ?: 0
    LaunchedEffect(app.visits.top, settings.cacheMiB, owner, changed) {
        delay(100)
        sizes = app.sizes(owner)
    }
    val total = sizes?.total ?: 0L
    if (total > 0) Column(Modifier.padding(16.dp)) {
        Label(megabytes(total), size = 23, color = colors.strong, weight = FontWeight.Bold)
        Label(if (owner == null) "in media and prepared copies" else "in the categories below", Modifier.padding(bottom = 10.dp), 13, colors.quiet)
        Progress(height = 6.dp) { media.toFloat() / total }
    }
    Go("Pictures and video", sizes?.let { megabytes(it.media) } ?: "…") { app.show { MediaLimit(app) } }
    Line("Messages for offline reading", note = "No separate offline archive. Messages need a verified account.")
    Go("Drafts", if (owner == null) "" else sizes?.let { megabytes(it.drafts) } ?: "…") { app.open(DraftsScreen(app)) }
    if (owners.failed) Banner("Couldn’t check the size of drafts and camera pictures.", action = AGAIN) { owners.tries++ }
    val shots = sizes?.shots ?: 0
    if (shots > 0) Go("Camera pictures not sent", megabytes(shots)) {
        if (owner == null || !owners.holds()) return@Go
        app.ask("Delete ${megabytes(shots)} of camera pictures?", "You took them here for a chat or a story and haven’t sent them. This may be the only copy.", "Delete", no = "Keep them", paired = true) {
            live.actions.scope.launch {
                if (live.pair(owner) == null) return@launch app.warn("Couldn’t check whose pictures these are. Try again.")
                live.feeds.run {
                    for ((chat, files) in staged) if (files.any { it.shot != null }) { packets.remove(chat)?.end(app.picker); files.removeAll { it.shot != null } }
                }
                val gone = withContext(Dispatchers.IO) { app.context.shotFolder(app.accounts.current, owner).deleteRecursively() }
                changed++
                if (gone) app.tell("Camera pictures deleted") else app.warn("Couldn’t delete all of them")
            }
        }
    }
    val left = sizes?.left ?: 0
    if (left > 0) Go("Prepared copies", megabytes(left)) {
        app.ask("Delete ${megabytes(left)} of prepared copies?", "These were made for Instagram’s app earlier. Your drafts and camera pictures stay. If Instagram’s app is still sending something, let it finish first.", "Delete", no = "Keep them", danger = false) {
            app.scope.launch {
                val gone = withContext(Dispatchers.IO) { app.picker.loose().map { it.deleteRecursively() }.all { it } }
                changed++
                if (gone) app.tell("Copies deleted") else app.warn("Couldn’t delete all of them")
            }
        }
    }
    Section("Limits")
    Go("Keep at most", "${settings.mediaMiB} MB", note = "Pictures and video") { app.show { MediaLimit(app) } }
    Toggle("Full-size pictures on Wi-Fi only", "On mobile data, posts and reels load smaller ones", settings.fullOnWifi) { settings.choose(wifi = it) }
    Button("Clear pictures and video", Modifier.padding(16.dp), Kind.LINE, enabled = media > 0 && !clearing, wide = true) {
        clearing = true
        val page = app.visits.top
        val reader = live.account.verifiedScope
        app.scope.launch {
            val before = app.mediaSize()
            if (app.live !== live || !app.present || page !== app.visits.top || reader == null || reader != live.account.verifiedScope) {
                clearing = false
                return@launch
            }
            app.speaker.stop()
            app.playback.forget()
            app.images.forget()
            // Files go in the background. What is said to be freed is what is really gone.
            var after = before
            for (i in 0..<20) { delay(150); after = app.mediaSize(); if (after < 1_048_576) break }
            changed++
            clearing = false
            if (app.live !== live || !app.present || page !== app.visits.top || reader != live.account.verifiedScope) return@launch
            if (after < before) app.tell("${megabytes(before - after)} freed. Drafts and sign-ins kept.") else app.warn("Couldn’t clear pictures and video")
        }
    }
}

@Composable
private fun MediaLimit(app: App) {
    val settings = app.mediaSettings
    SheetTitle("Keep at most")
    for (limit in listOf(64, 112, 176, 256, MAX_MEDIA_MIB)) {
        ChoiceRow("$limit MB", settings.mediaMiB == limit) {
            val pictures = limit - VIDEO_CACHE_MIB
            if (settings.choose(cache = pictures)) app.images.limit(pictures)
            app.hide()
        }
    }
    Note("Video uses up to $VIDEO_CACHE_MIB MB. Pictures use the rest. Older files go first as the cache fills. Drafts and camera pictures stay outside this limit.")
}

internal const val HELP_CENTER = "https://help.instagram.com/"

@Composable
internal fun HelpPage(app: App) {
    @Composable
    fun site(label: String, glyph: Glyph, path: String, words: String) = Go(label, note = OPENS, glyph = glyph) { app.reveal(Place(path), label, words) }
    site("Account status", Icons.Check, "/settings/help/account_status/", "Here Instagram says whether something you posted was removed or limits your account.")
    site("Support requests", Icons.Flag, "/settings/help/", "Support requests has the answers to what you reported.")
    Go("Help Center", note = "Opens help.instagram.com", glyph = Icons.Help) { app.link(HELP_CENTER) }
    Go("Report a problem with this applet", note = "Record what goes wrong on this phone", glyph = Icons.Warn) { MokshaSettings.show(app.context) }
    site("Privacy, terms and more", Icons.Info, "/accounts/more/", "Instagram’s own rules and terms are here.")
}

@Composable
internal fun AboutPage(app: App) {
    val version = remember { app.context.packageManager.getPackageInfo(app.context.packageName, 0).versionName.orEmpty() }
    Line("Instagram applet", note = "Version $version", glyph = Icons.Info)
    Line("Reads instagram.com", note = "Made independently of Instagram. If a page stops loading, install the newest version from where you got this applet.", glyph = Icons.Globe)
    Go("Open the original page", note = "instagram.com", glyph = Icons.Open) { app.reveal(Site.home, "Instagram") }
    Go("Browser and diagnostics", note = "Moksha Settings", glyph = Icons.Sliders) { MokshaSettings.show(app.context) }
    Go("Open-source licences", glyph = Icons.Code) { app.open(OwnScreen("Open-source licences") { it, _ -> Licences(it) }) }
}

@Composable
private fun Licences(app: App) {
    var open by remember { mutableStateOf("") }
    val files by produceState<List<Pair<String, String>>?>(null) {
        value = withContext(Dispatchers.IO) {
            val assets = app.context.assets
            runCatching { assets.list("licenses").orEmpty().sorted().map { it to assets.open("licenses/$it").bufferedReader().use { text -> text.readText() } } }.getOrDefault(emptyList())
        }
    }
    val found = files ?: return
    if (found.isEmpty()) return Blank("The licences couldn’t be read", small = true)
    for ((file, text) in found) {
        val shown = open == file
        Line(when { file.startsWith("zen") -> "Zen Maru Gothic"; file.startsWith("ibm") -> "IBM Plex Mono"; else -> file.substringBeforeLast('.') },
            Modifier.clickable(role = Role.Button) { open = if (shown) "" else file }.semantics { stateDescription = if (shown) "Open" else "Closed" }, "SIL Open Font License") { Icon(if (shown) Icons.Up else Icons.Down, colors.quiet, size = 18.dp) }
        AnimatedVisibility(shown, enter = Motion.open, exit = Motion.shut) { Label(text, Modifier.background(colors.page).padding(16.dp), 12.5f, colors.soft, mono = true) }
    }
}

/** Instagram ends the session on its own page, so nothing here says it has before it has. */
internal fun App.logOut() {
    val handle = live?.account?.self?.handle ?: return
    val more = accounts.order.size > 1
    // A question in the middle, not a sheet in the place of the menu: a second tap on Log out lands on nothing that leaves.
    ask("Log out of $handle?", "Instagram finishes this on its own page: choose Log out there." + (if (more) " Your other accounts on this phone aren’t touched." else "") + " Drafts for $handle are kept" + (if (accounts.current == ORIGINAL) " on this phone." else " until you remove the account."),
        "Continue on instagram.com", other = if (more) "Log out of all accounts" else "", also = { logOutAll() }) { reveal(Site.settings, "Log out", LEAVING) }
}

private const val LEAVING = "Choose Log out at the end of this list."

/** Every account has a sign-in of its own, and Instagram ends each on its own page. So this starts with the open one and says what comes next. */
internal fun App.logOutAll() {
    val handle = live?.account?.self?.handle ?: return
    // The tap that opened this list may still have a second one behind it.
    val since = System.nanoTime()
    val meant = { System.nanoTime() - since > 500_000_000 }
    show {
        SheetTitle("Log out of all ${accounts.order.size} accounts?")
        Note("Instagram logs out one account at a time, on its own page. Start with $handle. Then open the next account from this list and log out there. Drafts stay on this phone.")
        for (id in accounts.order) key(id) {
            val open = id == accounts.current
            ItemRow(accounts.title(id), Modifier.clickable(enabled = !open, role = Role.Button) { if (meant()) accounts.switch(this@logOutAll, id) }, if (open) "Open now" else accounts.state(id), chosen = open) { if (!open) Icon(Icons.Right, colors.quiet, size = 20.dp) }
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(10.dp)) {
            Button("Start with $handle", kind = Kind.DANGER, wide = true) { if (meant()) reveal(Site.settings, "Log out", LEAVING) }
            Button("Cancel", kind = Kind.LINE, wide = true) { hide() }
        }
    }
}
