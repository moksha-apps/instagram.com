package applet

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The dots of a QR code for a short address, at error level M. It covers sizes 1 to 4, which hold up to 62 characters.
 * That is room for any profile address.
 */
internal class QrDots(text: String) {
    private class Shape(val data: Int, val check: Int, val blocks: Int)

    private val bytes = text.encodeToByteArray()
    private val version = SHAPES.indexOfFirst { bytes.size <= it.data - 2 }.also { require(it >= 0) { "Too long for a code" } }
    val side = 21 + version * 4
    private val dark = Array(side) { BooleanArray(side) }
    private val fixed = Array(side) { BooleanArray(side) }

    operator fun get(x: Int, y: Int) = dark[y][x]

    init {
        frame()
        fill(words())
        val masks = 0..7
        val best = masks.minBy { mask -> turn(mask); format(mask); penalty().also { turn(mask) } }
        turn(best)
        format(best)
    }

    private fun set(x: Int, y: Int, on: Boolean) { dark[y][x] = on; fixed[y][x] = true }

    /** The parts every code of this size has: three corners, the dotted lines between them and one small square. */
    private fun frame() {
        for (at in 0 until side) { set(at, 6, at % 2 == 0); set(6, at, at % 2 == 0) }
        for ((cx, cy) in listOf(3 to 3, side - 4 to 3, 3 to side - 4)) for (dy in -4..4) for (dx in -4..4) {
            val x = cx + dx; val y = cy + dy
            if (x in 0 until side && y in 0 until side) maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)).let { set(x, y, it != 2 && it != 4) }
        }
        if (version > 0) for (dy in -2..2) for (dx in -2..2) set(side - 7 + dx, side - 7 + dy, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1)
        format(0)
    }

    /** Says the error level and which [mask] is used, twice. */
    private fun format(mask: Int) {
        // Level M is 00.
        var rest = mask
        repeat(10) { rest = (rest shl 1) xor ((rest ushr 9) * 0x537) }
        val bits = ((mask shl 10) or rest) xor 0x5412
        fun bit(at: Int) = (bits ushr at) and 1 != 0
        for (at in 0..5) set(8, at, bit(at))
        set(8, 7, bit(6)); set(8, 8, bit(7)); set(7, 8, bit(8))
        for (at in 9..14) set(14 - at, 8, bit(at))
        for (at in 0..7) set(side - 1 - at, 8, bit(at))
        for (at in 8..14) set(8, side - 15 + at, bit(at))
        set(8, side - 8, true)
    }

    /** The text with its length, padding and check words, in the order they are drawn. */
    private fun words(): IntArray {
        val shape = SHAPES[version]
        val bits = StringBuilder()
        fun put(value: Int, size: Int) { for (at in size - 1 downTo 0) bits.append(if ((value ushr at) and 1 == 1) '1' else '0') }
        put(4, 4)
        put(bytes.size, 8)
        for (byte in bytes) put(byte.toInt() and 0xff, 8)
        repeat(minOf(4, shape.data * 8 - bits.length)) { bits.append('0') }
        while (bits.length % 8 != 0) bits.append('0')
        val data = bits.chunked(8).map { it.toInt(2) }.toMutableList()
        var pad = 0xec
        while (data.size < shape.data) { data += pad; pad = pad xor 0xec xor 0x11 }
        val parts = data.chunked(shape.data / shape.blocks)
        val checks = parts.map { check(it, shape.check) }
        return (parts.first().indices.flatMap { at -> parts.map { it[at] } } + checks.first().indices.flatMap { at -> checks.map { it[at] } }).toIntArray()
    }

    private fun times(a: Int, b: Int): Int {
        var out = 0
        for (at in 7 downTo 0) { out = (out shl 1) xor ((out ushr 7) * 0x11d); if ((b ushr at) and 1 == 1) out = out xor a }
        return out
    }

    private fun check(data: List<Int>, count: Int): IntArray {
        val divisor = IntArray(count).apply { this[count - 1] = 1 }
        var root = 1
        repeat(count) {
            for (at in divisor.indices) { divisor[at] = times(divisor[at], root); if (at + 1 < count) divisor[at] = divisor[at] xor divisor[at + 1] }
            root = times(root, 2)
        }
        val rest = IntArray(count)
        for (word in data) {
            val lead = word xor rest[0]
            rest.copyInto(rest, 0, 1); rest[count - 1] = 0
            for (at in rest.indices) rest[at] = rest[at] xor times(divisor[at], lead)
        }
        return rest
    }

    /** Lays the words out in pairs of columns, up and down from the right. */
    private fun fill(words: IntArray) {
        var at = 0
        var right = side - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (step in 0 until side) for (x in intArrayOf(right, right - 1)) {
                val up = (right + 1) and 2 == 0
                val y = if (up) side - 1 - step else step
                if (!fixed[y][x] && at < words.size * 8) { dark[y][x] = (words[at ushr 3] ushr (7 - (at and 7))) and 1 == 1; at++ }
            }
            right -= 2
        }
    }

    /** Flips the dots of one pattern. A second time puts them back. */
    private fun turn(mask: Int) {
        for (y in 0 until side) for (x in 0 until side) if (!fixed[y][x] && when (mask) {
                0 -> (x + y) % 2 == 0
                1 -> y % 2 == 0
                2 -> x % 3 == 0
                3 -> (x + y) % 3 == 0
                4 -> (x / 3 + y / 2) % 2 == 0
                5 -> x * y % 2 + x * y % 3 == 0
                6 -> (x * y % 2 + x * y % 3) % 2 == 0
                else -> ((x + y) % 2 + x * y % 3) % 2 == 0
            }) dark[y][x] = !dark[y][x]
    }

    /** How hard the code is to read: long runs, full squares and too much of one shade. */
    private fun penalty(): Int {
        var sum = 0
        fun runs(at: (Int, Int) -> Boolean) {
            for (line in 0 until side) {
                var run = 1
                for (spot in 1..side) if (spot < side && at(line, spot) == at(line, spot - 1)) run++ else { if (run >= 5) sum += run - 2; run = 1 }
            }
        }
        runs { line, spot -> dark[line][spot] }
        runs { line, spot -> dark[spot][line] }
        for (y in 1 until side) for (x in 1 until side) if (dark[y][x] == dark[y][x - 1] && dark[y][x] == dark[y - 1][x] && dark[y][x] == dark[y - 1][x - 1]) sum += 3
        val share = dark.sumOf { row -> row.count { it } } * 100 / (side * side)
        return sum + kotlin.math.abs(share - 50) / 5 * 10
    }

    private companion object {
        val SHAPES = listOf(Shape(16, 10, 1), Shape(28, 16, 1), Shape(44, 26, 1), Shape(64, 18, 2))
    }
}

