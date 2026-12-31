package applet

import androidx.compose.animation.AnimatedContent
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
import androidx.compose.ui.unit.dp

internal class SettingSearch(label: String, words: String) {
    private val parts = "$label $words".lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
    fun found(asked: String) = asked.lowercase().split(' ').filter(String::isNotEmpty).all { part -> parts.any { it.startsWith(part) } }
}

/** A line of the settings. [now] says how it is set, but only when that is really known. */
private class Way(val label: String, val glyph: Glyph, val words: String = "", val note: String = "", val tint: Boolean = false, val now: @Composable (App) -> String = { "" }, val go: (App) -> Unit) {
    private val search = SettingSearch(label, words)
    fun found(asked: String) = search.found(asked)
}

private fun way(topic: Topic, now: @Composable (App) -> String = { "" }) = Way(topic.title, topic.glyph, topic.words, now = now) { it.open(SettingScreen(topic)) }
private fun site(label: String, glyph: Glyph, path: String, words: String, hint: String) = Way(label, glyph, words, OPENS) { it.reveal(Place(path), label, hint) }
private fun local(label: String, glyph: Glyph, words: String, now: @Composable (App) -> String = { "" }, draw: @Composable ColumnScope.(App, String) -> Unit) = Way(label, glyph, words, now = now) { it.open(OwnScreen(label, draw)) }
private fun chosen(tie: Tie): (App) -> Unit = { app -> app.live?.account?.self?.let { app.open(ChosenScreen(it, tie)) } }

private val GROUPS = listOf(
    "Your account" to listOf(
        Way("Edit profile", Icons.Person, "bio photo picture gender website links name username pronouns") { it.editProfile() },
        Way("Accounts on this phone", Icons.People, "switch add remove account order", now = { it.accounts.order.size.toString() }) { it.open(AccountsScreen()) },
        Way("Password and security", Icons.Shield, "meta accounts center email phone two-factor personal details delete deactivate ads payments", OPENS) { it.reveal(Site.settings, "Password and security", "Passwords and sign-in checks stay on the real page.") }),
    "How you use Instagram" to listOf(
        Way("Saved", Icons.Bookmark, "collections saved audio sounds music tracks") { it.shelves() },
        Way("Your activity", Icons.Clock, "likes comments history time interactions download") { it.open(HistoryScreen()) },
        Way("Unconfirmed changes", Icons.Clock, "check earlier comments reminders messages review") { it.unconfirmed() }),
    "Who can see and reach you" to listOf(
        way(Topic.PRIVACY) { app -> when (app.live?.feeds?.info("form:${Sheaf.PRIVACY.slug}")?.value?.opt("private")) { true -> "Private"; false -> "Public"; else -> "" } },
        Way("Close friends", Icons.Star, "stories list", go = chosen(Tie.CLOSE)),
        site("Blocked", Icons.Block, "/accounts/blocked_accounts/", "block people unblock", "People you block can’t find you or see what you post. Unblock someone here."),
        site("Story and live", Icons.EyeOff, "/accounts/hide_story_and_live/", "hide story from replies", "Choose who can’t see your stories and live videos."),
        way(Topic.CONTACT), way(Topic.TAGS),
        site("Comments", Icons.Comment, "/accounts/comments/", "who can comment gif block", "Choose who can comment on your posts, and whose comments nobody else sees."),
        way(Topic.SHARING),
        site("Restricted accounts", Icons.PersonOff, "/accounts/restricted_accounts/", "restrict people", "Restricting limits someone without blocking them. They aren’t told."),
        way(Topic.WORDS) { app -> app.library.words.entries.size.let { if (it > 0) "$it" else "" } }),
    "What you see" to listOf(
        Way("Favorites", Icons.StarFill, "feed people first", go = chosen(Tie.FAVORITE)),
        site("Muted accounts", Icons.Mute, "/accounts/muted_accounts/", "mute accounts unmute", "You still follow the people you mute. They aren’t told."),
        way(Topic.CONTENT), way(Topic.COUNTS),
        Way("Places and tags", Icons.Location, "saved locations bookmarks hidden hashtags following") { app -> app.show { LibrarySheet(app) } },
        site("Subscriptions", Icons.Seal, "/accounts/subscriptions/", "creators", "Here are the creators you pay each month.")),
    "Notifications and app" to listOf(
        local("Notifications", Icons.Bell, "alerts banners comments likes messages mentions followers pause quiet sleep mode push email") { app, owner -> AlertPage(app, owner) },
        Way("Appearance", Icons.Moon, "theme dark light moksha colours colors", now = { it.appearance.look.label }) { app -> app.show { LookSheet(app) } },
        way(Topic.ARCHIVE), way(Topic.ACCESS),
        site("Language", Icons.Globe, "/language/preferences/", "translation english", "This changes the language of Instagram’s own pages."),
        local("Website permissions", Icons.Link, "apps websites access links other sites post") { app, owner -> LinkPage(app, owner) },
        local("Storage on this phone", Icons.Download, "clear free space cache pictures video drafts limit", now = { stored(it) }) { app, _ -> StoragePage(app) }),
    "More" to listOf(
        Way("Account type", Icons.Swap, "professional creator business personal switch") { app -> app.show { TypeSheet(app) } },
        site("Supervision", Icons.Shield, "/accounts/supervision/?supervision_entrypoint=main_settings_screen", "parents family center teens", "A parent and a teen can share some settings here. Both have to agree."),
        local("Help and account status", Icons.Help, "support report a problem requests removed content limits") { app, _ -> HelpPage(app) },
        local("About this applet", Icons.Info, "version reader updates software licences licenses moksha browser diagnostics debug webview geckoview") { app, _ -> AboutPage(app) },
        Way("Log out", Icons.Logout, "sign out leave", tint = true) { it.logOut() }),
)

