package applet

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** What a profile says at its top. */
@Immutable
internal class Profile(json: JSONObject) {
    class Address(val title: String, val url: String)

    val who = Read.author(json.getJSONObject("who"))
    val bio = Words.of(json.optString("bio"))
    val category: String = json.optString("category")
    val pronouns: String = json.optString("pronouns")
    val posts = json.optLong("posts")
    val followers = json.optLong("followers")
    val following = json.optLong("following")
    val links = json.optJSONArray("links").items { Address(it.optString("title"), it.optString("url")) }
    val mutual = json.optLong("mutual")
    val known = json.optJSONArray("known").strings().filter(String::isNotEmpty)
    val email: String = json.optString("email")
    val phone: String = json.optString("phone")
    val street: String = listOf(json.optString("street"), listOf(json.optString("zip"), json.optString("city")).filter(String::isNotEmpty).joinToString(" ")).filter(String::isNotEmpty).joinToString(", ")
    val reachable get() = email.isNotEmpty() || phone.isNotEmpty() || street.isNotEmpty()
}

/** Who it is, in numbers and words, and what can be done with them. */
@Composable
internal fun ProfileHead(app: App, live: Live, access: Access, who: Author?, bond: Bond?, profile: Profile?, own: Boolean, open: Boolean, modifier: Modifier) {
    val handle = access.handle
    val name = handle.lowercase()
    val similar = live.feeds.follow("similar:$name")
    val shelf = access.of(live.feeds.follow("highlights:$name"))
    var alike by remember { mutableStateOf(false) }
    val blocked = bond?.blocking == true
    Column(Modifier.fillMaxWidth().background(colors.page).then(modifier)) {
        val facts: @Composable RowScope.() -> Unit = {
            val id = profile?.who?.id.orEmpty()
            val listed = id.isNotEmpty() && !blocked && (own || bond?.locks(profile?.who) != true || bond.following)
            val waiting = profile == null && !blocked
            Fact(profile?.posts?.takeIf { !blocked }, "posts", waiting)
            Fact(profile?.followers?.takeIf { !blocked }, "followers", waiting, if (listed) ({ app.follows(handle, id, "followers") }) else null)
            Fact(profile?.following?.takeIf { !blocked }, "following", waiting, if (listed) ({ app.follows(handle, id, "following") }) else null)
        }
        val roomy = roomy
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Face(app, live, who, !blocked)
            if (!roomy) facts()
        }
        if (roomy) Tight(1.6f) { Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 10.dp), content = facts) }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) { About(app, who, profile, own, blocked) }
        FlowRow(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(4.dp), maxItemsInEachRow = if (roomy) 1 else Int.MAX_VALUE) {
            when {
                own -> {
                    Button("Edit profile", Modifier.weight(1f), Kind.LINE, small = true, wide = true, tall = true) { app.editProfile() }
                    Button("Share profile", Modifier.weight(1f), Kind.LINE, small = true, wide = true, tall = true) { who?.let { app.open(CodeScreen(it, true)) } }
                }
                who == null || profile == null || bond == null -> repeat(2) { Spacer(Modifier.weight(1f).height(44.dp).padding(vertical = 4.dp).background(colors.fog, Control)) }
                blocked -> Button("Unblock", Modifier.weight(1f), small = true, wide = true, tall = true) { app.unblock(live, who) }
                !open -> FollowButton(app, live, who, Modifier.weight(1f), true, tall = true)
                else -> {
                    FollowButton(app, live, who, Modifier.weight(1f), true, tall = true)
                    Button("Message", Modifier.weight(1f), Kind.LINE, small = true, wide = true, tall = true) { app.message(who) }
                    if (profile.reachable) Button("Contact", Modifier.weight(1f), Kind.LINE, small = true, wide = true, tall = true) { app.show { ContactSheet(app, profile) } }
                    else if (similar.rows.isNotEmpty() && (bond.following || alike)) Button("Similar", (if (roomy) Modifier.weight(1f) else Modifier).semantics { stateDescription = if (alike) "Shown" else "Hidden" }, Kind.LINE, Icons.PersonAdd, small = true, wide = roomy, tall = true) { alike = !alike }
                }
            }
        }
        AnimatedVisibility(alike && open && similar.rows.isNotEmpty(), enter = Motion.open, exit = Motion.shut) {
            Column(Modifier.padding(bottom = 14.dp)) {
                Heading("Suggested for you", action = "See all") { app.suggestions() }
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { items(similar.rows, { it.key }) { row -> row.person?.let { PersonCard(app, live, it) } } }
            }
        }
        if (open && (own || shelf.isNotEmpty())) Highlights(app, access, shelf, own)
    }
}

@Composable
private fun Face(app: App, live: Live, who: Author?, shown: Boolean) {
    val story = shown && (who?.story ?: 0) > 0
    val fresh = (who?.story ?: 0) > (live.feeds.looked.seen[who?.id] ?: 0)
    Box(Modifier.size(78.dp).clip(CircleShape).clickable(enabled = story, onClickLabel = "Open story") { who?.let { app.stories(it) } }.semantics { contentDescription = "Profile picture" }, Alignment.Center) {
        val place = if (who == null) Modifier else Modifier.origin(app, "story:${who.id}")
        if (story) Ringed(who?.avatar.orEmpty(), 78.dp, fresh, place) else Avatar(who?.avatar.orEmpty(), 78.dp, place)
    }
}