/** The reader's code, or someone else's: another phone's camera opens the profile from it. */
@Stable
class CodeScreen(private val who: Author, private val own: Boolean) : Screen {
    override val key = "code:${who.id}"
    override val place = null
    override val bare = true
    override val rises = true
    private val profile = Site.profile(who.handle)

    @Composable
    override fun Draw(app: App, live: Live) = Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        TopBar(app, if (own) "Your code" else "QR code", close = true) { Tap(Icons.Share, "Share") { app.send(profile) } }
        val dots = remember { QrDots(Site.address(profile)) }
        val ink = MokshaLight.action
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 40.dp, vertical = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 340.dp).fillMaxWidth().clip(RoundedCornerShape(4.dp)).background(MokshaLight.card).border(1.dp, colors.edge, RoundedCornerShape(4.dp)).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.fillMaxWidth().aspectRatio(1f).semantics { contentDescription = "QR code for ${who.handle}" }.drawBehind {
                    val step = size.width / dots.side
                    for (y in 0 until dots.side) {
                        var from = -1
                        // One bar for each run of dots, so no hairline shows between them.
                        for (x in 0..dots.side) if (x < dots.side && dots[x, y]) { if (from < 0) from = x } else if (from >= 0) {
                            drawRect(ink, Offset(from * step, y * step), Size((x - from) * step, step + .5f)); from = -1
                        }
                    }
                })
                Label(who.handle, Modifier.padding(top = 16.dp), 18, MokshaLight.strong, FontWeight.Bold, 1)
            }
            Column(Modifier.widthIn(max = 340.dp).padding(top = 18.dp), Arrangement.spacedBy(8.dp)) {
                Button("Copy profile link", kind = Kind.LINE, glyph = Icons.Link, wide = true) { app.copy(Site.address(profile), "Link copied") }
                if (Build.VERSION.SDK_INT >= 29) Button("Save picture", kind = Kind.LINE, glyph = Icons.Download, wide = true) { save(app, dots) }
                if (own) Button("Scan a code", glyph = Icons.Qr, wide = true) { scan(app) }
            }
        }
    }

    /** The applet has no use of the camera, and the phone's own camera reads these codes. */
    private fun scan(app: App) = app.ask("Scan with your camera", "Your phone’s camera reads Instagram codes and opens the profile. Point it at the code and tap the link that shows.", "Open camera", danger = false) {
        try { app.context.startActivity(android.content.Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: android.content.ActivityNotFoundException) { app.tell("No camera app found") }
    }

    private fun save(app: App, dots: QrDots) {
        if (Build.VERSION.SDK_INT < 29) return
        app.scope.launch {
            val done = withContext(Dispatchers.IO) {
                val files = app.context.contentResolver
                val about = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "${who.handle}-code.png")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val file = try { files.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), about) } catch (_: Exception) { null } ?: return@withContext false
                try {
                    val written = files.openOutputStream(file)?.use { picture(dots).compress(Bitmap.CompressFormat.PNG, 100, it) } == true
                    if (written) files.update(file, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null) else files.delete(file, null, null)
                    written
                } catch (_: Exception) { files.delete(file, null, null); false }
            }
            app.tell(if (done) "Saved to your photos" else "Couldn’t save the picture", glyph = Icons.Check.takeIf { done })
        }
    }

    /** The code with the empty edge a camera needs around it. */
    private fun picture(dots: QrDots): Bitmap {
        val step = 24f
        val edge = 4
        val size = ((dots.side + edge * 2) * step).toInt()
        val image = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image).apply { drawColor(android.graphics.Color.WHITE) }
        val paint = Paint().apply { color = MokshaLight.action.argb() }
        for (y in 0 until dots.side) for (x in 0 until dots.side) if (dots[x, y]) canvas.drawRect((x + edge) * step, (y + edge) * step, (x + edge + 1) * step, (y + edge + 1) * step, paint)
        return image
    }
}
