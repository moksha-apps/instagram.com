package applet

import computer.nirvana.moksha.runtime.MokshaSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject

/** One setting. Without [answers] it is a switch. The [key] is the one the page side knows it by. */
class Setting(val key: String, val label: String, val note: String = "", val answers: List<Pair<String, String>> = emptyList(), val head: String = "")

private val PEOPLE = listOf("everyone" to "Everyone", "people_you_follow" to "People you follow", "off" to "No one")

/** The pages of settings the applet draws itself. Everything else opens on Instagram. */
enum class Settings(val title: String, val glyph: Glyph, path: String, val settings: List<Setting>, val more: Pair<String, String>? = null) {
    PRIVACY("Profile privacy", Icons.Lock, "settings/v2/account_privacy", listOf(
        Setting("private", "Private profile", "Only followers you approve see your photos and videos. Your current followers stay."))),
    STATUS("Activity status", Icons.Eye, "activity_status", listOf(
        Setting("active", "Show activity status", "People you follow and people you message see when you were last active. When this is off, you can’t see theirs."))),
    TAGS("Tags and mentions", Icons.Tag, "settings/v2/tags_and_mentions", listOf(
        Setting("tag", "Who can tag you", answers = PEOPLE),
        Setting("mention", "Who can mention you", "They can link to your profile in stories, notes, comments, live videos and captions.", PEOPLE))),
    APPROVE("Tag approval", Icons.Check, "manually_approve_tags", listOf(
        Setting("approve", "Approve tags yourself", "Posts you are tagged in show on your profile only after you approve them."))),
    SHARING("Sharing and reuse", Icons.Share, "settings/v2/sharing_and_reuse", listOf(
        Setting("stories", "Stories in messages", "Others can send your stories in messages", head = "What others can share"),
        Setting("posts", "Posts and reels in stories", "Others can add them to their own stories"),
        Setting("reposts", "Reposts of posts and reels"),
        Setting("embeds", "Website embeds", "Whether other websites can show your profile and posts.", listOf("1" to "On", "2" to "Off")),
        Setting("products", "Feature with products", "Shops can ask to show your posts and reels next to their products", head = "Shops"),
        Setting("approveProducts", "Approve requests automatically", "Shops don’t have to wait for your answer"))),
    WORDS("Hidden words", Icons.Block, "settings/v2/hidden_words", listOf(
        Setting("comments", "Hide comments", "Comments that may be offensive are kept apart", head = "Offensive words and phrases"),
        Setting("advanced", "Advanced comment filtering", "Hides more comments that fit the filter"),
        Setting("requests", "Hide message requests", "Requests that may be offensive go to a folder of their own"),
        Setting("ownComments", "Hide comments", "Comments with words from your list", head = "Your own words and phrases"),
        Setting("ownRequests", "Hide message requests", "Requests with words from your list")), "Your word list on Instagram" to "/accounts/hide_custom_words/"),
    CONTACT("Who can message you", Icons.Plane, "settings/v2/message_controls", listOf(
        Setting("write", "Who can send you message requests", answers = listOf("everyone" to "Everyone", "people_i_may_know" to "Your followers", "nobody" to "No one")),
        Setting("group", "Who can add you to group chats", answers = listOf("everyone" to "Everyone", "people_i_follow" to "People you follow or have messaged")))),
    SENSITIVE("Sensitive content", Icons.EyeOff, "settings/v2/sensitive_content", listOf(
        Setting("sensitive", "How much you see", "Some people don’t want to see certain topics, such as violence. This changes what you see from profiles you don’t follow.",
            listOf("2" to "Less", "1" to "Standard", "0" to "More")))),
    COUNTS("Like and share counts", Icons.Heart, "settings/v2/hidden_feedback", listOf(
        Setting("counts", "Hide like and share counts", "You don’t see how often posts by others were liked and shared. For your own posts, choose this in the post’s menu."))),
    ARCHIVE("Archiving", Icons.Clock, "settings/v2/archiving_and_downloading", listOf(
        Setting("archive", "Save stories to your archive", "Only you see them there after they are gone from your profile")), "Story archive" to "/archive/stories/"),
    MOTION("Motion on Instagram", Icons.Play, "accessibility", listOf(
        Setting("motion", "Reduce motion", "Limits movement on Instagram’s own pages. This applet follows your phone’s animation setting.")));

