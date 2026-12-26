package applet

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** One icon on a 24 by 24 grid, drawn as a line, or filled too when [solid]. The shape is parsed the first time it is drawn. */
class Glyph(private val data: String, val solid: Boolean = false, val line: Float = 1.8f) {
    val path: Path by lazy(LazyThreadSafetyMode.NONE) { PathParser().parsePathString(data).toPath() }
}

@Composable
fun Icon(glyph: Glyph, tint: Color, modifier: Modifier = Modifier, size: Dp = 24.dp, label: String? = null) {
    val named = if (label == null) modifier else modifier.semantics { contentDescription = label }
    Spacer(named.size(size).drawBehind {
        scale(this.size.width / 24f, this.size.height / 24f, Offset.Zero) {
            if (glyph.solid) drawPath(glyph.path, tint)
            drawPath(glyph.path, tint, style = Stroke(glyph.line, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    })
}

/** One family of round-ended lines, drawn for this applet. */
object Icons {
    private const val HOUSE = "M4 10.6 12 4l8 6.6V19a1.500 1.500 0 0 1-1.500 1.500H15v-5a3 3 0 0 0-6 0v5H5.500A1.500 1.500 0 0 1 4 19z"
    private const val HEART = "M12 20.200S4.400 15.700 3.300 10.900C2.500 7.300 4.700 4.500 7.700 4.500c1.800 0 3.300 1 4.300 2.700 1-1.700 2.500-2.700 4.300-2.700 3 0 5.200 2.800 4.400 6.400C19.600 15.700 12 20.200 12 20.200z"
    private const val BOOK = "M6.500 4h11A1.500 1.500 0 0 1 19 5.500V20l-7-5-7 5V5.500A1.500 1.500 0 0 1 6.500 4z"
    private const val REEL = "M7 4h10a3 3 0 0 1 3 3v10a3 3 0 0 1-3 3H7a3 3 0 0 1-3-3V7a3 3 0 0 1 3-3z"
    private const val PLANE = "M20.500 3.500 3.500 9.600l7 3.900 3.900 7z"
    private const val STAR = "m12 4 2.400 5 5.600.7-4.100 3.800 1.100 5.500-5-2.700L7 19l1.100-5.500L4 9.700 9.600 9z"
    private const val PERSON = "M12 4a4 4 0 1 0 0 8 4 4 0 0 0 0-8zM4.500 20.500a7.500 7.500 0 0 1 15 0"

    val Home = Glyph(HOUSE)
    val HomeFill = Glyph(HOUSE, true)
    val Search = Glyph("M11 4.500a6.500 6.500 0 1 0 0 13 6.500 6.500 0 0 0 0-13zM15.800 15.800 20 20")
    val SearchFill = Glyph("M11 4.500a6.500 6.500 0 1 0 0 13 6.500 6.500 0 0 0 0-13zM15.800 15.800 20 20", line = 2.8f)
    val Reels = Glyph("${REEL}M10.300 9v6l5-3z")
    val ReelsFill = Glyph("${REEL}M9.200 7.200v9.600l8-4.800z", true)
    val Plane = Glyph("${PLANE}M10.500 13.500l10-10")
    val PlaneFill = Glyph(PLANE, true)
    val Heart = Glyph(HEART)
    val HeartFill = Glyph(HEART, true)
    val Bookmark = Glyph(BOOK)
    val BookmarkFill = Glyph(BOOK, true)
    val Comment = Glyph("M12 4a8 8 0 0 0-6.900 12L4 20l4-1.100A8 8 0 1 0 12 4z")
    val Repost = Glyph("M4.500 11V9.500a3 3 0 0 1 3-3H18M15 3.500l3 3-3 3M19.500 13v1.500a3 3 0 0 1-3 3H6M9 14.500l-3 3 3 3")
    val Bell = Glyph("M12 4a6 6 0 0 0-6 6v4.500L4.500 17h15L18 14.500V10a6 6 0 0 0-6-6zM10 20h4")
    val Dots = Glyph("M5.500 12v.01M12 12v.01M18.500 12v.01", line = 3f)
    val Plus = Glyph("M12 5v14M5 12h14", line = 2f)
    val Create = Glyph("${REEL}M12 8.500v7M8.500 12h7")
    val Back = Glyph("M20 12H4.500M11 5.500 4.500 12l6.500 6.500", line = 2f)
    val Close = Glyph("M6 6l12 12M18 6 6 18", line = 2f)
    val Check = Glyph("M5 12.500l4.500 4.500L19 7.500", line = 2.2f)
    val Down = Glyph("M6 9.500l6 6 6-6", line = 2f)
    val Left = Glyph("M14.500 6l-6 6 6 6", line = 2f)
    val Right = Glyph("M9.500 6l6 6-6 6", line = 2f)
    val ArrowUp = Glyph("M12 19V5.500M6 11.500l6-6 6 6", line = 2.2f)
    val ArrowDown = Glyph("M12 5v13.500M6 12.500l6 6 6-6", line = 2.2f)
    val Play = Glyph("M8 5.500v13l10.500-6.500z", true)
    val Pause = Glyph("M8.500 6v12M15.500 6v12", line = 3.4f)
    val SoundOn = Glyph("M4 9.500v5h3.500L12 18.500v-13L7.500 9.500zM15.500 9a4.500 4.500 0 0 1 0 6M18 6.500a8 8 0 0 1 0 11")
    val SoundOff = Glyph("M4 9.500v5h3.500L12 18.500v-13L7.500 9.500zM16 9.500l5 5M21 9.500l-5 5")
    val Album = Glyph("M8.500 4H18a2 2 0 0 1 2 2v9.500M6 7.500h8.500a2 2 0 0 1 2 2V18a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V9.500a2 2 0 0 1 2-2z")
    val Grid = Glyph("M4.500 4.500h15v15h-15zM4.500 9.500h15M4.500 14.500h15M9.500 4.500v15M14.500 4.500v15")
    val Tag = Glyph("M5.500 5H10l2-2 2 2h4.500A1.500 1.500 0 0 1 20 6.500v12a1.500 1.500 0 0 1-1.500 1.500h-13A1.500 1.500 0 0 1 4 18.500v-12A1.500 1.500 0 0 1 5.500 5zM12 9a2.200 2.200 0 1 0 0 4.400A2.200 2.200 0 0 0 12 9zM7.800 17.500a4.300 4.300 0 0 1 8.400 0")
    val Person = Glyph(PERSON)
    val PersonFill = Glyph(PERSON, true)
    val PersonAdd = Glyph("M10 4a4 4 0 1 0 0 8 4 4 0 0 0 0-8zM3 20.500a7 7 0 0 1 14 0M19 7v6M16 10h6")
    val People = Glyph("M9 5a3.500 3.500 0 1 0 0 7 3.500 3.500 0 0 0 0-7zM2.500 19.500a6.500 6.500 0 0 1 13 0M15.500 5.200a3.500 3.500 0 0 1 0 6.600M18 14.200a6.500 6.500 0 0 1 3.500 5.300")
    val Star = Glyph(STAR)
    val StarFill = Glyph(STAR, true)
    val Settings = Glyph("M4 7h9M17 7h3M15 4.800a2.200 2.200 0 1 0 0 4.400 2.200 2.200 0 0 0 0-4.400zM4 17h3M11 17h9M9 14.800a2.200 2.200 0 1 0 0 4.400 2.200 2.200 0 0 0 0-4.400z")
    val Lock = Glyph("M6.500 11h11A1.500 1.500 0 0 1 19 12.500v6a1.500 1.500 0 0 1-1.500 1.500h-11A1.500 1.500 0 0 1 5 18.500v-6A1.500 1.500 0 0 1 6.500 11zM8 11V8a4 4 0 0 1 8 0v3")
    val Link = Glyph("M10 14.500a4 4 0 0 0 5.700 0l3-3a4 4 0 0 0-5.700-5.700l-1 1M14 9.500a4 4 0 0 0-5.700 0l-3 3A4 4 0 0 0 11 18.200l1-1")
    val Pin = Glyph("M9 4h6l-.7 6 3.200 3.500h-11L9.700 10zM12 13.500V20")
    val Edit = Glyph("M5 19l.8-4L16 4.800a1.500 1.500 0 0 1 2.100 0l1.100 1.100a1.500 1.500 0 0 1 0 2.100L9 18.200z")
    val Trash = Glyph("M4.500 7h15M9.500 7V4.500h5V7M6.500 7l.8 11.600a1.500 1.500 0 0 0 1.500 1.400h6.400a1.500 1.500 0 0 0 1.500-1.400L17.500 7M10 11v5M14 11v5")
    val Reload = Glyph("M19.500 12a7.500 7.500 0 1 1-2.300-5.400M19.500 3.500v4h-4")
    val Location = Glyph("M12 20.500s-6.500-5.500-6.500-10.300a6.500 6.500 0 0 1 13 0c0 4.800-6.500 10.300-6.500 10.300zM12 7.800a2.400 2.400 0 1 0 0 4.800 2.400 2.400 0 0 0 0-4.800z")
    val Music = Glyph("M9 17.500V6l10-2v11.500M6.500 15a2.500 2.500 0 1 0 0 5 2.500 2.500 0 0 0 0-5zM16.500 13a2.500 2.500 0 1 0 0 5 2.500 2.500 0 0 0 0-5z")
    val Globe = Glyph("M12 4a8 8 0 1 0 0 16 8 8 0 0 0 0-16zM4 12h16M12 4c5 5 5 11 0 16M12 4c-5 5-5 11 0 16")
    val Info = Glyph("M12 4a8 8 0 1 0 0 16 8 8 0 0 0 0-16zM12 11v5M12 8v.01")
    val Flag = Glyph("M5.500 20.500V4.500h12l-2.500 4 2.500 4h-12")
    val Block = Glyph("M12 4a8 8 0 1 0 0 16 8 8 0 0 0 0-16zM6.500 6.500l11 11")
    val Mute = Glyph("M12 4a6 6 0 0 0-6 6v4.500L4.500 17h15L18 14.500V10a6 6 0 0 0-6-6zM10 20h4M4 4l16 16")
    val Eye = Glyph("M3 12s3.300-6 9-6 9 6 9 6-3.300 6-9 6-9-6-9-6zM12 9.500a2.500 2.500 0 1 0 0 5 2.500 2.500 0 0 0 0-5z")
    val EyeOff = Glyph("M3 12s3.300-6 9-6 9 6 9 6-3.300 6-9 6-9-6-9-6zM4.500 4.500l15 15")
    val Photo = Glyph("M6 4.500h12A1.500 1.500 0 0 1 19.500 6v12a1.500 1.500 0 0 1-1.500 1.500H6A1.500 1.500 0 0 1 4.500 18V6A1.500 1.500 0 0 1 6 4.500zM4.500 16l4.500-4.500 8 8M15.500 9v.01")
    val Smile = Glyph("M12 4a8 8 0 1 0 0 16 8 8 0 0 0 0-16zM9 10v.01M15 10v.01M8.500 14a4.200 4.200 0 0 0 7 0")
    val Mic = Glyph("M12 4a2.500 2.500 0 0 0-2.500 2.500v5a2.500 2.500 0 0 0 5 0v-5A2.500 2.500 0 0 0 12 4zM6.500 11.500a5.500 5.500 0 0 0 11 0M12 17v3")
    val Reply = Glyph("M9 6 4 11l5 5M4 11h9a6.500 6.500 0 0 1 6.500 6.500V19")
    val Clock = Glyph("M12 4a8 8 0 1 0 0 16 8 8 0 0 0 0-16zM12 8v4.500l3 1.800")
    val Moon = Glyph("M20 14.500A8.300 8.300 0 1 1 9.500 4a6.800 6.800 0 0 0 10.500 10.500z")
    val Share = Glyph("M12 15V4M8 7.500 12 3.800l4 3.700M7.500 11H6a1.500 1.500 0 0 0-1.500 1.500V18A1.500 1.500 0 0 0 6 19.500h12a1.500 1.500 0 0 0 1.500-1.500v-5.500A1.500 1.500 0 0 0 18 11h-1.500")
    val Copy = Glyph("M9.500 8.500H18a1.500 1.500 0 0 1 1.500 1.500v8.500A1.500 1.500 0 0 1 18 20H9.500A1.500 1.500 0 0 1 8 18.500V10a1.500 1.500 0 0 1 1.500-1.500zM15.500 8.500v-3A1.500 1.500 0 0 0 14 4H6a1.500 1.500 0 0 0-1.500 1.500V14A1.500 1.500 0 0 0 6 15.500h2")
    val Crop = Glyph("M7 3.500V17h13.500M3.500 7H17v13.500")
    val Turn = Glyph("M19.500 12a7.500 7.500 0 1 1-2.300-5.400M19.500 3.500v4h-4")
    val Cut = Glyph("M7 5.500a2.200 2.200 0 1 0 0 4.400 2.200 2.200 0 0 0 0-4.400zM7 14.100a2.200 2.200 0 1 0 0 4.400 2.200 2.200 0 0 0 0-4.400zM9 9l10.500 7.500M9 15l10.500-7.500")
    val Filters = Glyph("M12 4a4.500 4.500 0 1 0 0 9 4.500 4.500 0 0 0 0-9zM8.500 10.500a4.500 4.500 0 1 0 0 9 4.500 4.500 0 0 0 0-9zM15.500 10.500a4.500 4.500 0 1 0 0 9 4.500 4.500 0 0 0 0-9z")
    val Shield = Glyph("M12 3.500 19 6v5.500c0 4.500-3 7.500-7 9-4-1.500-7-4.500-7-9V6zM9 12l2.200 2.200L15.200 10")
    /** The check beside a verified name. The hole is cut by drawing it the other way round. */
    val Seal = Glyph("M12 2.500l2.500 1.900 3.100-.2.800 3 2.600 1.700-1.100 2.900 1.100 2.900-2.600 1.700-.8 3-3.100-.2L12 21.100l-2.500-1.900-3.100.2-.8-3L3 14.700l1.100-2.900L3 8.900l2.600-1.700.8-3 3.100.2z", true, .6f)
}
