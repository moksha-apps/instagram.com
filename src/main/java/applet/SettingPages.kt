package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** The pages of Instagram's own settings that the applet reads and changes. */
enum class Sheaf(path: String) {
    PRIVACY("settings/v2/account_privacy"), STATUS("activity_status"), TAGS("settings/v2/tags_and_mentions"), APPROVE("manually_approve_tags"),
    SHARING("settings/v2/sharing_and_reuse"), WORDS("settings/v2/hidden_words"), CONTACT("settings/v2/message_controls"),
    SENSITIVE("settings/v2/sensitive_content"), COUNTS("settings/v2/hidden_feedback"), ARCHIVE("settings/v2/archiving_and_downloading"), MOTION("accessibility");

    val slug = path.substringAfterLast('/')
    val place = Place("/accounts/$path/", "info form:$slug")
}

/** One setting. Without [answers] it is a switch. The [key] is the one the page side knows it by. With [folded] the answers wait in a sheet. */
class Setting(val form: Sheaf, val key: String, val label: String, val note: String = "", val head: String = "", val answers: List<Pair<String, String>> = emptyList(), val folded: Boolean = false)

private val PEOPLE = listOf("everyone" to "Everyone", "people_you_follow" to "People you follow", "off" to "No one")

/** The pages of settings as the applet shows them. One can bring together several of Instagram's. */
enum class Topic(val title: String, val glyph: Glyph, val settings: List<Setting>, val words: String = "") {
    PRIVACY("Account privacy", Icons.Lock, listOf(
        Setting(Sheaf.PRIVACY, "private", "Private account", "Only people you accept can see your posts, stories and followers"))),
    CONTACT("Messages and story replies", Icons.Chat, listOf(
        Setting(Sheaf.CONTACT, "write", "Message requests", head = "Who can write to you", answers = listOf("everyone" to "Everyone", "people_i_may_know" to "Your followers", "nobody" to "No one"), folded = true),
        Setting(Sheaf.CONTACT, "group", "Adding you to groups", answers = listOf("everyone" to "Everyone", "people_i_follow" to "People you follow or have messaged"), folded = true),
        Setting(Sheaf.STATUS, "active", "Show when you’re active", "Turning this off also hides it from you", "What others see")), "read receipts activity status online"),
    TAGS("Tags and mentions", Icons.At, listOf(
        Setting(Sheaf.TAGS, "tag", "Who can tag you", head = "Who can tag you", answers = PEOPLE),
        Setting(Sheaf.APPROVE, "approve", "Approve tags yourself", "Tagged posts wait until you allow them on your profile"),
        Setting(Sheaf.TAGS, "mention", "Who can mention you", head = "Who can mention you", answers = PEOPLE))),
    SHARING("Sharing and reuse", Icons.Share, listOf(
        Setting(Sheaf.SHARING, "stories", "Send your stories in messages", head = "Let people"),
        Setting(Sheaf.SHARING, "posts", "Add your posts and reels to their stories"),
        Setting(Sheaf.SHARING, "reposts", "Repost your posts and reels"),
        Setting(Sheaf.SHARING, "embeds", "Show your posts on other websites", answers = listOf("1" to "On", "2" to "Off"), folded = true),
        Setting(Sheaf.SHARING, "products", "Show your posts with products", "Shops can ask to show your posts and reels next to what they sell", "Shops"),
        Setting(Sheaf.SHARING, "approveProducts", "Accept those requests by itself", "Shops don’t wait for your answer")), "embeds website repost"),
    WORDS("Hidden words", Icons.Hash, listOf(
        Setting(Sheaf.WORDS, "comments", "Hide rude comments", "They are kept apart under the post"),
        Setting(Sheaf.WORDS, "advanced", "Hide more that may be rude", "Some of them may be harmless"),
        Setting(Sheaf.WORDS, "requests", "Hide rude message requests", "They go to a folder of their own"),
        Setting(Sheaf.WORDS, "ownComments", "Hide comments with these words", head = "Your own words on Instagram"),
        Setting(Sheaf.WORDS, "ownRequests", "Hide message requests with these words")), "$FILTER_TERMS offensive"),
    CONTENT("Content preferences", Icons.Sliders, listOf(
        Setting(Sheaf.SENSITIVE, "sensitive", "Sensitive content", head = "Sensitive content", answers = listOf("0" to "More", "1" to "Standard", "2" to "Less"))), "suggested posts pause 30 days political not interested start over"),
    COUNTS("Like and share counts", Icons.Heart, listOf(
        Setting(Sheaf.COUNTS, "counts", "Hide counts on other people’s posts")), "hidden numbers likes shares views plays phone"),
    ARCHIVE("Archiving and downloading", Icons.Archive, listOf(
        Setting(Sheaf.ARCHIVE, "archive", "Save stories to your archive", "Only you can see them there")), "highlights live download"),
    ACCESS("Accessibility", Icons.Access, listOf(
        Setting(Sheaf.MOTION, "motion", "Reduce motion on Instagram’s pages", "The applet itself follows Android", "Movement")), "autoplay video text size quality wifi wi-fi mobile data captions");