    val place = Place("/accounts/$path/", "info form:${path.substringAfterLast('/')}")
}

internal class SettingSearch(label: String, words: String) {
    private val parts = "$label $words".lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
    fun found(asked: String) = asked.lowercase().split(' ').filter(String::isNotEmpty).all { part -> parts.any { it.startsWith(part) } }
}

private class Way(val label: String, val glyph: Glyph, val words: String = "", val note: String = "", val outside: Boolean = false, val go: (App) -> Unit) {
    private val search = SettingSearch(label, words)
    fun found(asked: String) = search.found(asked)
}

private fun way(page: Settings) = Way(page.title, page.glyph, page.settings.joinToString(" ") { "${it.head} ${it.label} ${it.note}" }) { it.open(SettingScreen(page)) }
private fun site(label: String, glyph: Glyph, path: String, words: String = "") = Way(label, glyph, words, outside = true) { it.reveal(Place(path), label) }

private val GROUPS = listOf(
    "Your account" to listOf(
        Way("Edit profile", Icons.Edit, "bio photo picture gender website links name username pronouns") { it.editProfile() },
        site("Meta Account", Icons.People, "/accounts/settings/", "accounts center password security email phone two-factor personal details delete deactivate ads payments"),
        Way("Accounts", Icons.Person, "switch add remove account log out sign out") { it.accountsMenu() }),
    "How you use Instagram" to listOf(
        Way("Places and tags", Icons.Location, "saved locations bookmarks hidden hashtags following", "Saved on this phone") { app -> app.show { LibrarySheet(app) } },
        Way("Saved", Icons.Bookmark, "collections saved audio sounds music tracks") { it.shelves() },
        Way("Planned posts", Icons.Clock, "schedule scheduled later calendar reels") { it.planned() },
        Way("Your activity", Icons.Clock, "likes comments history time interactions download") { it.open(HistoryScreen()) },
        site("Archive", Icons.Reload, "/archive/stories/", "stories"),
        site("Insights", Icons.Eye, "/accounts/insights/?timeframe=30", "views followers statistics analytics professional"),
        site("Your QR code", Icons.Grid, "/qr/", "share profile scan"),
        Way("In-app alerts", Icons.Bell, "notifications comments likes messages mentions followers pause quiet", "Only while this account is open") { app -> app.show { AlertSheet(app) } },
        site("Notifications", Icons.Bell, "/accounts/notifications/", "push email pause")),
    "Who can see your content" to listOf(way(Settings.PRIVACY),
        site("Close friends", Icons.Star, "/accounts/close_friends/", "stories"),
        site("Blocked", Icons.Block, "/accounts/blocked_accounts/", "block people unblock"),
        site("Hide story and live", Icons.EyeOff, "/accounts/hide_story_and_live/"),
        way(Settings.STATUS)),
    "How others reach you" to listOf(way(Settings.CONTACT),
        site("Story replies", Icons.Reply, "/accounts/messages_and_story_replies/", "messages"),
        way(Settings.TAGS), way(Settings.APPROVE),
        site("Comments", Icons.Comment, "/accounts/comments/", "who can comment block"),
        way(Settings.SHARING),
        site("Restricted", Icons.Shield, "/accounts/restricted_accounts/", "restrict people"),
        way(Settings.WORDS)),
    "What you see" to listOf(
        Way("Reading filters", Icons.Filters, FILTER_TERMS, "Counts and personal words on this phone") { it.open(FiltersScreen()) },
        Way("Media and text", Icons.Play, "autoplay quality video reel wifi wi-fi mobile data storage clear free space cache pictures text size", "Playback, text size and storage on this phone") { app -> app.show { MediaSheet(app) } },
        Way("Appearance", Icons.Moon, "theme dark light moksha colours colors") { app -> app.show { LookSheet(app) } },
        site("Muted", Icons.Mute, "/accounts/muted_accounts/", "mute accounts"),
        way(Settings.SENSITIVE), way(Settings.COUNTS),
        site("Subscriptions", Icons.Seal, "/accounts/subscriptions/", "creators")),
    "App and website" to listOf(way(Settings.ARCHIVE), way(Settings.MOTION),
        Way("Moksha Settings", Icons.Settings, "accessibility shortcuts debug diagnostics reports browser webview geckoview", "Browser and diagnostics on this phone") { MokshaSettings.show(it.context) },
        site("Language", Icons.Globe, "/language/preferences/"),
        site("Professional account", Icons.Star, "/accounts/convert_to_professional_account/", "creator business account type switch"),
        site("Supervision for teens", Icons.Shield, "/accounts/supervision/?supervision_entrypoint=main_settings_screen", "parents family center"),
        site("Website permissions", Icons.Link, "/accounts/website_permissions/", "apps websites access")),
    "Help" to listOf(
        site("Help and support", Icons.Info, "/settings/help/", "report a problem privacy security support requests"),
        site("Profile status", Icons.Shield, "/settings/help/account_status/", "account removed content limits"),
        Way("About this applet", Icons.Info, "version reader updates software") { app ->
            app.show {
                val info = app.context.packageManager.getPackageInfo(app.context.packageName, 0)
                SheetTitle("Instagram applet")
                Label("Version " + info.versionName.orEmpty(), Modifier.padding(16.dp), 16)
                Label("This independent reader updates with the applet. If a page has changed, check for an applet update from your installation source.", Modifier.padding(16.dp), 15, colors.quiet)
            }
        },
        site("About Instagram", Icons.Globe, "/accounts/more/", "terms privacy policy press jobs api")),
)

