package applet

import android.app.ActivityManager
import android.os.SystemClock
import android.widget.FrameLayout
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.PreviewReader
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*

/** Spend at most one idle page load per owner. Keep only the first grid, never a browser cursor. */
internal class Discovery(session: Session, host: FrameLayout, private val scope: CoroutineScope) {
    private val memory = host.context.getSystemService(ActivityManager::class.java)
    private val reader = PreviewReader(session, host,
        Query("discovery", "explorePreview", emptyMap(), "account", emptyList(), "private"))
    private data class Preview(val proof: Long, val owner: String, val until: Long, val rows: List<Entry>)
    private var ready: Preview? = null
    private var attempted = false
    private var generation = 0L
    private var expiry: Job? = null

    fun discard() { generation++; ready = null; expiry?.cancel(); expiry = null }
    fun reset() { discard(); attempted = false }

    suspend fun prepare(live: Live) {
        val app = live.app
        if (attempted || live.feeds.holds(Site.explore.list) || memory.isLowRamDevice ||
            ActivityManager.MemoryInfo().apply { memory.getMemoryInfo(this) }.lowMemory) return
        val owner = live.account.verifiedScope ?: return
        val proof = live.account.proof.value
        val stamp = generation
        fun current() = generation == stamp && app.live === live && app.fronted &&
            app.visits.top.place == Site.home && app.net.unmetered && app.images.shortage == 0 &&
            proof != 0L && live.account.proof.value == proof && live.account.verifiedScope == owner
        if (!current()) return
        attempted = true
        val start = SystemClock.elapsedRealtime()
        Journey.mark("explorePreparing")
        val batch = reader.read(owner, 60, 9_000, Site.explore.path,
            stage = { Journey.mark("explore" + it.name, start) }, current = ::current)
        if (batch == null || !current()) {
            Journey.mark("exploreMiss", start)
            return
        }
        val rows = withContext(Dispatchers.Default) {
            Read.rows(batch.map { it.id to it.value }).filter { it.kind == "post" && it.post != null }
        }
        if (rows.isEmpty() || !current()) return
        ready = Preview(proof, owner, SystemClock.elapsedRealtime() + 60_000, rows)
        expiry = scope.launch {
            delay(60_000)
            if (stamp == generation) ready = null
        }
        val width = app.context.resources.displayMetrics.widthPixels / 3
        for (row in rows.take(6)) row.post?.cover?.let { app.images.soon(it.url(width), width) }
        Journey.mark("explorePrepared", start)
    }

    fun consume(live: Live) {
        val candidate = ready ?: return
        discard()
        if (live.app.fronted && live.account.verifiedScope == candidate.owner &&
            live.account.proof.value == candidate.proof && SystemClock.elapsedRealtime() < candidate.until)
            live.feeds.seedExplore(candidate.rows)
    }
}