    val forms = settings.map { it.form }.distinct()
}

/**
 * A page of settings. What Instagram has is read from its own pages, one after another. Until a setting has been
 * read it is shown as not known and can't be changed. What lives on this phone works at once.
 */
@Stable
class SettingScreen(private val topic: Topic) : Screen {
    override val key = "setting:${topic.name}"
    private var at by mutableIntStateOf(0)
    override val place get() = topic.forms[at].place
    /** What the reader chose here. It counts before what the website last said. */
    private val chosen = mutableStateMapOf<String, Any>()
    private val busy = mutableStateMapOf<String, Boolean>()
    private val silent = mutableStateMapOf<Sheaf, Boolean>()
    private var tries by mutableIntStateOf(0)

    private fun Live.said(form: Sheaf) = feeds.info("form:${form.slug}")
    private fun now(live: Live, setting: Setting): Any? = chosen[setting.key] ?: live.said(setting.form).value?.opt(setting.key)

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, topic.title) {
        Read(app, live)
        val known = topic.forms.filter { live.said(it).value != null }
        val shown = topic.settings.filter { one -> live.said(one.form).value?.has(one.key) != false }
        val failed = topic.forms.any { silent[it] == true && it !in known }
        val local = topic in listOf(Topic.WORDS, Topic.CONTENT, Topic.COUNTS, Topic.ACCESS)
        if (!local && known.isEmpty() && topic.forms.all { silent[it] == true })
            return@Page Blank("This didn’t load", "Instagram didn’t say what your settings are.", action = AGAIN, site = { app.reveal(place, topic.title) }) { retry(live) }
        if (!local && shown.isEmpty())
            return@Page Blank("Not offered here", "Instagram doesn’t show this setting for your account.", site = { app.reveal(place, topic.title) })
        if (failed) Banner("Instagram didn’t say how some of these are set.", Icons.Warn, action = AGAIN) { retry(live) }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Before(app, live)
            for (setting in shown) Row(app, live, setting)
            After(app, live)
            Spacer(Modifier.height(DockHeight + 24.dp))
        }
    }

    /** Goes to the next page that hasn't been read once this one has, or has taken too long. */
    @Composable
    private fun Read(app: App, live: Live) {
        val form = topic.forms[at]
        val info = live.said(form)
        val read = info.value != null
        LaunchedEffect(form, read, tries) {
            if (read) silent.remove(form) else { delay(25_000); silent[form] = true }
            topic.forms.indexOfFirst { live.said(it).value == null && silent[it] != true }.let { if (it >= 0) at = it }
        }
        if (topic == Topic.COUNTS) {
            val owner = live.account.verifiedScope
            val observed = info.value?.opt("counts") as? Boolean
            LaunchedEffect(owner, observed) { if (owner != null && observed != null && "counts" !in chosen) app.library.instagramCounts(owner, observed) }
        }
    }

    private fun retry(live: Live) {
        val first = topic.forms.indexOfFirst { live.said(it).value == null }
        silent.clear()
        tries++
        if (first < 0) return
        at = first
        live.actions.scope.launch { live.actions.again(topic.forms[first].place) }
    }

    @Composable
    private fun Row(app: App, live: Live, setting: Setting) {
        val now = now(live, setting)
        if (setting.head.isNotEmpty()) Section(setting.head)
        val free = now != null && busy[setting.key] != true
        when {
            setting.answers.isEmpty() -> if (now is Boolean) Toggle(setting.label, setting.note, now) { flip(app, live, setting, it) } else Unknown(setting)
            setting.folded -> if (now == null) Unknown(setting) else Go(setting.label, setting.answers.find { it.first == now }?.second ?: "Not known", setting.note) {
                app.show {
                    SheetTitle(setting.label)
                    for ((answer, label) in setting.answers) ChoiceRow(label, now(live, setting) == answer, busy[setting.key] != true) { app.hide(); choose(app, live, setting, answer) }
                }
            }
            else -> for ((answer, label) in setting.answers) ChoiceRow(label, now == answer, free) { choose(app, live, setting, answer) }
        }
    }

    /** A setting whose value Instagram hasn't told yet. */
    @Composable
    private fun Unknown(setting: Setting) = Line(setting.label, Modifier.semantics { contentDescription = "Not known yet" }, setting.note, tint = colors.quiet) {
        Spacer(Modifier.size(46.dp, 26.dp).background(colors.fog, Control))
    }

    @Composable
    private fun Before(app: App, live: Live) {
        val owner = live.account.verifiedScope ?: return
        when (topic) {
            Topic.CONTENT -> SuggestionPause(app)
            Topic.ACCESS -> Playing(app)
            Topic.COUNTS -> Toggle("Hide counts on this phone", "Likes, shares, reposts and plays on what other people post", app.library.counts.local) { if (app.fronted) app.library.localCounts(owner, it) }
            else -> { }
        }
    }

    @Composable
    private fun After(app: App, live: Live) {
        val owner = live.account.verifiedScope ?: return
        @Composable
        fun site(label: String, path: String) = Go(label, note = OPENS) { app.reveal(Place(path), label) }
        when (topic) {
            Topic.PRIVACY -> Note("People who follow you now keep following you.")
            Topic.CONTACT -> site("Story replies and read receipts", "/accounts/messages_and_story_replies/")
            Topic.WORDS -> { site("Your word list on Instagram", "/accounts/hide_custom_words/"); WordList(app, owner) }
            Topic.CONTENT -> {
                Section("More")
                Go("Hidden words and tags", app.library.words.entries.size.let { if (it > 0) "$it" else "" }) { app.open(SettingScreen(Topic.WORDS)) }
                site("Political content and starting over", "/accounts/settings/")
            }
            Topic.COUNTS -> Note("You can still see who liked a post. To hide counts on your own post, use its menu.")
            Topic.ARCHIVE -> { site("Story archive", "/archive/stories/"); site("Download your information", "/your_activity/") }
            else -> { }
        }
    }

    private suspend fun send(live: Live, setting: Setting, value: Any) =
        live.actions.write("setting", "setting ${setting.key}", JSONObject().put("key", setting.key).put("value", value), setting.form.place)

    /** Kept for the next time this page is opened, since Instagram has confirmed it. */
    private fun settled(live: Live, setting: Setting, value: Any) {
        val info = live.said(setting.form)
        info.value = JSONObject(info.value?.toString() ?: return).put(setting.key, value)
    }

    private fun flip(app: App, live: Live, setting: Setting, on: Boolean) {
        val turn = {
            val owner = live.account.verifiedScope
            live.actions.wish("setting ${setting.key}", on, { busy[setting.key] = it }, { chosen[setting.key] = it }, { send(live, setting, it) },
                done = { result ->
                    if (result == Outcome.DONE) {
                        settled(live, setting, chosen[setting.key] ?: on)
                        if (setting.form == Sheaf.COUNTS && owner != null && app.live === live) app.library.instagramCounts(owner, chosen[setting.key] == true)
                    }
                }) { result, held -> missed(app, live, setting, result, held) }
        }
        if (setting.form != Sheaf.PRIVACY) turn()
        else if (on) app.ask("Switch to a private account?", "New followers will need your OK. Your posts won’t show in search or on Explore.", "Go private", danger = false) { turn() }
        else app.ask("Switch to a public account?", "Anyone can see your photos and videos, on and off Instagram.", "Go public", danger = false) { turn() }
    }

    private fun choose(app: App, live: Live, setting: Setting, answer: String) {
        val before = now(live, setting) ?: return
        if (before == answer || busy[setting.key] == true) return
        chosen[setting.key] = answer
        busy[setting.key] = true
        live.actions.scope.launch {
            val result = try { send(live, setting, answer) } finally { busy[setting.key] = false }
            if (result == Outcome.DONE) settled(live, setting, answer) else missed(app, live, setting, result, before)
        }
    }

    private suspend fun missed(app: App, live: Live, setting: Setting, result: Outcome, held: Any) {
        if (result == Outcome.FAILED) { chosen[setting.key] = held; app.tell("Couldn’t change “${setting.label}”"); return }
        // The website is read again, and what it says then is what holds.
        app.tell("Instagram didn’t confirm “${setting.label}”", "Check on Instagram") { app.reveal(setting.form.place, topic.title) }
        live.said(setting.form).value = null
        chosen.remove(setting.key)
        at = topic.forms.indexOf(setting.form)
        live.actions.again(setting.form.place)
    }
}

/** Turns true when a page of settings has had its time and still said nothing. */
@Composable
fun late(info: Info): MutableState<Boolean> {
    val late = remember(info) { mutableStateOf(false) }
    val known = info.value != null
    LaunchedEffect(info, known, late.value) { if (known) late.value = false else if (!late.value) { delay(25_000); late.value = true } }
    return late
}
