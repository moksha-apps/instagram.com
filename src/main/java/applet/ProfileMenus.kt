package applet

import androidx.compose.runtime.Composable

/** How the reader’s posts did lately. Instagram shows it to professional accounts. */
internal val INSIGHTS = Place("/accounts/insights/?timeframe=30")
internal const val MEASURED = "This covers the last 30 days. Instagram has it for creator and business accounts."

/** Everything of the reader's own that has a page. */
@Composable
internal fun MineSheet(app: App, self: Author?) {
    SheetRow("Saved", Icons.Bookmark) { app.shelves() }
    SheetRow("Your activity", Icons.Clock) { app.open(HistoryScreen()) }
    SheetRow("Archive", Icons.Archive, note = OPENS) { app.reveal(Place("/archive/stories/"), "Archive", "Only you can see these. A story moves here after 24 hours.") }
    SheetRow("Scheduled posts", Icons.Calendar) { app.planned() }
    SheetRow("Insights", Icons.Stats, note = OPENS) { app.reveal(INSIGHTS, "Insights", MEASURED) }
    app.live?.account?.self?.let { me ->
        SheetRow("Close friends", Icons.People) { app.open(ChosenScreen(me, Tie.CLOSE)) }
        SheetRow("Favorites", Icons.Star) { app.open(ChosenScreen(me, Tie.FAVORITE)) }
    }
    if (self != null) SheetRow("QR code", Icons.Qr) { app.open(CodeScreen(self, true)) }
    SheetRow("Settings", Icons.Settings) { app.settings() }
}

/** What can be done with someone else's profile. */
@Composable
internal fun ProfileSheet(app: App, live: Live, handle: String, who: Author?) {
    val place = Site.profile(handle)
    SheetRow("Share profile", Icons.Share) { app.send(place) }
    SheetRow("Send profile in Direct", Icons.Plane) { app.offerLink(place, "Profile link") }
    SheetRow("Copy link", Icons.Link) { app.copy(Site.address(place), "Link copied") }
    if (who == null) return
    SheetRow("QR code", Icons.Qr) { app.open(CodeScreen(who, false)) }
    SheetRow("About this account", Icons.Info, note = OPENS) { app.reveal(place, "About this account", ABOUT) }
    SheetRow("Hide your story from them", Icons.EyeOff, note = OPENS) { app.reveal(Place("/accounts/hide_story_and_live/"), "Hide your story", "Add ${who.handle} to the list, then close to come back.") }
    TieRows(app, live, who)
    SheetRow("Report", Icons.Flag, colors.danger, OPENS) { app.reveal(place, "Report", "Open the three dots beside ${who.handle}, then Report. Instagram asks for the reason next.") }
}
