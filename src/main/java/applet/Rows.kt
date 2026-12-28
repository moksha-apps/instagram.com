package applet

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Rows, choices and the small controls inside them.

/** One line of a menu or of the settings: an icon, words, and what stands at its end. */
@Composable
fun Line(label: String, modifier: Modifier = Modifier, note: String = "", glyph: Glyph? = null, tint: Color = colors.strong, end: @Composable RowScope.() -> Unit = {}) =
    Row(modifier.fillMaxWidth().line().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        if (glyph != null) Icon(glyph, if (tint == colors.strong) colors.quiet else tint, size = 21.dp)
        Column(Modifier.weight(1f)) {
            Label(label, size = 15, color = tint, weight = FontWeight.Medium)
            if (note.isNotEmpty()) Label(note, Modifier.padding(top = 1.dp), 13, colors.quiet)
        }
        end()
    }

@Composable
fun SheetRow(label: String, glyph: Glyph? = null, tint: Color = colors.strong, note: String = "", value: String = "", enabled: Boolean = true, action: () -> Unit) =
    Line(label, Modifier.clickable(enabled = enabled, role = Role.Button, onClick = action).alpha(if (enabled) 1f else .5f), note, glyph, tint) { if (value.isNotEmpty()) Label(value, size = 13.5f, color = colors.quiet, lines = 1) }

/** A line that leads to another page. [value] says how it is set now. */
@Composable
fun Go(label: String, value: String = "", note: String = "", glyph: Glyph? = null, tint: Color = colors.strong, action: () -> Unit) =
    Line(label, Modifier.clickable(role = Role.Button, onClick = action), note, glyph, tint) {
        if (value.isNotEmpty()) Label(value, Modifier.widthIn(max = 150.dp), 13.5f, colors.quiet, lines = 1)
        Icon(Icons.Right, colors.quiet, Modifier.offset(x = 4.dp), 18.dp)
    }

@Composable
fun Toggle(label: String, detail: String, on: Boolean, enabled: Boolean = true, glyph: Glyph? = null, change: (Boolean) -> Unit) =
    Line(label, Modifier.toggleable(on, enabled, Role.Switch, onValueChange = change).alpha(if (enabled) 1f else .5f), detail, glyph) { Switch(on) }

/** The square switch. Its knob slides and its groove warms with it. */
@Composable
fun Switch(on: Boolean) {
    val part by animateFloatAsState(if (on) 1f else 0f, Motion.glide(), label = "switch")
    val off = colors.fog; val fill = colors.action; val edge = colors.edge; val knob = if (colors.dark) colors.page else Color.White
    val idle = if (colors.dark) colors.quiet else Color.White
    Spacer(Modifier.size(46.dp, 26.dp).drawBehind {
        val now = part.coerceIn(0f, 1f)
        drawRoundRect(lerp(off, fill, now), cornerRadius = CornerRadius(4.dp.toPx()))
        val line = 1.dp.toPx()
        drawRoundRect(edge, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), CornerRadius(4.dp.toPx()), Stroke(line), 1f - now)
        val side = 20.dp.toPx(); val gap = 3.dp.toPx()
        drawRoundRect(lerp(idle, knob, now), Offset(gap + part * (size.width - side - gap * 2), gap), Size(side, side), CornerRadius(3.dp.toPx()))
    })
}

/** One of several choices of which exactly one holds. */
@Composable
fun ChoiceRow(label: String, chosen: Boolean, enabled: Boolean = true, glyph: Glyph? = null, note: String = "", choose: () -> Unit) =
    Line(label, Modifier.selectable(chosen, enabled, Role.RadioButton, onClick = choose).alpha(if (enabled) 1f else .5f), note, glyph) { Chosen(chosen, true) }

/** One of several choices of which any may hold. */
@Composable
fun CheckRow(label: String, chosen: Boolean, enabled: Boolean = true, glyph: Glyph? = null, note: String = "", change: (Boolean) -> Unit) =
    Line(label, Modifier.toggleable(chosen, enabled, Role.Checkbox, onValueChange = change).alpha(if (enabled) 1f else .5f), note, glyph) { Chosen(chosen) }

/** The mark of a choice: round when only one may hold, square otherwise. */
@Composable
fun Chosen(on: Boolean, round: Boolean = false, modifier: Modifier = Modifier) {
    val part by animateFloatAsState(if (on) 1f else 0f, Motion.glide(), label = "choice")
    val fill = colors.action; val edge = if (colors.dark) colors.quiet else Color(0xffa47f70); val back = if (colors.dark) colors.field else Color.White
    Box(modifier.size(22.dp).drawBehind {
        val now = part.coerceIn(0f, 1f)
        val thin = 1.5.dp.toPx()
        if (round) {
            val wide = thin + now * 5.5.dp.toPx()
            drawCircle(back)
            drawCircle(lerp(edge, fill, now), size.width / 2 - wide / 2, style = Stroke(wide))
        } else {
            drawRoundRect(back, cornerRadius = CornerRadius(3.dp.toPx()))
            drawRoundRect(edge, Offset(thin / 2, thin / 2), Size(size.width - thin, size.height - thin), CornerRadius(3.dp.toPx()), Stroke(thin))
            if (now > 0f) drawRoundRect(fill, Offset(size.width * (1 - now) / 2, size.height * (1 - now) / 2), Size(size.width * now, size.height * now), CornerRadius(3.dp.toPx()))
        }
    }, Alignment.Center) { if (!round) Icon(Icons.Check, colors.onAction, Modifier.graphicsLayer { alpha = part.coerceIn(0f, 1f); scaleX = part; scaleY = part }, 16.dp) }
}

