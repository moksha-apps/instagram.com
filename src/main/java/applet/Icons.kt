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
class Glyph(val data: String, val solid: Boolean = false, val line: Float = 1.8f, val tone: Float = 0f) {
    val path: Path by lazy(LazyThreadSafetyMode.NONE) { PathParser().parsePathString(data).toPath() }
}

@Composable
fun Icon(glyph: Glyph, tint: Color, modifier: Modifier = Modifier, size: Dp = 24.dp, label: String? = null) {
    val named = if (label == null) modifier else modifier.semantics { contentDescription = label }
    Spacer(named.size(size).drawBehind {
        scale(this.size.width / 24f, this.size.height / 24f, Offset.Zero) {
            if (glyph.solid) drawPath(glyph.path, tint) else if (glyph.tone > 0f) drawPath(glyph.path, tint, glyph.tone)
            drawPath(glyph.path, tint, style = Stroke(glyph.line, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    })
}

/** One family of round-ended lines on the same grid. */
object Icons {
    val Home = Glyph("M4 11l8-7 8 7v8.500a1 1 0 0 1-1 1h-4.500V14h-5v6.500H5a1 1 0 0 1-1-1z")
    val HomeFill = Glyph(Home.data, tone = .14f)
    val Search = Glyph("M4.5 11a6.5 6.5 0 1 0 13 0a6.5 6.5 0 1 0 -13 0M20 20l-4.2-4.2")
    val SearchFill = Glyph(Search.data, tone = .14f)
    val Reels = Glyph("M4 5h16v14H4zM4 9.500h16M9 5l2 4.500M14.500 5l2 4.500M10.500 12v4.500l4-2.250z")
    val ReelsFill = Glyph(Reels.data, tone = .14f)
    val Plane = Glyph("M4 12 20 4.500 15 20l-3.500-6.500zM11.500 13.500 20 4.500")
    val Heart = Glyph("M12 19.500C6 15.500 4 12.500 4 9.300A4.200 4.200 0 0 1 12 7.500a4.200 4.200 0 0 1 8 1.800c0 3.200-2 6.200-8 10.200z")
    val HeartFill = Glyph(Heart.data, true)
    val Like = Glyph("M8 11l3.500-7c1.600 0 2.500 1 2.200 2.600L13 10h5.500a1.500 1.500 0 0 1 1.500 1.800l-1.300 6.500a1.500 1.500 0 0 1-1.500 1.200H8M4 11h4v8.500H4z")
    val Bookmark = Glyph("M6.500 4.500h11V20L12 16l-5.500 4z")
    val BookmarkFill = Glyph(Bookmark.data, true)
    val Comment = Glyph("M4 5h16v11.500h-8L7.500 20v-3.500H4z")
    val Repost = Glyph("M5 11V8.500A1.500 1.500 0 0 1 6.500 7H18M15 4l3 3-3 3M19 13v2.500a1.500 1.500 0 0 1-1.500 1.500H6M9 20l-3-3 3-3")
    val Bell = Glyph("M6 16.500V11a6 6 0 0 1 12 0v5.500l1.500 1.500h-15zM10 20.500h4")
    val BellOff = Glyph("M6 16.500V11c0-1.300.400-2.400 1-3.400M9.500 5.500A6 6 0 0 1 18 11v4M4.500 18H17M10 20.500h4M4 4l16 16")
    val Dots = Glyph("M11.4 5.5a0.6 0.6 0 1 0 1.2 0a0.6 0.6 0 1 0 -1.2 0M11.4 12a0.6 0.6 0 1 0 1.2 0a0.6 0.6 0 1 0 -1.2 0M11.4 18.5a0.6 0.6 0 1 0 1.2 0a0.6 0.6 0 1 0 -1.2 0", true)
    val More = Glyph("M11.4 5.5a0.6 0.6 0 1 0 1.2 0a0.6 0.6 0 1 0 -1.2 0M11.4 12a0.6 0.6 0 1 0 1.2 0a0.6 0.6 0 1 0 -1.2 0M11.4 18.5a0.6 0.6 0 1 0 1.2 0a0.6 0.6 0 1 0 -1.2 0", true)
    val Plus = Glyph("M12 5v14M5 12h14")
    val Back = Glyph("M19 12H5M11 6l-6 6 6 6")
    val Close = Glyph("M6 6l12 12M18 6 6 18")
    val Check = Glyph("m5 12.500 4.500 4.500L19 7.500")
    val Down = Glyph("m6 9 6 6 6-6")
    val Up = Glyph("m6 15 6-6 6 6")
    val Left = Glyph("m15 6-6 6 6 6")
    val Right = Glyph("m9 6 6 6-6 6")
    val ArrowUp = Glyph("M12 19.500V5M6 11l6-6 6 6")
    val ArrowDown = Glyph("M12 4.500V19M6 13l6 6 6-6")
    val Play = Glyph("M8 5.500v13l11-6.500z", true)
    val Pause = Glyph("M8.500 5.500v13M15.500 5.500v13")
    val SoundOn = Glyph("M4 10v4h3.500L12 18V6L7.500 10zM15 9.500a4 4 0 0 1 0 5M17.500 7a7.500 7.500 0 0 1 0 10")
    val SoundOff = Glyph("M4 10v4h3.500L12 18V6L7.500 10zM15.500 10l4 4M19.500 10l-4 4")
    val Folder = Glyph("M3.500 7.500A1.500 1.500 0 0 1 5 6h4l2 2h8a1.500 1.500 0 0 1 1.500 1.500v8A1.500 1.500 0 0 1 19 19H5a1.500 1.500 0 0 1-1.500-1.500z")
    val Grid = Glyph("M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z")
    val Tag = Glyph("M4 4.500h7.500L20 13l-7 7-8.500-8.500zM8 8h.010")
    val Person = Glyph("M8.2 8a3.8 3.8 0 1 0 7.6 0a3.8 3.8 0 1 0 -7.6 0M4.500 20c.700-4 3.500-6 7.500-6s6.800 2 7.500 6")
    val PersonFill = Glyph(Person.data, true)
    val PersonAdd = Glyph("M6.4 8a3.6 3.6 0 1 0 7.2 0a3.6 3.6 0 1 0 -7.2 0M3.500 19.500c.600-3.800 3-5.500 6.500-5.500 1.500 0 2.800.300 3.900 1M18 14v6M15 17h6")
    val PersonOff = Glyph("M6.4 8a3.6 3.6 0 1 0 7.2 0a3.6 3.6 0 1 0 -7.2 0M3.500 19.500c.600-3.800 3-5.500 6.500-5.500 1.500 0 2.800.300 3.900 1M16 15l4 4M20 15l-4 4")
    val People = Glyph("M5.7 8.5a3.3 3.3 0 1 0 6.6 0a3.3 3.3 0 1 0 -6.6 0M3 19.500c.500-3.700 2.700-5.500 6-5.500s5.500 1.800 6 5.500M15.500 5.500a3.300 3.300 0 0 1 0 6M17.500 14.300c2 .700 3.200 2.500 3.500 5.200")
    val Star = Glyph("m12 3.800 2.500 5.100 5.600.800-4 4 .900 5.600-5-2.700-5 2.700.900-5.600-4-4 5.600-.800z")
    val StarFill = Glyph(Star.data, true)
    val Settings = Glyph("M9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0M12 3.500v3M12 17.500v3M3.500 12h3M17.500 12h3M6 6l2.100 2.100M15.900 15.900 18 18M6 18l2.100-2.100M15.900 8.100 18 6")
    val Sliders = Glyph("M4 7h9M17 7h3M4 17h3M11 17h9M13 7a2 2 0 1 0 4 0a2 2 0 1 0 -4 0M7 17a2 2 0 1 0 4 0a2 2 0 1 0 -4 0")
    val Sort = Glyph("M7 5v14M4 16l3 3 3-3M13 7h7M13 12h5M13 17h3")
    val Filters = Glyph("M4 7h16M7 12h10M10 17h4")
    val Lock = Glyph("M6 11h12v9H6zM8.500 11V8a3.500 3.500 0 0 1 7 0v3")
    val Unlock = Glyph("M6 11h12v9H6zM8.500 11V8a3.500 3.500 0 0 1 6.800-1.200")
    val Link = Glyph("M10 14a4 4 0 0 0 5.700 0l3-3A4 4 0 0 0 13 5.300l-1 1M14 10a4 4 0 0 0-5.700 0l-3 3A4 4 0 0 0 11 18.700l1-1")
    val Pin = Glyph("M9 4h6l-1 6 3 3H7l3-3zM12 13v7")
    val Edit = Glyph("M4 20l1-4L16.500 4.500l3 3L8 19zM14 7l3 3")
    val Compose = Glyph("M12 5H4.500v14.500H19V12M18.500 3.500l2 2L13 13l-3 1 1-3z")
    val Trash = Glyph("M5 7h14M9.500 7V4.500h5V7M7 7l.800 13h8.400L17 7M10.500 10.500v6M13.500 10.500v6")
    val Reload = Glyph("M19 9a7.500 7.500 0 1 0 .500 5M19.500 4.500V9H15")
    val Location = Glyph("M12 20.500c-4-4.500-6-7.500-6-10a6 6 0 0 1 12 0c0 2.500-2 5.500-6 10zM9.8 10.5a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0")
    val Music = Glyph("M5 17a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0M14 15a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0M10 17V6l9-2v11")
    val Globe = Glyph("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M4 12h16M12 4c-5 5-5 11 0 16M12 4c5 5 5 11 0 16")
    val Info = Glyph("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M12 11v5M12 8v.010")
    val Help = Glyph("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M9.700 9.700a2.300 2.300 0 1 1 3.300 2.200c-.700.400-1 .800-1 1.600M12 16v.010")
    val Warn = Glyph("M12 4.500 21 19.500H3zM12 10v4.500M12 17v.010")
    val Flag = Glyph("M6 21V4.500h11l-2 4 2 4H6")
    val Block = Glyph("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M6.500 6.500l11 11")
    val Eye = Glyph("M3 12c2.500-4.500 5.500-6.500 9-6.500s6.500 2 9 6.500c-2.500 4.500-5.500 6.500-9 6.500S5.500 16.500 3 12zM9.4 12a2.6 2.6 0 1 0 5.2 0a2.6 2.6 0 1 0 -5.2 0")
    val EyeOff = Glyph("M9.500 5.900A9 9 0 0 1 12 5.500c3.500 0 6.500 2 9 6.500a17 17 0 0 1-2.600 3.500M6 7.500A16 16 0 0 0 3 12c2.500 4.500 5.500 6.500 9 6.500 1.500 0 2.900-.400 4.200-1.100M4 4l16 16")
    val Photo = Glyph("M4 5h16v14H4zM4 16l5-5 4 4 2-2 5 4M14.3 9a1.2 1.2 0 1 0 2.4 0a1.2 1.2 0 1 0 -2.4 0")
    val Camera = Glyph("M4 8h3.500L9 5.500h6L16.500 8H20v11H4zM8.7 13a3.3 3.3 0 1 0 6.6 0a3.3 3.3 0 1 0 -6.6 0")
    val Video = Glyph("M4 6.500h11v11H4zM15 11l5-3v8l-5-3z")
    val Smile = Glyph("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M8.500 14a4 4 0 0 0 7 0M9 9.500v.010M15 9.500v.010")
    val Mic = Glyph("M12 4a2.500 2.500 0 0 1 2.500 2.500v5a2.500 2.500 0 0 1-5 0v-5A2.500 2.500 0 0 1 12 4zM6.500 11.500a5.500 5.500 0 0 0 11 0M12 17v3.500")
    val Reply = Glyph("M10 7 4.500 12l5.500 5v-3.200c5 0 7.500 1.200 9.500 4.200 0-6-3.500-9-9.500-9z")
    val Forward = Glyph("M14 7l5.500 5-5.500 5v-3.200c-5 0-7.500 1.200-9.500 4.200 0-6 3.500-9 9.500-9z")
    val Clock = Glyph("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M12 7.500V12l3 2")
    val Moon = Glyph("M19.500 14A8 8 0 0 1 10 4.500a8 8 0 1 0 9.500 9.500z")
    val Share = Glyph("M12 15V4M8 8l4-4 4 4M5 12v6.500A1.500 1.500 0 0 0 6.500 20h11a1.500 1.500 0 0 0 1.500-1.500V12")
    val Copy = Glyph("M9.5 8h9A1.5 1.5 0 0 1 20 9.500v9a1.5 1.5 0 0 1-1.500 1.500h-9A1.5 1.5 0 0 1 8 18.500v-9A1.5 1.5 0 0 1 9.500 8zM16 8V5.500A1.500 1.500 0 0 0 14.500 4h-9A1.500 1.500 0 0 0 4 5.500v9A1.500 1.500 0 0 0 5.500 16H8")
    val Crop = Glyph("M7 3v14h14M3 7h14v14")
    val Shield = Glyph("M12 3.500l7 2.500v5.500c0 4.500-3 7.500-7 9-4-1.500-7-4.500-7-9V6z")
    val Menu = Glyph("M4 7h16M4 12h16M4 17h16")
    val Archive = Glyph("M4 5h16v4H4zM5.500 9v10.500h13V9M10 13h4")
    val Calendar = Glyph("M4 6h16v14H4zM4 10.500h16M8.500 3.500V8M15.500 3.500V8")
    val Code = Glyph("M9 7l-5 5 5 5M15 7l5 5-5 5")
    val Open = Glyph("M13 4h7v7M20 4l-9 9M18 14v6H4V6h6")
    val Qr = Glyph("M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h2.500v2.500H14zM18 18h2v2h-2zM18 14h2M14 20h1")
    val Speed = Glyph("M4 16a8 8 0 1 1 16 0M12 16l4-5")
    val Captions = Glyph("M4 6h16v12H4zM10.500 10.500a2 2 0 1 0 0 3M17 10.500a2 2 0 1 0 0 3")
    val Full = Glyph("M4 9V4h5M15 4h5v5M20 15v5h-5M9 20H4v-5")
    val Download = Glyph("M12 4v11M8 11l4 4 4-4M5 19.500h14")
    val Hash = Glyph("M9 4 7 20M17 4l-2 16M4.500 9H20M4 15h15.500")
    val At = Glyph("M8.6 12a3.4 3.4 0 1 0 6.8 0a3.4 3.4 0 1 0 -6.8 0M15.400 8.600V13a2.200 2.200 0 0 0 4.600 0v-1a8 8 0 1 0-3.500 6.600")
    val Poll = Glyph("M5 5v14M5 7.500h9v3H5zM5 13.500h14v3H5z")
    val Gif = Glyph("M4 6h16v12H4zM10 10.500a2 2 0 1 0 0 3v-1.500H9M13 10v4M16 14v-4h2M16 12h1.500")
    val Phone = Glyph("M5 4.500h4l1.500 4L8.500 10a11 11 0 0 0 5.500 5.500l1.500-2 4 1.500v4c-8 1.500-16-6.500-14.500-14.500z")
    val Mobile = Glyph("M7 3h10v18H7zM10.500 18h3")
    val Chat = Glyph("M4 5h12v9H9l-3 3v-3H4zM18.500 9H20v9h-2v2.500L15 18h-4.500")
    val ChatFill = Glyph(Chat.data, tone = .14f)
    val Spark = Glyph("M12 4l1.800 6.200L20 12l-6.200 1.800L12 20l-1.800-6.200L4 12l6.200-1.800z")
    val Translate = Glyph("M4 6h9M8.500 4v2M11 6c-.800 4-3.500 7-6.500 8.500M6 9c1 2.500 3 4.500 5.500 5.500M12 20l4-10 4 10M13.500 17h5")
    val Key = Glyph("M4.5 15a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0 -7 0M10.500 12.500 19 4M15 8l3 3")
    val Logout = Glyph("M14 5H5v14h9M10 12h10M17 9l3 3-3 3")
    val Swap = Glyph("M4 9h14M15 5.500 18.500 9 15 12.500M20 16H6M9 12.500 5.500 16 9 19.500")
    val Drag = Glyph("M5 9.500h14M5 14.500h14")
    val Offline = Glyph("M4 4l16 16M7.500 12.500a6.500 6.500 0 0 1 3-1.700M4.500 9.500a11 11 0 0 1 3.800-2.300M12 7a11 11 0 0 1 7.500 2.500M15.500 11.800l1 .700M12 17.500v.010")
    val Stats = Glyph("M5 19.500V12M10 19.500V7M15 19.500v-5M20 19.500V4.500")
    val Palette = Glyph("M12 4a8 8 0 1 0 0 16c1.500 0 1.500-1.500 1-2.500s0-2 1.500-2H17a3 3 0 0 0 3-3C20 7.500 16.500 4 12 4zM8 11v.010M11 8v.010M15 8.500v.010")
    val Access = Glyph("M10.6 5a1.4 1.4 0 1 0 2.8 0a1.4 1.4 0 1 0 -2.8 0M5 9l7 1 7-1M12 10v4l-3 6M12 14l3 6")
    val Text = Glyph("M5 6h14M12 6v13M9 19h6")
    val Sticker = Glyph("M5 4.500h14v9L13.500 19H5zM19 13.500h-5.500V19")
    val Wand = Glyph("M5 19 15 9M17 7l2-2M14 4v2.500M20 10h-2.500M19 14v2M10 4v2")
    val Data = Glyph("M8 4v16M5 7l3-3 3 3M16 20V4M13 17l3 3 3-3")
    val Mail = Glyph("M4 6.500h16v11.500H4zM4 7l8 6 8-6")
    val Draft = Glyph("M6 3.500h8l4 4v13H6zM14 3.500v4h4M9 12h6M9 15.500h4")
    val Quote = Glyph("M5 7h5v5c0 2.500-1.500 4-4 5M14 7h5v5c0 2.500-1.500 4-4 5")
    val Hand = Glyph("M8 12V6.500a1.500 1.500 0 0 1 3 0V11V5a1.500 1.500 0 0 1 3 0v6V6.500a1.500 1.500 0 0 1 3 0V14c0 4-2 6.500-5.500 6.500-3 0-4.500-1.500-6.500-5.500l-1-2c.800-1 2-.800 3 .500z")
    val List = Glyph("M8.500 6H20M8.500 12H20M8.500 18H20M4 6h.010M4 12h.010M4 18h.010")
    val Wallet = Glyph("M4 7h15v12H4zM4 7l11-3v3M15 12h4v3h-4z")
    val Cart = Glyph("M3.500 5H6l2 10h9.500L20 8H7M7.8 18.5a1.2 1.2 0 1 0 2.4 0a1.2 1.2 0 1 0 -2.4 0M15.3 18.5a1.2 1.2 0 1 0 2.4 0a1.2 1.2 0 1 0 -2.4 0")
    val Explore = Glyph("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M15 9l-1.700 4.300L9 15l1.700-4.300z")
    val Robot = Glyph("M5 9h14v10H5zM12 9V5M9 13v1M15 13v1M10 16.500h4")
    val Inbox = Glyph("M4 13l2.500-8h11L20 13v5.500a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1zM4 13h4.500a3.500 3.500 0 0 0 7 0H20")
    val Minus = Glyph("M5 12h14")
    val Disc = Glyph("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M9.8 12a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0 -4.4 0")
    val Album = Glyph("M8.500 4H18a2 2 0 0 1 2 2v9.500M6 7.500h8.500a2 2 0 0 1 2 2V18a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V9.500a2 2 0 0 1 2-2z")
    val Turn = Glyph("M19.500 12a7.500 7.500 0 1 1-2.300-5.400M19.500 3.500v4h-4")
    val Cut = Glyph("M7 5.500a2.200 2.200 0 1 0 0 4.400 2.200 2.200 0 0 0 0-4.400zM7 14.100a2.200 2.200 0 1 0 0 4.400 2.200 2.200 0 0 0 0-4.400zM9 9l10.500 7.500M9 15l10.500-7.500")
    val Seal = Glyph("M12 2.500l2.500 1.900 3.100-.2.800 3 2.600 1.700-1.100 2.900 1.100 2.900-2.600 1.700-.8 3-3.100-.2L12 21.100l-2.500-1.900-3.100.2-.8-3L3 14.700l1.100-2.900L3 8.900l2.600-1.700.8-3 3.100.2z", true, .6f)
    /** The outline with the pale filling of a chosen tab. */
    val PersonTab = Glyph(Person.data, tone = .14f)
    val Create = Plus
    val Mute = BellOff
}
