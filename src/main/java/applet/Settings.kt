package applet

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal class SettingSearch(label: String, words: String) {
    private val parts = "$label $words".lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
    fun found(asked: String) = asked.lowercase().split(' ').filter(String::isNotEmpty).all { part -> parts.any { it.startsWith(part) } }
}

/** A line of the settings. [now] says how it is set, but only when that is really known. */
private class Way(val label: String, val glyph: Glyph, val words: String = "", val note: String = "", val tint: Boolean = false, val now: (App) -> String = { "" }, val go: (App) -> Unit) {
    private val search = SettingSearch(label, words)
    fun found(asked: String) = search.found(asked)
}

private fun way(topic: Topic, now: (App) -> String = { "" }) = Way(topic.title, topic.glyph, topic.words, now = now) { it.open(SettingScreen(topic)) }
private fun site(label: String, glyph: Glyph, path: String, words: String = "") = Way(label, glyph, words, OPENS) { it.reveal(Place(path), label) }
private fun local(label: String, glyph: Glyph, words: String, now: (App) -> String = { "" }, draw: @Composable ColumnScope.(App, String) -> Unit) = Way(label, glyph, words, now = now) { it.open(OwnScreen(label, draw)) }
private fun chosen(tie: Tie): (App) -> Unit = { app -> app.live?.account?.self?.let { app.open(ChosenScreen(it, tie)) } }

private val GROUPS = listOf(
    "Your account" to listOf(
        Way("Edit profile", Icons.Person, "bio photo picture gender website links name username pronouns") { it.editProfile() },
        Way("Accounts on this phone", Icons.People, "switch add remove account order", now = { it.accounts.order.size.toString() }) { it.open(AccountsScreen()) },
        Way("Password and security", Icons.Shield, "meta accounts center email phone two-factor personal details delete deactivate ads payments", OPENS) { it.reveal(Site.settings, "Password and security", "Passwords and sign-in checks stay on the real page.") }),
    "Who can see and reach you" to listOf(
        way(Topic.PRIVACY) { app -> when (app.live?.feeds?.info("form:${Sheaf.PRIVACY.slug}")?.value?.opt("private")) { true -> "Private"; false -> "Public"; else -> "" } },
        Way("Close friends", Icons.Star, "stories list", go = chosen(Tie.CLOSE)),
        site("Blocked", Icons.Block, "/accounts/blocked_accounts/", "block people unblock"),
        site("Story and live", Icons.EyeOff, "/accounts/hide_story_and_live/", "hide story from replies"),
        way(Topic.CONTACT), way(Topic.TAGS),
        site("Comments", Icons.Comment, "/accounts/comments/", "who can comment gif block"),
        way(Topic.SHARING),
        site("Restricted accounts", Icons.PersonOff, "/accounts/restricted_accounts/", "restrict people"),
        way(Topic.WORDS) { app -> app.library.words.entries.size.let { if (it > 0) "$it" else "" } }),
    "What you see" to listOf(
        Way("Favorites", Icons.StarFill, "feed people first", go = chosen(Tie.FAVORITE)),
        site("Muted accounts", Icons.Mute, "/accounts/muted_accounts/", "mute accounts unmute"),
        way(Topic.CONTENT), way(Topic.COUNTS),
        Way("Places and tags", Icons.Location, "saved locations bookmarks hidden hashtags following") { app -> app.show { LibrarySheet(app) } },
        site("Subscriptions", Icons.Seal, "/accounts/subscriptions/", "creators")),
    "Notifications and app" to listOf(
        local("Notifications", Icons.Bell, "alerts banners comments likes messages mentions followers pause quiet sleep mode push email") { app, owner -> AlertPage(app, owner) },
        Way("Appearance", Icons.Moon, "theme dark light moksha colours colors", now = { it.appearance.look.label }) { app -> app.show { LookSheet(app) } },
        way(Topic.ARCHIVE), way(Topic.ACCESS),
        site("Language", Icons.Globe, "/language/preferences/"),
        local("Website permissions", Icons.Link, "apps websites access links other sites post") { app, owner -> LinkPage(app, owner) },
        local("Storage on this phone", Icons.Download, "clear free space cache pictures video drafts limit") { app, _ -> StoragePage(app) }),
    "More" to listOf(
        site("Account type", Icons.Swap, "/accounts/convert_to_professional_account/", "professional creator business personal switch"),
        site("Supervision", Icons.Shield, "/accounts/supervision/?supervision_entrypoint=main_settings_screen", "parents family center teens"),
        local("Help and account status", Icons.Help, "support report a problem requests removed content limits") { app, _ -> HelpPage(app) },
        local("About this applet", Icons.Info, "version reader updates software licences licenses moksha browser diagnostics debug webview geckoview") { app, _ -> AboutPage(app) },
        Way("Log out", Icons.Logout, "sign out leave", tint = true) { it.logOut() }),
)

