package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

// What a page shows while it has nothing: its places while it loads, a small picture and a next step otherwise.

const val AGAIN = "Try again"

/** The small landscape of an empty page: soft dunes, or a [broken] ridge when something went wrong. Always drawn, never fetched. */
@Composable
fun Scenery(broken: Boolean, size: Dp = 120.dp, modifier: Modifier = Modifier) =
    Spacer(modifier.size(size).clip(Control).drawWithCache {
        val sky = Brush.verticalGradient(if (broken) listOf(Color(0xfffbf7ef), Color(0xffe4d9c7)) else listOf(Color(0xfff6ebe0), Color(0xffeba985)))
        fun wave(y: Float, high: Float) = Path().apply {
            moveTo(0f, y)
            for (i in 0..2) quadraticTo(i * 67f + 33f, y + if (i % 2 == 0) -high else high, (i + 1) * 67f, y + (i - 1) * 4f)
            lineTo(201f, 200f); lineTo(0f, 200f); close()
        }
        fun ridge(vararg at: Float) = Path().apply { moveTo(at[0], at[1]); for (i in 2 until at.size step 2) lineTo(at[i], at[i + 1]); close() }
        val shapes = if (broken) listOf(ridge(0f, 200f, 60f, 90f, 95f, 140f, 140f, 65f, 200f, 170f, 200f, 200f) to Color(0xff5e1a14), ridge(0f, 200f, 40f, 150f, 90f, 185f, 150f, 130f, 200f, 200f) to Color(0xff231a1d))
        else listOf(wave(100f, 20f) to Color(0xffeba985), wave(124f, 16f) to Color(0xffd8673f), wave(148f, 24f) to Color(0xffa0322f), wave(170f, 14f) to Color(0xff4e1430))
        onDrawBehind {
            drawRect(sky)
            scale(this.size.width / 200f, this.size.height / 200f, androidx.compose.ui.geometry.Offset.Zero) {
                drawCircle(if (broken) Color(0xffa47f70) else Color(0xe6f6ebe0), if (broken) 18f else 24f, androidx.compose.ui.geometry.Offset(if (broken) 70f else 128f, if (broken) 55f else 62f))
                for ((path, color) in shapes) drawPath(path, color)
            }
        }
    })

/** What a screen says when it has nothing to list, with the next step when there is one. [site] opens the page itself. */
@Composable
fun Blank(title: String, detail: String = "", modifier: Modifier = Modifier, action: String = "", small: Boolean = false, kind: Kind = Kind.WINE, broken: Boolean = action == AGAIN, site: (() -> Unit)? = null, run: () -> Unit = {}) =
    Column(modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = if (small) 24.dp else 40.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
        if (!small) Scenery(broken, modifier = Modifier.padding(bottom = 12.dp))
        Label(title, Modifier.semantics { heading() }, if (small) 18 else 23, colors.strong, FontWeight.Bold, height = if (small) 23f else 28f)
        if (detail.isNotEmpty()) Label(detail, size = 15, color = colors.quiet)
        if (action.isNotEmpty() || site != null) FlowRow(Modifier.padding(top = 10.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(4.dp)) {
            if (action.isNotEmpty()) Button(action, kind = kind, glyph = Icons.Reload.takeIf { action == AGAIN }, action = run)
            if (site != null) Button("Open original page", kind = Kind.LINE, action = site)
        }
    }

private val Bone = RoundedCornerShape(2.dp)

/** Post placeholders reserve the media area without requesting animation frames. */
@Composable
fun Bones(modifier: Modifier = Modifier, count: Int = 2) = Placeholders(modifier) { fill ->
    repeat(count) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.size(38.dp).background(fill, CircleShape))
            Column(Modifier.padding(start = 12.dp), Arrangement.spacedBy(7.dp)) { Spacer(Modifier.size(140.dp, 12.dp).background(fill, Bone)); Spacer(Modifier.size(90.dp, 10.dp).background(fill, Bone)) }
        }
        Spacer(Modifier.fillMaxWidth().aspectRatio(1f).background(fill))
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 56.dp, bottom = 24.dp), Arrangement.spacedBy(9.dp)) { Spacer(Modifier.fillMaxWidth(.88f).height(12.dp).background(fill, Bone)); Spacer(Modifier.fillMaxWidth(.55f).height(10.dp).background(fill, Bone)) }
    }
}

/** The shape of a grid with [ratio] tiles. */
@Composable
fun Tiles(modifier: Modifier = Modifier, ratio: Float = 1f, rows: Int = 5) = Placeholders(modifier) { fill ->
    repeat(rows) { Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), Arrangement.spacedBy(2.dp)) { repeat(3) { Spacer(Modifier.weight(1f).aspectRatio(ratio).background(fill)) } } }
}

/** Rows with a face and two lines, for people, comments and chats. */
@Composable
fun Lines(modifier: Modifier = Modifier, count: Int = 8, face: Dp = 44.dp) = Placeholders(modifier) { fill ->
    repeat(count) { index ->
        Row(Modifier.fillMaxWidth().line().padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Spacer(Modifier.size(face).background(fill, CircleShape))
            Column(Modifier.weight(1f), Arrangement.spacedBy(9.dp)) {
                Spacer(Modifier.fillMaxWidth(floatArrayOf(.52f, .38f, .61f)[index % 3]).height(12.dp).background(fill, Bone))
                Spacer(Modifier.fillMaxWidth(floatArrayOf(.92f, .8f, .7f)[index % 3]).height(10.dp).background(fill, Bone))
            }
        }
    }
}

@Composable
fun Placeholders(modifier: Modifier, content: @Composable ColumnScope.(Color) -> Unit) {
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(2_000); late = true }
    val fill = colors.fog
    Box(modifier.fillMaxWidth()) {
        Column(Modifier.clearAndSetSemantics { contentDescription = "Loading" }) { content(fill) }
        if (late) Label("Waiting for Instagram", Modifier.align(Alignment.TopCenter).padding(top = 96.dp).clip(Control).background(colors.card).padding(horizontal = 14.dp, vertical = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }, 14, colors.quiet)
    }
}