/** The small heading over a group of lines, with at most one action. */
@Composable
fun Section(text: String, modifier: Modifier = Modifier, action: String = "", run: () -> Unit = {}) =
    Row(modifier.fillMaxWidth().padding(start = 16.dp, end = if (action.isEmpty()) 16.dp else 6.dp, top = if (action.isEmpty()) 18.dp else 8.dp, bottom = if (action.isEmpty()) 8.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
        Eyebrow(text, Modifier.weight(1f).semantics { heading() })
        if (action.isNotEmpty()) Word(action, 13.5f, action = run)
    }

/** A heading over part of a page, with at most one action. */
@Composable
fun Heading(text: String, modifier: Modifier = Modifier, action: String = "", run: () -> Unit = {}) =
    Row(modifier.fillMaxWidth().padding(start = 16.dp, end = if (action.isEmpty()) 16.dp else 6.dp, top = if (action.isEmpty()) 20.dp else 12.dp, bottom = if (action.isEmpty()) 10.dp else 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(text, Modifier.weight(1f).semantics { heading() }, 18, colors.strong, FontWeight.Bold, height = 22f)
        if (action.isNotEmpty()) Word(action, 14f, action = run)
    }

/** One tappable word without a plate. */
@Composable
fun Word(text: String, size: Float = 14f, modifier: Modifier = Modifier, color: Color = colors.action, enabled: Boolean = true, action: () -> Unit) =
    Box(modifier.heightIn(min = 44.dp).clip(Control).clickable(enabled = enabled, role = Role.Button, onClick = action).padding(horizontal = 10.dp), Alignment.Center) { Label(text, size = size, color = if (enabled) color else colors.quiet, weight = FontWeight.Bold, lines = 1) }

@Composable
fun Chip(text: String, on: Boolean, modifier: Modifier = Modifier, glyph: Glyph? = null, drop: Boolean = false, cross: Boolean = false, action: () -> Unit) {
    val fill by animateColorAsState(if (on) colors.action else if (colors.dark) Color.Transparent else colors.card, Motion.quick(), label = "chip")
    val ink by animateColorAsState(if (on) colors.onAction else if (colors.dark) colors.text else colors.soft, Motion.quick(), label = "chip")
    val source = remember { MutableInteractionSource() }
    Box(modifier.heightIn(min = 44.dp).clickable(source, null, role = Role.Button, onClick = action).semantics { selected = on }, Alignment.Center) {
        Row(Modifier.heightIn(min = 36.dp).clip(Control).drawBehind { drawRect(fill) }.border(1.dp, if (on) Color.Transparent else colors.edge, Control).indication(source, LocalIndication.current).padding(horizontal = 13.dp, vertical = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            if (glyph != null) Icon(glyph, ink, size = 16.dp)
            Label(text, size = 14f, color = ink, weight = if (on) FontWeight.Bold else FontWeight.Medium, lines = 1)
            if (drop) Icon(Icons.Down, ink, size = 15.dp)
            if (cross) Icon(Icons.Close, ink, size = 14.dp)
        }
    }
}

@Composable
fun Chips(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically, content)

/** Tabs over a page. The line under the chosen one glides, and follows [at] when a pager is dragged. */
@Composable
fun Tabs(names: List<String>, chosen: Int, modifier: Modifier = Modifier, fit: Boolean = false, glyphs: List<Glyph>? = null, at: (() -> Float)? = null, choose: (Int) -> Unit) {
    val from = remember(names.size) { mutableStateListOf<Float>().apply { repeat(names.size) { add(0f) } } }
    val wide = remember(names.size) { mutableStateListOf<Float>().apply { repeat(names.size) { add(0f) } } }
    val slid by animateFloatAsState(chosen.toFloat(), Motion.glide(), label = "tabs")
    val mark = colors.action
    val line = Modifier.drawWithContent {
        drawContent()
        val now = (at?.invoke() ?: slid).coerceIn(0f, names.lastIndex.toFloat())
        val left = now.toInt(); val right = minOf(left + 1, names.lastIndex); val part = now - left
        val start = from[left] + (from[right] - from[left]) * part
        val width = wide[left] + (wide[right] - wide[left]) * part
        drawRect(mark, Offset(start, size.height - 2.dp.toPx()), Size(width, 2.dp.toPx()))
    }
    val row: @Composable RowScope.() -> Unit = {
        names.forEachIndexed { index, name ->
            val on = index == chosen
            val ink by animateColorAsState(if (on) (if (colors.dark) colors.strong else colors.action) else colors.quiet, Motion.quick(), label = "tab")
            Column((if (fit) Modifier.weight(1f) else Modifier).onPlaced { from[index] = it.positionInParent().x; wide[index] = it.size.width.toFloat() }.heightIn(min = if (glyphs == null) 44.dp else 52.dp)
                .selectable(on, role = Role.Tab, interactionSource = remember { MutableInteractionSource() }, indication = null) { choose(index) }, Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                if (glyphs != null) Icon(glyphs[index], ink, size = 20.dp)
                Label(name, size = if (glyphs == null) 14.5f else 12f, color = ink, weight = if (on) FontWeight.Bold else FontWeight.Medium, lines = 1)
            }
        }
    }
    if (fit) Row(modifier.fillMaxWidth().line().then(line), content = row)
    else Box(modifier.fillMaxWidth().line().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp)) { Row(line, Arrangement.spacedBy(22.dp), content = row) }
}

/** Two or three positions in one groove. The white plate slides to the chosen one. */
@Composable
fun Segmented(names: List<String>, chosen: Int, modifier: Modifier = Modifier, choose: (Int) -> Unit) {
    val slid by animateFloatAsState(chosen.toFloat(), Motion.glide(), label = "segment")
    val plate = if (colors.dark) colors.card else Color.White; val edge = colors.edge
    Row(modifier.clip(Control).background(colors.track).padding(3.dp).drawBehind {
        val gap = 3.dp.toPx()
        val width = (size.width - gap * (names.size - 1)) / names.size
        val at = Offset(slid * (width + gap), 0f)
        drawRoundRect(plate, at, Size(width, size.height), CornerRadius(2.dp.toPx()))
        drawRoundRect(edge, at, Size(width, size.height), CornerRadius(2.dp.toPx()), Stroke(1.dp.toPx()))
    }, Arrangement.spacedBy(3.dp)) {
        names.forEachIndexed { index, name ->
            val on = index == chosen
            Box(Modifier.weight(1f).heightIn(min = 38.dp).selectable(on, role = Role.Tab, interactionSource = remember { MutableInteractionSource() }, indication = null) { choose(index) }, Alignment.Center) {
                Label(name, size = 14f, color = if (on) colors.action else colors.soft, weight = if (on) FontWeight.Bold else FontWeight.Medium, lines = 1)
            }
        }
    }
}

/** A small plate with one or two words, such as "Closes in 3 h". */
@Composable
fun Tagged(text: String, modifier: Modifier = Modifier) = Label(text, modifier.clip(RoundedCornerShape(2.dp)).background(colors.track).padding(horizontal = 6.dp, vertical = 4.dp), 11.5f, colors.action, FontWeight.Bold, 1, height = 12f)

/** Words on a dark plate over a picture. */
@Composable
fun Plated(text: String, modifier: Modifier = Modifier, glyph: Glyph? = null) = Row(modifier.clip(RoundedCornerShape(2.dp)).background(Plate).padding(horizontal = 7.dp, vertical = 5.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
    if (glyph != null) Icon(glyph, OnPlate, size = 11.dp)
    Label(text, size = 12f, color = OnPlate, weight = FontWeight.Bold, lines = 1, height = 12f)
}

/** A row for a person, a chat, a tag or a place: something in front, up to two lines of words, and an end. */
@Composable
fun ItemRow(title: String, modifier: Modifier = Modifier, sub: String = "", meta: String = "", unread: Boolean = false, chosen: Boolean = false, top: Boolean = false, subLines: Int = 2, verified: Boolean = false,
            lead: (@Composable () -> Unit)? = null, extra: (@Composable ColumnScope.() -> Unit)? = null, end: @Composable RowScope.() -> Unit = {}) =
    Row(modifier.fillMaxWidth().then(if (chosen) Modifier.background(colors.cream) else Modifier).line().heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 11.dp), Arrangement.spacedBy(12.dp), if (top) Alignment.Top else Alignment.CenterVertically) {
        lead?.invoke()
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Label(title, Modifier.weight(1f, false), 15f, colors.strong, if (unread) FontWeight.Bold else FontWeight.Medium, 2)
                    if (verified) Icon(Icons.Seal, colors.action, Modifier.padding(start = 4.dp), 14.dp, "Verified")
                }
                if (meta.isNotEmpty()) Label(meta, size = 12.5f, color = if (unread) colors.note else colors.quiet, weight = if (unread) FontWeight.Bold else FontWeight.Normal, lines = 1)
            }
            if (sub.isNotEmpty()) Label(sub, Modifier.padding(top = 1.dp), 13.5f, colors.quiet, lines = subLines)
            extra?.invoke(this)
        }
        end()
    }

/** The square with a sign that stands in front of a tag, a place or a sound. */
@Composable
fun Sign(glyph: Glyph, modifier: Modifier = Modifier, size: Dp = 46.dp) =
    Box(modifier.size(size).clip(Control).border(1.dp, colors.edge, Control), Alignment.Center) { Icon(glyph, colors.action, size = size * .48f) }

/** The bar at the foot of a page that holds its main action. */
@Composable
fun Foot(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().background(colors.card).line(true).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp), content = content)
