package applet

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Holds a list that can be pulled down to read it again. The ring shows [top] below the edge. */
@Composable
fun Pulled(pull: Pull, top: Dp, content: @Composable BoxScope.() -> Unit) {
    val pulled by remember(pull) { derivedStateOf { pull.offset > 1f } }
    Box(Modifier.fillMaxSize().nestedScroll(pull)) {
        Box(Modifier.fillMaxWidth().padding(top = top + 12.dp).graphicsLayer { alpha = (pull.offset / 60.dp.toPx()).coerceIn(0f, 1f) }, Alignment.TopCenter) { if (pulled) Ring() }
        // An empty page has nothing that scrolls, so this passes its drags on to the pull.
        Box(Modifier.fillMaxSize().scrollable(rememberScrollableState { 0f }, Orientation.Vertical).graphicsLayer { translationY = pull.offset }, content = content)
    }
}

@Composable
fun rememberPull(key: Any, refresh: suspend () -> Unit): Pull {
    val scope = rememberCoroutineScope()
    return remember(key) { Pull(scope, refresh) }
}

/** Pull down at the top of a list to run [refresh]. */
@Stable
class Pull(private val scope: CoroutineScope, private val refresh: suspend () -> Unit) : NestedScrollConnection {
    var offset by mutableFloatStateOf(0f)
        private set
    private var running = false
    private var motion: Job? = null

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (running || offset <= 0f || available.y >= 0f) return Offset.Zero
        val used = maxOf(available.y, -offset)
        move(used)
        return Offset(0f, used)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (running || available.y <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
        move(available.y * .45f)
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (running || offset <= 0f) return Velocity.Zero
        if (offset > THRESHOLD) run() else glide(0f)
        return available
    }

    fun run() {
        if (running) return
        running = true
        scope.launch {
            try {
                glide(THRESHOLD)
                refresh()
            } finally {
                running = false
                glide(0f)
            }
        }
    }

    private fun move(by: Float) {
        motion?.cancel()
        offset = (offset + by).coerceIn(0f, THRESHOLD * 2)
    }

    private fun glide(to: Float) {
        motion?.cancel()
        motion = scope.launch { animate(offset, to, animationSpec = Motion.quick()) { value, _ -> offset = value } }
    }

    private companion object { const val THRESHOLD = 150f }
}
