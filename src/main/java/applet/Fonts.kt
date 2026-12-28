package applet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import applet.android.R

/**
 * The two families a theme draws with. [body] carries titles, names, captions and reading.
 * [mono] carries the small uppercase labels, counts in logs and code, where a fixed advance reads cleaner.
 * Each is bundled, so the first screen draws offline, and both fall back to the phone's own fonts for
 * scripts the Latin subset does not cover.
 */
@Immutable
class Fonts(val body: FontFamily, val mono: FontFamily)

/**
 * Zen Maru Gothic, a rounded humanist sans, for the Moksha theme. The upstream family has no 600, so a
 * SemiBold request draws the 700 file rather than letting the system fake one, which would double the weight.
 */
private val ZenMaru = FontFamily(
    Font(R.font.zen_maru_regular, FontWeight.Normal),
    Font(R.font.zen_maru_medium, FontWeight.Medium),
    Font(R.font.zen_maru_bold, FontWeight.SemiBold),
    Font(R.font.zen_maru_bold, FontWeight.Bold),
)

private val PlexMono = FontFamily(Font(R.font.ibm_plex_mono, FontWeight.Normal))

/** The Moksha theme: rounded Zen Maru for everything, IBM Plex Mono for the small fixed-width labels. */
val MokshaFonts = Fonts(body = ZenMaru, mono = PlexMono)

/** The classic themes stay on the phone's own sans, so they read the way the rest of Android does. */
val ClassicFonts = Fonts(body = FontFamily.Default, mono = PlexMono)

val LocalFonts = staticCompositionLocalOf { ClassicFonts }

val fonts: Fonts @Composable get() = LocalFonts.current
