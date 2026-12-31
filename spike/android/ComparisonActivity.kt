package applet

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import applet.android.BuildConfig
import kotlinx.coroutines.*
import java.util.Locale

private const val id = BuildConfig.COMPARISON
private val ink = Color(0xff261835)
private val accent = Color(0xff6733bb)
private val paper = Color(0xfff4effa)
private val round = RoundedCornerShape(16.dp)

private fun Long.ms() = String.format(Locale.US, "%.2f", this / 1e6)
private fun List<Long>.median() = sorted()[size / 2]

// Exercise all six live decisions. Consume every result in a stable digest.
private fun decisions(): Int {
    var digest = 0
    val statuses = arrayOf(null, "confirmed", "uncertain", "rejected", "pending", "cancelled")
    val phases = Blood.Phase.entries
    repeat(6000) { i ->
        val a = i and 1 != 0
        val b = i and 2 != 0
        val c = i and 4 != 0
        val d = i and 8 != 0
        val route = when (Blood.search(a, b, c, d)) {
            null -> 0
            Site.typing -> 1
            else -> 2
        }
        digest = digest * 31 + route
        digest = digest * 31 + Blood.allowance(a, b, c)
        digest = digest * 31 + Blood.accepts(a, b, c, d).compareTo(false)
        digest = digest * 31 + Blood.gate(a, b, c, d).ordinal
        digest = digest * 31 + Blood.permitted(phases[i % 5], phases[i / 5 % 5]).compareTo(false)
        digest = digest * 31 + Blood.lookup(statuses[i % 6], i / 6 % 2 == 0, i / 12 % 2 == 0).ordinal
    }
    return digest
}

private suspend fun browserRead(view: WebView): Long {
    val loaded = CompletableDeferred<Unit>()
    val count = CompletableDeferred<String>()
    view.webViewClient = object : WebViewClient() {
        override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
            val failure = IllegalStateException("Local renderer stopped")
            loaded.completeExceptionally(failure)
            count.completeExceptionally(failure)
            return true
        }
        override fun onPageFinished(view: WebView, url: String) { loaded.complete(Unit) }
    }
    val html = buildString {
        append("<!doctype html><meta charset=utf-8>")
        repeat(200) { append("<article>Studio $it</article>") }
    }
    val start = System.nanoTime()
    view.loadDataWithBaseURL("https://fixture.invalid/", html, "text/html", "UTF-8", null)
    loaded.await()
    view.evaluateJavascript("Array.from(document.querySelectorAll('article')).filter(x => x.textContent.startsWith('Studio 1')).length") {
        count.complete(it)
    }
    check(count.await() == "111")
    return System.nanoTime() - start
}