/** Every setting in one place, with a field that also finds what is inside the pages. */
@Stable
class SettingsScreen : Screen {
    override val key = "settings"
    override val place = null
    private val words = TextFieldState()
    private val list = LazyListState()

    override suspend fun top(app: App) = glide(list)

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Settings") {
        val asked = words.text.trim().toString().lowercase()
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp)).background(colors.field).heightIn(min = 48.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Search, colors.quiet, size = 20.dp)
            Typing(words, "Search settings", Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp))
            if (asked.isNotEmpty()) Tap(Icons.Close, "Clear", tint = colors.quiet, size = 20.dp) { words.clearText() }
        }
        val found = if (asked.isEmpty()) emptyList() else GROUPS.flatMap { it.second }.filter { way -> way.found(asked) }
        LaunchedEffect(asked) { if (asked.isNotBlank()) list.scrollToItem(0) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), list) {
            if (asked.isEmpty()) for ((title, ways) in GROUPS) {
                item(title) { Head(title) }
                items(ways, { "$title ${it.label}" }) { Row(app, it) }
            } else if (found.isEmpty()) item("none") { Blank("Nothing found", "No setting here matches “${words.text.trim()}”.", action = "Clear") { words.clearText() } }
            else items(found, { it.label }) { Row(app, it) }
            item("end") { Spacer(Modifier.height(DockHeight + 24.dp)) }
        }
    }

    @Composable
    private fun Row(app: App, way: Way) =
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { way.go(app) }.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(way.glyph, colors.strong)
            Column(Modifier.padding(horizontal = 16.dp).weight(1f)) {
                Label(way.label, size = 16, color = colors.text)
                if (way.note.isNotBlank()) Label(way.note, Modifier.padding(top = 2.dp), 13, colors.quiet)
            }
            Icon(if (way.outside) Icons.Globe else Icons.Right, colors.quiet, size = 18.dp, label = if (way.outside) "Opens on Instagram" else null)
        }
}

@Composable
private fun Head(text: String) = Label(text, Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp).semantics { heading() }, 14, colors.quiet, FontWeight.Bold)

