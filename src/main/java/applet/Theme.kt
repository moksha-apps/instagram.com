package applet

import androidx.compose.foundation.LocalIndication
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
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
    /** The outline of a field, a chip or a floating card. */
    val edge: Color = divider,
    /** A strip that tells something, and a row that is new or chosen. */
    val cream: Color = card,
    /** The groove of a control with several positions, and a chat bubble from someone else. */
    val track: Color = field,
    /** What stands in while something loads, and a control that is off. */
    val fog: Color = field,
    /** Longer text that is not the main thing. */
    val soft: Color = text,
    /** The colour of an icon that wants to be noticed without alarm. */
    val note: Color = danger,
    /** Pressed-in ink on a pale plate, such as the outline of a secondary button. */
    val rim: Color = edge,
    /** The plate of a short message at the bottom, its words and its next step. */
    val toast: Color = strong,
    val onToast: Color = page,
    val toastAction: Color = onToast,
) {
    val link get() = action
    val like get() = danger
}

/** The one gold action a screen may have. The same under every theme. */
val Gold = Brush.verticalGradient(0f to Color(0xfff7d98c), .48f to Color(0xffe8ba5c), 1f to Color(0xffd29a3c))
val GoldEdge = Color(0xffc99636)
val GoldInk = Color(0xff2a1406)
/** A plate behind words that lie on a picture, and those words. */
val Plate = Color(0xe022100c)
val OnPlate = Color(0xfff7f1e6)

val Light = Palette(
    dark = false, page = Color(0xffffffff), card = Color(0xfff5f5f5), field = Color(0xffefefef), text = Color(0xff191c1b), strong = Color(0xff101010), quiet = Color(0xff555555),
    divider = Color(0xffdbdbdb), action = Color(0xff174ea6), onAction = Color(0xffffffff), danger = Color(0xffa02020), mark = Color(0xffc52b47), onMark = Color(0xffffffff),
)

val Dark = Palette(
    dark = true, page = Color(0xff121212), card = Color(0xff202124), field = Color(0xff303134), text = Color(0xfff5f5f5), strong = Color(0xffffffff), quiet = Color(0xffc4c7c5),
    divider = Color(0xff454746), action = Color(0xffa8c7fa), onAction = Color(0xff062e6f), danger = Color(0xffffb4ab), mark = Color(0xffff98a6), onMark = Color(0xff161616),
)

/** Moksha's own light theme: white pages, warm sheets and wine controls. */
val MokshaLight = Palette(
    dark = false, page = Color(0xffffffff), card = Color(0xfffbf7ef), field = Color(0xfff1e8da), text = Color(0xff1e1419), strong = Color(0xff22100c), quiet = Color(0xff65585e),
    divider = Color(0x1f3c1828), action = Color(0xff5e1a14), onAction = Color(0xfffbf7ef), danger = Color(0xffa0322f), mark = Color(0xffa0322f), onMark = Color(0xffffffff),
    edge = Color(0x3d3c1828), cream = Color(0xfff7f1e6), track = Color(0xfff1e8da), fog = Color(0xffe9e1d1), soft = Color(0xff3b2f35), rim = Color(0x8c22100c),
    toast = Color(0xff22100c), onToast = Color(0xfff7f1e6), toastAction = Color(0xffecc6a0),
)

/** The same warmth for what is always dark: reels, stories and the viewer. */
private val MokshaNight = Palette(
    dark = true, page = Color(0xff231a1d), card = Color(0xff2d2226), field = Color(0xff3a2d31), text = Color(0xfff7f1e6), strong = Color(0xfff7f1e6), quiet = Color(0xffcdbfb3),
    divider = Color(0x29f7f1e6), action = Color(0xffecc6a0), onAction = Color(0xff22100c), danger = Color(0xffff9a8f), mark = Color(0xffa0322f), onMark = Color(0xffffffff),
    edge = Color(0x4df7f1e6), cream = Color(0xff33272b), track = Color(0xff3a2d31), fog = Color(0xff3f3135), soft = Color(0xffd9cbbd), note = Color(0xffecc6a0), rim = Color(0x80f7f1e6),
    toast = Color(0xfff7f1e6), onToast = Color(0xff22100c), toastAction = Color(0xff5e1a14),
)

/** What these colors become on a page that is always dark. */
val Palette.night: Palette get() = if (this === MokshaLight || this === MokshaNight) MokshaNight else Dark

private val current = staticCompositionLocalOf { Light }

val colors: Palette @Composable get() = current.current

/** The warm themes draw with Zen Maru; the classic ones keep the phone's own sans. */
private val Palette.fonts: Fonts get() = if (this === MokshaLight || this === MokshaNight) MokshaFonts else ClassicFonts

@Composable
fun Themed(palette: Palette, content: @Composable () -> Unit) =
    CompositionLocalProvider(current provides palette, LocalFonts provides palette.fonts, LocalIndication provides Press, content = content)