class ComparisonActivity : ComponentActivity() {
    companion object {
        init {
            if (Build.VERSION.SDK_INT >= 28) WebView.setDataDirectorySuffix("comparison")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(ComposeView(this).apply { setContent { Panel() } })
    }

    @Composable
    private fun Panel() {
        val scope = rememberCoroutineScope()
        val list = rememberLazyListState()
        var busy by remember { mutableStateOf(false) }
        var label by remember { mutableStateOf("Local search") }
        var drawn by remember { mutableStateOf<CompletableDeferred<Long>?>(null) }
        var result by remember { mutableStateOf("Search, scroll and account checks use synthetic data. No sign-in required.") }

        suspend fun show(value: String): Long {
            val next = CompletableDeferred<Long>()
            val start = System.nanoTime()
            label = value
            drawn = next
            return next.await() - start
        }

        suspend fun measure() {
            list.scrollToItem(0)
            check(Blood.search(true, false, false, false) == null)
            show("Search")
            val echoes = (1..8).map { show("Studio 1".take(it)) }
            check(Blood.search(true, true, false, false) == Site.typing)
            val web = WebView(this@ComparisonActivity)
            val reads = try {
                web.settings.blockNetworkLoads = true
                web.settings.allowFileAccess = false
                web.settings.allowContentAccess = false
                // Only the fixed, local query above runs. The renderer has no network access.
                web.settings.javaScriptEnabled = true
                browserRead(web)
                (1..5).map { browserRead(web) }
            } finally { web.destroy() }
            check(Blood.accepts(false, true, true, true))
            show("111 local results")
            val frames = mutableListOf<Long>()
            var last = withFrameNanos { it }
            repeat(90) {
                check(Blood.allowance(true, true, true) == 0)
                list.scrollBy(32f)
                val tick = withFrameNanos { it }
                frames += tick - last
                last = tick
            }
            check(Blood.allowance(false, true, true) == 2)
            check(Blood.gate(true, false, false, false) == Blood.Gate.WRITE)
            check(!Blood.permitted(Blood.Phase.DISPATCHED, Blood.Phase.DISPATCHED))
            check(Blood.lookup("uncertain", false, false) == ReceiptStep.ASK)
            check(Blood.gate(false, false, false, false) == Blood.Gate.CLEAR)
            check(!Blood.accepts(false, false, true, true))
            show("Late result blocked")
            val (digest, costs) = withContext(Dispatchers.Default) {
                val expected = decisions()
                repeat(3) { check(decisions() == expected) }
                expected to (1..11).map {
                    val start = System.nanoTime()
                    val actual = decisions()
                    val elapsed = System.nanoTime() - start
                    check(actual == expected)
                    elapsed
                }
            }
            val slow = frames.count { it > 25_000_000L }
            val p95 = frames.sorted()[85]
            Log.i("IgPair", "id=$id digest=$digest drawMs=${echoes.median().ms()} webMs=${reads.median().ms()} " +
                "slow=$slow p95Ms=${p95.ms()} batchMs=${costs.median().ms()} policies=36000")
            result = "Edit to draw    ${echoes.median().ms()} ms\nLocal page    ${reads.median().ms()} ms\n" +
                "Scroll    $slow of 90 intervals over 25 ms\n36,000 decisions    ${costs.median().ms()} ms"
        }

        Column(Modifier.fillMaxSize().background(Color.White).systemBarsPadding()
            .verticalScroll(rememberScrollState()).padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            BasicText(if (Blood.available) "BLOOD   /   ARM64" else "KOTLIN   /   ANDROID",
                style = TextStyle(accent, 13.sp, FontWeight.Bold))
            BasicText("Instagram $id", style = TextStyle(ink, 32.sp, FontWeight.Bold))
            Action("Open Instagram", !busy, ink) {
                startActivity(Intent(this@ComparisonActivity, MainActivity::class.java))
            }
            Action(if (busy) "Running…" else "Run comparison", !busy, accent) {
                busy = true
                result = "Measuring local work…"
                scope.launch {
                    try {
                        withTimeout(30_000) { measure() }
                    } catch (e: TimeoutCancellationException) {
                        result = "Run timed out. Keep this screen open and try again."
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Log.e("IgPair", "id=$id failed", e)
                        result = "Run failed. Check the Dev log."
                    } finally { busy = false }
                }
            }
            BasicText(result, style = TextStyle(color = ink, fontSize = 16.sp, lineHeight = 24.sp))
            val frame = drawn
            BasicText(label, Modifier.drawWithContent {
                drawContent()
                if (frame?.isCompleted == false) frame.complete(System.nanoTime())
            }, style = TextStyle(accent, 17.sp, FontWeight.Bold))
            LazyColumn(Modifier.fillMaxWidth().height(160.dp).background(paper, round), state = list,
                userScrollEnabled = !busy) {
                items(111) { index ->
                    val number = when {
                        index == 0 -> 1
                        index <= 10 -> 9 + index
                        else -> 89 + index
                    }
                    BasicText("Studio $number", Modifier.fillMaxWidth().padding(14.dp),
                        style = TextStyle(ink, 16.sp))
                }
            }
        }
    }

    @Composable
    private fun Action(name: String, enabled: Boolean, color: Color, click: () -> Unit) {
        BasicText(name, Modifier.fillMaxWidth().background(color, round).clickable(enabled = enabled, onClick = click)
            .padding(18.dp), style = TextStyle(Color.White, 17.sp, FontWeight.SemiBold))
    }
}