/** One page of settings. What Instagram has is read from its own page, and until then nothing can be changed. */
@Stable
class SettingScreen(private val page: Settings) : Screen {
    override val key = "setting:${page.name}"
    override val place = page.place
    /** What the reader chose here. It counts before what the website last said. */
    private val chosen = mutableStateMapOf<String, Any>()
    private val busy = mutableStateMapOf<String, Boolean>()

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, page.title) {
        val info = live.feeds.info(place.list.removePrefix("info "))
        val value = info.value
        val late = late(info)
        if (page == Settings.COUNTS) {
            val owner = live.account.verifiedScope
            val observed = value?.opt("counts") as? Boolean
            LaunchedEffect(owner, observed) {
                if (owner != null && observed != null && !chosen.containsKey("counts") && app.live === live)
                    app.library.instagramCounts(owner, observed)
            }
        }
        if (value == null && late.value) return@Page Blank("This didn’t load", "Instagram didn’t say what your settings are.", action = "Try again") { late.value = false; app.scope.launch { live.actions.again(place) } }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (page == Settings.COUNTS || page == Settings.WORDS) {
                Label("These settings affect your Instagram account.", Modifier.padding(16.dp), 15, colors.quiet)
            }
            for (setting in page.settings) {
                if (value != null && !value.has(setting.key)) continue
                val now = chosen[setting.key] ?: value?.opt(setting.key)
                if (setting.head.isNotEmpty()) Head(setting.head)
                if (setting.answers.isEmpty()) Toggle(setting.label, setting.note, now == true, now != null) { flip(app, live, setting, it) }
                else {
                    Head(setting.label)
                    if (setting.note.isNotEmpty()) Label(setting.note, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), 14, colors.quiet)
                    for ((answer, label) in setting.answers) Option(label, now == answer, now != null && busy[setting.key] != true) { if (now != answer) choose(app, live, setting, answer, now!!) }
                }
            }
            page.more?.let { (label, path) -> Divider(Modifier.padding(vertical = 8.dp)); Step(label, "", Icons.Globe) { app.reveal(Place(path), label) } }
            Spacer(Modifier.height(DockHeight + 24.dp))
        }
    }

    private suspend fun send(live: Live, setting: Setting, value: Any) = live.actions.write("setting", "setting ${setting.key}", JSONObject().put("key", setting.key).put("value", value), place)

    private fun flip(app: App, live: Live, setting: Setting, on: Boolean) {
        val turn = {
            val owner = live.account.verifiedScope
            live.actions.wish("setting ${page.name} ${setting.key}", on, { busy[setting.key] = it }, { chosen[setting.key] = it }, { send(live, setting, it) },
                done = { result ->
                    if (page == Settings.COUNTS && result == Outcome.DONE && owner != null && app.live === live)
                        app.library.instagramCounts(owner, on)
                }) { result, held -> missed(app, live, setting, result, held) }
        }
        if (page != Settings.PRIVACY) turn()
        else if (on) app.ask("Make your profile private?", "Only followers you approve will see your photos and videos. Nobody new can use your sounds or share your reels.", "Make private") { turn() }
        else app.ask("Make your profile public?", "Anyone can see your photos and videos, on and off Instagram.", "Make public") { turn() }
    }

    private fun choose(app: App, live: Live, setting: Setting, answer: String, before: Any) {
        chosen[setting.key] = answer
        busy[setting.key] = true
        live.actions.scope.launch {
            val result = try { send(live, setting, answer) } finally { busy[setting.key] = false }
            if (result != Outcome.DONE) missed(app, live, setting, result, before)
        }
    }

    private suspend fun missed(app: App, live: Live, setting: Setting, result: Outcome, held: Any) {
        if (result == Outcome.FAILED) { chosen[setting.key] = held; app.tell("Couldn’t change “${setting.label}”"); return }
        // The website is read again, and what it says then is what holds.
        app.tell("Instagram didn’t confirm “${setting.label}”", "Check on Instagram") { app.reveal(place, page.title) }
        live.feeds.info(place.list.removePrefix("info ")).value = null
        chosen.remove(setting.key)
        live.actions.again(place)
    }
}

/** One of several answers. */
@Composable
fun Option(label: String, chosen: Boolean, enabled: Boolean = true, action: () -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).selectable(chosen, enabled, Role.RadioButton, onClick = action).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(label, Modifier.weight(1f), 16, if (enabled || chosen) colors.text else colors.quiet)
        Box(Modifier.size(20.dp).then(if (chosen) Modifier.background(colors.action, CircleShape) else Modifier.border(2.dp, colors.quiet, CircleShape)), Alignment.Center) {
            if (chosen) Icon(Icons.Check, colors.onAction, size = 14.dp)
        }
    }

/** Turns true when a page of settings has had its time and still said nothing. */
@Composable
fun late(info: Info): MutableState<Boolean> {
    val late = remember(info) { mutableStateOf(false) }
    val known = info.value != null
    LaunchedEffect(info, known, late.value) { if (known) late.value = false else if (!late.value) { kotlinx.coroutines.delay(25_000); late.value = true } }
    return late
}
