package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*

/** How high the bar over a page really is, in [pixels] and with the clock. It grows with the size of the text. */
@Stable
class Above internal constructor(private val density: Density, start: Int) {
    var pixels by mutableIntStateOf(start)
        internal set

    /** Leaves the bar free at the top. It is read while the page is measured, so the page moves together with the bar. */
    fun space(bottom: Dp = 0.dp): PaddingValues = Space(this, bottom)

    private data class Space(val above: Above, val bottom: Dp) : PaddingValues {
        override fun calculateLeftPadding(layoutDirection: LayoutDirection) = 0.dp
        override fun calculateRightPadding(layoutDirection: LayoutDirection) = 0.dp
        override fun calculateTopPadding() = with(above.density) { above.pixels.toDp() }
        override fun calculateBottomPadding() = bottom
    }
}

/** A page under its [bar]. The bar is measured first, so the page knows from the start how much of its top is covered. [modifier] is for what moves the bar. */
@Composable
fun Headed(bar: @Composable ColumnScope.() -> Unit, modifier: Modifier = Modifier, page: @Composable BoxScope.(Above) -> Unit) {
    val density = LocalDensity.current
    val status = WindowInsets.statusBars.getTop(density)
    val above = remember(density) { Above(density, status + with(density) { BarHeight.roundToPx() }) }
    Layout({
        Box { page(above) }
        Column(modifier.fillMaxWidth().background(colors.page).statusBarsPadding(), content = bar)
    }, Modifier.fillMaxSize()) { (under, over), limits ->
        val top = over.measure(limits.copy(minHeight = 0))
        above.pixels = top.height
        val rest = under.measure(limits)
        layout(limits.maxWidth, limits.maxHeight) { rest.place(0, 0); top.place(0, 0) }
    }
}