@Composable
private fun RowScope.Fact(count: Long?, label: String, waiting: Boolean, open: (() -> Unit)? = null) =
    Column(Modifier.weight(1f).clip(Control).clickable(open != null, role = Role.Button) { open?.invoke() }.heightIn(min = 48.dp).semantics(mergeDescendants = true) { }, Arrangement.Center, Alignment.CenterHorizontally) {
        if (waiting) Spacer(Modifier.padding(vertical = 5.dp).size(34.dp, 14.dp).background(colors.fog, RoundedCornerShape(2.dp)))
        else Label(count?.let(::short) ?: "–", size = 18, color = colors.strong, weight = FontWeight.Bold, lines = 1, height = 24f)
        Label(label, size = 13, color = colors.quiet, lines = 1, height = 18f)
    }

@Composable
private fun ColumnScope.About(app: App, who: Author?, profile: Profile?, own: Boolean, blocked: Boolean) {
    val title = who?.name?.ifEmpty { who.handle }.orEmpty()
    Row(Modifier.padding(bottom = 1.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        if (title.isNotEmpty()) Label(title, Modifier.weight(1f, false), 16, colors.strong, FontWeight.Bold, height = 22f)
        if (!blocked && !profile?.pronouns.isNullOrEmpty()) Label(profile?.pronouns.orEmpty(), size = 13, color = colors.quiet, lines = 1)
    }
    if (blocked) return
    if (profile == null) {
        for (width in listOf(240.dp, 180.dp)) Spacer(Modifier.padding(top = 8.dp).size(width, 12.dp).background(colors.fog, RoundedCornerShape(2.dp)))
        return
    }
    if (profile.category.isNotEmpty()) Label(profile.category, size = 13.5f, color = colors.quiet, height = 20f)
    if (profile.bio.text.isNotEmpty()) Linked(profile.bio, 15, 21.75f) { app.link(it) }
    if (profile.links.isNotEmpty()) Row(Modifier.clip(Control).clickable(role = Role.Button) { if (profile.links.size == 1) app.link(profile.links[0].url) else app.show { LinksSheet(app, profile) } }.heightIn(min = 44.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Icon(Icons.Link, colors.action, size = 17.dp)
        Label(plain(profile.links[0].url), Modifier.weight(1f, false), 14.5f, colors.action, FontWeight.Bold, 1)
        if (profile.links.size > 1) Label("and ${profile.links.size - 1} more", size = 14.5f, color = colors.action, weight = FontWeight.Bold, lines = 1)
    }
    if (profile.known.isNotEmpty() && !own) {
        val words = remember(profile) {
            val rest = profile.mutual - profile.known.size
            val lead = "Followed by "
            val text = lead + profile.known.joinToString() + when { rest > 1 -> " and $rest others"; rest == 1L -> " and 1 other"; else -> "" }
            var at = lead.length
            Words(text, profile.known.map { one -> Span(at, at + one.length, "author", one).also { at += one.length + 2 } })
        }
        Linked(words, 13.5f, 19f, Modifier.padding(top = if (profile.links.isEmpty()) 6.dp else 0.dp), ink = colors.quiet) { app.link(it) }
    }
}

@Composable
private fun Highlights(app: App, access: Access, shelf: List<Entry>, own: Boolean) =
    LazyRow(Modifier.padding(bottom = 14.dp), contentPadding = PaddingValues(horizontal = 15.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (own) item("new") {
            val highlight = { app.reveal(Site.profile(access.handle), "New highlight", "Tap New in the row of highlights, then choose stories from your archive.") }
            Highlight("New", Modifier.semantics { onClick(OPENS) { highlight(); true } }, highlight) {
                Box(Modifier.size(62.dp).border(1.dp, colors.edge, CircleShape), Alignment.Center) { Icon(Icons.Plus, colors.action, size = 24.dp) }
            }
        }
        items(shelf, { it.key }) { row ->
            Highlight(row.data.optString("title"), Modifier, { app.highlight(shelf, row, access) }) {
                Avatar(row.data.optString("cover"), 62.dp, Modifier.origin(app, "highlight:${row.data.optString("id")}"))
            }
        }
    }

@Composable
private fun Highlight(title: String, modifier: Modifier, open: () -> Unit, face: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Column(modifier.width(66.dp).clickable(source, null, onClickLabel = "Open highlight", onClick = open).give(source), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        face()
        Tight(1.2f) { Label(title, Modifier.fillMaxWidth(), 12.5f, colors.text, lines = 1, align = TextAlign.Center) }
    }
}

@Composable
internal fun LinksSheet(app: App, profile: Profile) {
    SheetTitle("Links")
    for (link in profile.links) SheetRow(plain(link.url), Icons.Link, note = link.title) { app.hide(); app.link(link.url) }
}

/** The ways this business gives to reach it. Each opens the phone's own app for it. */
@Composable
internal fun ContactSheet(app: App, profile: Profile) {
    val start = { action: String, address: String -> app.hide(); try { app.context.startActivity(Intent(action, Uri.parse(address))) } catch (_: android.content.ActivityNotFoundException) { app.warn("No app on this phone can open that") } }
    SheetTitle("Contact ${profile.who.name.ifEmpty { profile.who.handle }}")
    if (profile.email.isNotEmpty()) SheetRow("Email", Icons.Mail, note = profile.email) { start(Intent.ACTION_SENDTO, "mailto:" + Uri.encode(profile.email, "@")) }
    if (profile.phone.isNotEmpty()) SheetRow("Call", Icons.Phone, note = profile.phone) { start(Intent.ACTION_DIAL, "tel:" + Uri.encode(profile.phone, "+")) }
    if (profile.street.isNotEmpty()) SheetRow("Directions", Icons.Location, note = profile.street) { start(Intent.ACTION_VIEW, "geo:0,0?q=" + Uri.encode(profile.street)) }
}