/** Single settings and pages of the profile, so that a search finds them by their own name and says where they are. */
private val INSIDE = Topic.entries.flatMap { topic -> topic.settings.map { one -> Way(one.label, topic.glyph, "${one.head} ${one.note}", topic.title) { it.open(SettingScreen(topic)) } } } + listOf(
    Way("Scheduled posts", Icons.Calendar, "schedule planned later calendar reels", "Profile") { it.planned() },
    Way("Insights", Icons.Stats, "views followers statistics analytics professional", "Profile. $OPENS") { it.reveal(INSIGHTS, "Insights", MEASURED) },
    Way("Help Center", Icons.Help, "help centre support", "Opens help.instagram.com") { it.link(HELP_CENTER) },
    Way("Sleep mode", Icons.Moon, "quiet hours notifications", "Notifications") { app -> app.open(OwnScreen("Notifications") { it, owner -> AlertPage(it, owner) }) },
    Way("Text size", Icons.Text, "large small font", "Accessibility") { it.open(SettingScreen(Topic.ACCESS)) },
    Way("Reduce motion in the applet", Icons.Speed, "animation movement", "Accessibility") { it.open(SettingScreen(Topic.ACCESS)) },
    Way("Captions on videos", Icons.Captions, "subtitles closed captions", "Accessibility") { it.open(SettingScreen(Topic.ACCESS)) },
    Way("Play videos by themselves", Icons.Play, "autoplay", "Accessibility") { it.open(SettingScreen(Topic.ACCESS)) },
    Way("Your QR code", Icons.Qr, "share profile scan", "Profile") { app -> app.live?.account?.self?.let { me -> app.open(CodeScreen(Author(me.id, me.handle, me.name, me.avatar, false, null, 0, "", null), true)) } })

/** The kinds of account. Which one this is has not been told, so none is marked. */
@Composable
private fun TypeSheet(app: App) {
    SheetTitle("Account type")
    SheetRow("Personal", Icons.Person) { app.reveal(Site.settings, "Personal account", "Open Account type and tools, then switch to a personal account.") }
    for ((name, note, glyph) in listOf(Triple("Creator", "Insights and scheduling", Icons.Star), Triple("Business", "Contact buttons and shop", Icons.Tag)))
        SheetRow(name, glyph, note = note) { app.reveal(Place("/accounts/convert_to_professional_account/"), "$name account", "Choose $name here. Instagram asks a few questions first.") }
    Note("Changing the type finishes on the original page.")
}

/** Every setting in one place, with a field that also finds what is inside the pages. */
@Stable
class SettingsScreen : Screen {
    override val key = "settings"
    override val place = null
    override val inner get() = looking
    private var looking by mutableStateOf(false)
    /** How often the search was opened here. */
    private var visit by mutableIntStateOf(0)
    private val words = TextFieldState()
    private val list = LazyListState()
    private val results = LazyListState()

    override suspend fun top(app: App) = glide(if (looking) results else list)
    override fun back(): Boolean { if (!looking) return false; looking = false; words.clearText(); return true }

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        AnimatedContent(looking, transitionSpec = { Motion.swap() }, label = "settings") { looking -> if (looking) Reach({ !this@SettingsScreen.looking }) { Box(Modifier.off { !this@SettingsScreen.looking }) { Search(app) } } else All(app) }
    }

    @Composable
    private fun All(app: App) = Column {
        TopBar(app, "Settings")
        Unread(app)
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = DockHeight + 24.dp)) {
            item("search") { SearchLink("Search settings", Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)) { visit++; looking = true } }
            for ((title, ways) in GROUPS) {
                item(title) { Section(title) }
                items(ways, { "$title ${it.label}" }) { way -> SheetRow(way.label, way.glyph, if (way.tint) colors.danger else colors.strong, way.note, way.now(app)) { way.go(app) } }
            }
        }
    }

    @Composable
    private fun Search(app: App) = Column {
        Begin(words, visit = visit)
        Row(Modifier.fillMaxWidth().line().heightIn(min = BarHeight).padding(start = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Tap(Icons.Back, "Back") { app.back() }
            SearchField(words, "Search settings", Modifier.weight(1f))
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
        Unread(app)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { draw(app, owner); Spacer(Modifier.height(DockHeight + 24.dp)) }
    }
}