/** Single settings and pages of the profile, so that a search finds them by their own name and says where they are. */
private val INSIDE = Topic.entries.flatMap { topic -> topic.settings.map { one -> Way(one.label, topic.glyph, "${one.head} ${one.note}", topic.title) { it.open(SettingScreen(topic)) } } } + listOf(
    Way("Your activity", Icons.Clock, "likes comments history time interactions download", "Profile") { it.open(HistoryScreen()) },
    Way("Saved", Icons.Bookmark, "collections saved audio sounds music tracks", "Profile") { it.shelves() },
    Way("Scheduled posts", Icons.Calendar, "schedule planned later calendar reels", "Profile") { it.planned() },
    Way("Insights", Icons.Stats, "views followers statistics analytics professional", "Profile. $OPENS") { it.reveal(INSIGHTS, "Insights") },
    Way("Sleep mode", Icons.Moon, "quiet hours notifications", "Notifications") { app -> app.open(OwnScreen("Notifications") { it, owner -> AlertPage(it, owner) }) },
    Way("Text size", Icons.Text, "large small font", "Accessibility") { it.open(SettingScreen(Topic.ACCESS)) },
    Way("Play videos by themselves", Icons.Play, "autoplay", "Accessibility") { it.open(SettingScreen(Topic.ACCESS)) },
    Way("Your QR code", Icons.Qr, "share profile scan", "Profile") { app -> app.live?.account?.self?.let { me -> app.open(CodeScreen(Author(me.id, me.handle, me.name, me.avatar, false, false, 0, "", null), true)) } })

/** Every setting in one place, with a field that also finds what is inside the pages. */
@Stable
class SettingsScreen : Screen {
    override val key = "settings"
    override val place = null
    override val inner get() = looking
    private var looking by mutableStateOf(false)
    private val words = TextFieldState()
    private val list = LazyListState()
    private val results = LazyListState()

    override suspend fun top(app: App) = glide(if (looking) results else list)
    override fun back(): Boolean { if (!looking) return false; looking = false; words.clearText(); return true }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        AnimatedContent(looking, transitionSpec = { Motion.swap() }, label = "settings") { looking -> if (looking) Search(app) else All(app) }
    }

    @Composable
    private fun All(app: App) = Column {
        TopBar(app, "Settings")
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = DockHeight + 24.dp)) {
            item("search") { SearchLink("Search settings", Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)) { looking = true } }
            for ((title, ways) in GROUPS) {
                item(title) { Section(title) }
                items(ways, { "$title ${it.label}" }) { way -> SheetRow(way.label, way.glyph, if (way.tint) colors.danger else colors.strong, way.note, way.now(app)) { way.go(app) } }
            }
        }
    }

    @Composable
    private fun Search(app: App) = Column {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        Row(Modifier.fillMaxWidth().line().heightIn(min = BarHeight).padding(start = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Tap(Icons.Back, "Back") { app.back() }
            SearchField(words, "Search settings", Modifier.weight(1f), focus)
        }
        val asked = words.text.trim().toString().lowercase()
        val found = remember(asked) { if (asked.isEmpty()) emptyList() else GROUPS.flatMap { (title, ways) -> ways.filter { it.found(asked) }.map { it to title } } + INSIDE.filter { it.found(asked) }.map { it to it.note } }
        LaunchedEffect(asked) { results.scrollToItem(0) }
        if (asked.isEmpty()) Note("Type what you want to change, such as “private”, “tags” or “text size”.")
        else if (found.isEmpty()) Blank("Nothing found", "No setting here matches “${words.text.trim()}”.", action = "Clear", kind = Kind.LINE) { words.clearText() }
        else LazyColumn(Modifier.fillMaxSize(), results, PaddingValues(bottom = DockHeight + 24.dp)) {
            items(found, { (way, where) -> "$where ${way.label}" }) { (way, where) ->
                Box(Motion.run { moving(Modifier) }) { SheetRow(way.label, way.glyph, note = where) { way.go(app) } }
            }
        }
    }
}

/** A page of what is kept on this phone for the account [Draw] is shown to. Nothing on it needs Instagram. */
@Stable
internal class OwnScreen(private val title: String, private val draw: @Composable ColumnScope.(App, String) -> Unit) : Screen {
    override val key = "own:$title"
    override val place = null

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, title) {
        val owner = live.account.verifiedScope ?: return@Page
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { draw(app, owner); Spacer(Modifier.height(DockHeight + 24.dp)) }
    }
}
