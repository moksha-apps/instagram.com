package applet

import androidx.compose.runtime.snapshotFlow
import computer.nirvana.moksha.sdk.PageDemand
import computer.nirvana.moksha.sdk.bindPages
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** Own all asynchronous demand for one mounted applet, separate from the Activity. */
internal class Instagram(private val app: App, private val live: Live, private val scope: CoroutineScope) {
    private val navigation = app.visits

    private fun demand(): PageDemand<Place> {
        val screen = navigation.top
        val page = screen.place
        if (app.accounts.switching || !app.shown || app.away || page == null || page.desk || page.story)
            return PageDemand(null)
        // A complete local detail has no remote dependency. A missing preview or
        // explicit request for more still goes through the normal browser path.
        if (screen is PostScreen && screen.localDetail && !live.web.requiresExit) return PageDemand(null)
        // The panel has immediate link actions. Let it settle before a cold inbox load competes with the animation.
        if (screen is ShareScreen && page == Site.inbox && !live.web.requiresExit) return PageDemand(page, waitForLayout = true)
        return PageDemand(page, !screen.direct && !page.direct && screen !is CommentsScreen && page != Site.typing)
    }

    fun start() {
        val began = System.currentTimeMillis()
        live.feeds.follow(Site.home.list)
        live.feeds.follow("tray")
        live.account.start()
        live.web.start()
        scope.launch {
            snapshotFlow { demand() }.bindPages(
                withdraw = live.web::pause,
                awaitLayout = { snapshotFlow { navigation.still }.first { it } },
                current = { app.live === live && demand().target == it },
                request = live.web::want
            )
        }
        scope.launch {
            snapshotFlow { app.sheet != null || app.question != null || navigation.top.run { clear && rises } }
                .collect(app.playback::veil)
        }
        scope.launch {
            snapshotFlow { app.menu != null || app.incoming != null }.collect { if (it) app.playback.hush() }
        }
        scope.launch {
            snapshotFlow { live.account.self?.id.takeIf { live.account.phase == Phase.READY } }.collectLatest { owner ->
                if (owner != null) withContext(live.actions.scope.coroutineContext.minusKey(Job)) { live.actions.recover() }
            }
        }
        scope.launch {
            snapshotFlow { app.net.round }.filter { it > 0 }.collect {
                app.playback.again()
                live.feeds.again()
                live.account.again { live.web.back() }
            }
        }
        // Only catch up the visible conversation. Old background screens must
        // not take the browser away from the current task.
        scope.launch {
            snapshotFlow { live.feeds.info("socket").value?.optLong("back") ?: 0L }.filter { it > began }.collect {
                live.web.missed(it)
                demand().target?.takeIf { target -> target.direct }?.let(live.web::catchUp)
            }
        }
        scope.launch {
            snapshotFlow { live.feeds.info("socket").value?.optLong("old") ?: 0L }.filter { it > began }
                .collect { live.web.outdate(Site.inbox) }
        }
    }
}
