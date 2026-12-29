package applet

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.asAndroidPath
import androidx.core.graphics.withTranslation
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import applet.android.R
import kotlin.math.roundToInt

private const val TabTitle = "Instagram"
/** How high the row of stories is: 4 above, a 68 ring, 4, a line of 17 and 8 below. */
internal const val TRAY = 101
private const val Waiting = "Waiting for Instagram"

internal fun needsShell(phase: Phase?, ended: Boolean, overlay: Boolean) =
    ended || overlay || phase != null && phase != Phase.STARTING

/** Grey faces and names exactly where the stories of [HomeScreen] will be. */
internal fun drawStoryPlaces(canvas: Canvas, width: Float, density: Float, color: Int) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    var x = 50f * density
    while (x < width + 39f * density) {
        canvas.drawCircle(x, 38f * density, 30f * density, paint)
        canvas.drawRoundRect(x - 24f * density, 80f * density, x + 24f * density, 89f * density, 2f * density, 2f * density, paint)
        x += 78f * density
    }
}

/** The first Home frame uses only the phone theme and public controls.
 * The bar and the tabs stand where Home has them, and what needs a person is disabled.
 * A tap that needs a sheet immediately hands the screen to Compose. */
internal class FirstHome(private val app: App) : FrameLayout(app.context) {
    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = app.palette.fog.argb() }
    private val rule = Paint().apply { color = app.palette.divider.argb() }
    private val strip = density.coerceAtMost(3f)
    private val ink = app.palette.strong.argb()
    private fun px(dp: Int) = (dp * density).roundToInt()

    private val dock = dock()

    init {
        setWillNotDraw(false)
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            val bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            setPadding(0, top, 0, 0)
            dock.setPadding(0, 0, 0, bottom)
            dock.updateLayoutParams { height = px(60) + bottom }
            insets
        }
        val title = TextView(context).apply {
            text = TabTitle
            contentDescription = "Instagram, loading"
            gravity = Gravity.CENTER_VERTICAL
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(ink)
            textSize = 24f
            letterSpacing = -.02f
            typeface = face(true)
            ViewCompat.setAccessibilityHeading(this, true)
        }
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(title, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
            addView(GlyphView(Icons.Down, 18, faint(app.palette.quiet.argb())), LinearLayout.LayoutParams(px(18), px(18)).apply { marginStart = px(5) })
        }, LayoutParams(LayoutParams.MATCH_PARENT, px(56)).apply {
            marginStart = px(16)
            marginEnd = px(155)
        })
        action(2, Icons.Plus, "New", 22, null)
        action(1, Icons.Heart, "Notifications", 22, null)
        action(0, Icons.Person, "Accounts", 24) { app.accountsMenu() }
        val waiting = TextView(context).apply {
            text = Waiting
            setTextColor(app.palette.quiet.argb())
            setBackgroundColor(app.palette.card.argb())
            setPadding(px(14), px(8), px(14), px(8))
            accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
            visibility = INVISIBLE
        }
        addView(waiting, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL).apply {
            topMargin = px(252)
        })
        addView(dock, LayoutParams(LayoutParams.MATCH_PARENT, px(60), Gravity.BOTTOM))
        postDelayed({ if (isShown) waiting.visibility = VISIBLE }, 2_000)
    }

    private fun face(bold: Boolean): Typeface = if (app.palette === MokshaLight) resources.getFont(if (bold) R.font.zen_maru_bold else R.font.zen_maru_medium)
        else if (bold) Typeface.DEFAULT_BOLD else Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private fun faint(color: Int) = color and 0xFFFFFF or ((color ushr 24) * OFF).roundToInt().shl(24)

    /** One icon, [size] dp wide, in the middle of the view. */
    private open inner class GlyphView(private val glyph: Glyph, private val size: Int, private val tint: Int) : View(app.context) {
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tint
            style = Paint.Style.STROKE
            strokeWidth = glyph.line
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val tone = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tint; alpha = (alpha * glyph.tone).roundToInt() }
        protected open val middle get() = height / 2f
        override fun onDraw(canvas: Canvas) {
            val scale = size * density / 24f
            canvas.withTranslation(width / 2f - 12f * scale, middle - 12f * scale) {
                scale(scale, scale)
                if (glyph.tone > 0f) drawPath(glyph.path.asAndroidPath(), tone)
                drawPath(glyph.path.asAndroidPath(), line)
            }
        }
    }

    /** A button of the bar. Without [activate] it needs a person, so it only holds its place. */
    private fun action(index: Int, glyph: Glyph, label: String, size: Int, activate: (() -> Unit)?) {
        val button = object : GlyphView(glyph, size, if (activate == null) faint(ink) else ink) {
            override fun getAccessibilityClassName() = android.widget.Button::class.java.name
        }
        button.contentDescription = label
        button.isEnabled = activate != null
        if (activate != null) {
            button.isFocusable = true
            button.setOnClickListener { activate() }
            val feedback = android.util.TypedValue()
            if (context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, feedback, true))
                button.setBackgroundResource(feedback.resourceId)
        }
        addView(button, LayoutParams(px(48), px(56), Gravity.END).apply { marginEnd = px(6 + index * 48) })
    }

    /** The five tabs of [BottomBar], in their places and disabled. Its padding is the system's own bar. */
    private fun dock() = object : LinearLayout(app.context) {
        private val paint = Paint()
        init {
            setWillNotDraw(false)
            isClickable = true
            for (tab in Tab.entries) addView(TabView(tab), LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        }
        override fun onDraw(canvas: Canvas) {
            canvas.drawColor((if (app.palette.dark) app.palette.page else app.palette.card).argb())
            paint.color = app.palette.divider.argb()
            canvas.drawRect(0f, 0f, width.toFloat(), density, paint)
            paint.color = app.palette.action.argb()
            canvas.drawRect(0f, 0f, width / Tab.entries.size.toFloat(), 2f * density, paint)
        }
    }

    private fun tint(tab: Tab) = if (tab != Tab.HOME) faint(app.palette.quiet.argb()) else (if (app.palette.dark) app.palette.strong else app.palette.action).argb()

    private inner class TabView(private val tab: Tab) : GlyphView(if (tab == Tab.HOME) tab.fill else tab.line, 23, tint(tab)) {
        // These words follow the phone's text size only as far as they do in the real bar.
        private val unit = density * resources.configuration.fontScale.coerceAtMost(1.3f)
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tint(tab)
            textSize = 11.5f * unit
            textAlign = Paint.Align.CENTER
            typeface = face(tab == Tab.HOME)
        }
        private val top get() = (height - 25f * density - 15f * unit) / 2f
        override val middle get() = top + 11.5f * density
        init {
            contentDescription = tab.label
            isEnabled = false
            isSelected = tab == Tab.HOME
        }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.drawText(tab.label, width / 2f, top + 25f * density + 7.5f * unit - (text.ascent() + text.descent()) / 2f, text)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val densityScale = density
        canvas.withTranslation(0f, paddingTop + 56f * densityScale) {
            drawStoryPlaces(this, width.toFloat(), densityScale, fill.color)
            drawRect(0f, -strip, width.toFloat(), 0f, rule)
            drawRect(0f, TRAY * densityScale - strip, width.toFloat(), TRAY * densityScale, rule)
            translate(0f, TRAY * densityScale)
            scale(densityScale, densityScale)
            // Two posts, as in Bones: a face, two lines, the square of the picture and two lines of text.
            val side = width / densityScale
            val text = side - 32f
            repeat(2) {
                drawCircle(35f, 29f, 19f, fill)
                drawRoundRect(66f, 14.5f, 206f, 26.5f, 2f, 2f, fill)
                drawRoundRect(66f, 33.5f, 156f, 43.5f, 2f, 2f, fill)
                drawRect(0f, 58f, side, 58f + side, fill)
                drawRoundRect(16f, side + 114f, 16f + text * .88f, side + 126f, 2f, 2f, fill)
                drawRoundRect(16f, side + 135f, 16f + text * .55f, side + 145f, 2f, 2f, fill)
                translate(0f, side + 169f)
            }
        }
    }
}
