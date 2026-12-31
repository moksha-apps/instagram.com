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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Holds a list that can be pulled down to read it again. The ring shows below what is [above] it. */
@Composable
fun Pulled(pull: Pull, above: Above? = null, content: @Composable BoxScope.() -> Unit) {
    val pulled by remember(pull) { derivedStateOf { pull.offset > 1f } }
    Box(Modifier.fillMaxSize().nestedScroll(pull)) {
        Box(Modifier.fillMaxWidth().then(if (above == null) Modifier else Modifier.padding(above.space())).padding(top = 12.dp).graphicsLayer { val part = (pull.offset / 60.dp.toPx()).coerceIn(0f, 1f); alpha = part; scaleX = .6f + .4f * part; scaleY = scaleX }, Alignment.TopCenter) { if (pulled) Ring() }
        // An empty page has nothing that scrolls, so this passes its drags on to the pull.
        Box(Modifier.fillMaxSize().scrollable(rememberScrollableState { 0f }, Orientation.Vertical).graphicsLayer { translationY = pull.offset }, content = content)
    }
}

@Composable
fun rememberPull(key: Any, refresh: suspend () -> Unit): Pull {
    val scope = rememberCoroutineScope()
    val touch = LocalHapticFeedback.current
    val far = with(LocalDensity.current) { 64.dp.toPx() }
    val gestures = LocalGestures.current
    return remember(key) { Pull(scope, gestures, far, { touch.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }, refresh) }
}

/** Pull down at the top of a list by [far] to run [refresh]. */
@Stable
class Pull(private val scope: CoroutineScope, private val gestures: Gestures, private val far: Float, private val reached: () -> Unit, private val refresh: suspend () -> Unit) : NestedScrollConnection {
    var offset by mutableFloatStateOf(0f)
        private set
    private var running = false
    /** What [Gestures.count] was when the finger last moved it. */
    private var by = 0
    private var motion: Job? = null

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (running || offset <= 0f || available.y >= 0f) return Offset.Zero
        val used = maxOf(available.y, -offset)
        move(used)
        return Offset(0f, used)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (running || available.y <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
        move(available.y * .6f)
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (running || offset <= 0f) return Velocity.Zero
        if (offset > far && by == gestures.count) run() else glide(0f, available.y)
        return available
    }

    fun run() {
        if (running) return
        running = true
        scope.launch {
            try {
                glide(far)
                refresh()
            } finally {
                running = false
                glide(0f)
            }
        }
    }

    private fun move(by: Float) {
        this.by = gestures.count
        motion?.cancel()
        val before = offset
        // The further it is pulled, the less it gives.
        offset = (offset + if (by > 0f) by * (1f - offset / (far * 3f)).coerceAtLeast(0f) else by).coerceAtLeast(0f)
        if (before <= far && offset > far) reached()
    }

    private fun glide(to: Float, speed: Float = 0f) {
        motion?.cancel()
        motion = scope.launch { animate(offset, to, speed.coerceAtMost(0f), Motion.settle()) { value, _ -> offset = value.coerceAtLeast(0f) } }
    }
}
