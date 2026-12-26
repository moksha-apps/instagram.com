package applet

import androidx.compose.foundation.LocalIndication
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

fun Color.argb() = toArgb()

/** Every colour a screen may use. A theme is one of these. */
@Immutable
class Palette(
    val dark: Boolean,
    val page: Color,
    /** A sheet or menu that floats above the page. */
    val card: Color,
    /** A text field, a chip, and the shapes shown while something loads. */
    val field: Color,
    val text: Color,
    /** Titles and names. */
    val strong: Color,
    val quiet: Color,
    val divider: Color,
    val action: Color,
    val onAction: Color,
    val danger: Color,
    /** Unread counts, unseen stories and whatever else asks to be noticed. */
    val mark: Color,
    val onMark: Color,
) {
    val link get() = action
    val like get() = danger
}

val Light = Palette(
    dark = false, page = Color(0xfff8f9fc), card = Color(0xffffffff), field = Color(0xffeceaf9), text = Color(0xff171a24), strong = Color(0xff171a24), quiet = Color(0xff535969),
    divider = Color(0xffdadce7), action = Color(0xff4537a8), onAction = Color(0xfff8f9fc), danger = Color(0xffa02538), mark = Color(0xffffe08a), onMark = Color(0xff171a24),
)

val Dark = Palette(
    dark = true, page = Color(0xff10131b), card = Color(0xff1c2030), field = Color(0xff292e43), text = Color(0xfff7f8ff), strong = Color(0xfff7f8ff), quiet = Color(0xffb9c1d8),
    divider = Color(0xff393e50), action = Color(0xffb6acff), onAction = Color(0xff10131b), danger = Color(0xffff98a6), mark = Color(0xffffe08a), onMark = Color(0xff10131b),
)

/** Moksha's own light theme: warm paper, maroon words, orange actions and gold for what is new. */
val MokshaLight = Palette(
    dark = false, page = Color(0xfffdf6e3), card = Color(0xfffffbf0), field = Color(0xffeee8d5), text = Color(0xff4e1430), strong = Color(0xff4e1430), quiet = Color(0xff695244),
    divider = Color(0xffe0d9c3), action = Color(0xffa43a0b), onAction = Color(0xfffdf6e3), danger = Color(0xff971e37), mark = Color(0xfff7ce58), onMark = Color(0xff4e1430),
)

/** The same warmth for what is always dark: reels, stories and the viewer. */
private val MokshaNight = Palette(
    dark = true, page = Color(0xff1a0f10), card = Color(0xff2a191a), field = Color(0xff3b2627), text = Color(0xfffdf6e3), strong = Color(0xfffdf6e3), quiet = Color(0xffd3c0ad),
    divider = Color(0xff4b3434), action = Color(0xffffa45c), onAction = Color(0xff2b0f0a), danger = Color(0xffff98a6), mark = Color(0xfff7ce58), onMark = Color(0xff4e1430),
)

/** What these colors become on a page that is always dark. */
val Palette.night: Palette get() = if (this === MokshaLight || this === MokshaNight) MokshaNight else Dark

private val current = staticCompositionLocalOf { Light }

val colors: Palette @Composable get() = current.current

@Composable
fun Themed(palette: Palette, content: @Composable () -> Unit) =
    CompositionLocalProvider(current provides palette, LocalIndication provides Press, content = content)
