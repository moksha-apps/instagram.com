package applet

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.graphics.asAndroidPath
import androidx.core.graphics.withTranslation
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import applet.android.R
import computer.nirvana.moksha.runtime.MokshaSettings
import kotlin.math.roundToInt

private const val TabTitle = "Home"
private const val Waiting = "Waiting for Instagram"

internal fun needsShell(phase: Phase?, ended: Boolean, overlay: Boolean) =
    ended || overlay || phase != null && phase != Phase.STARTING

// Match the 80 dp story cells, their 4 dp gap and the 12 dp leading inset.
internal fun drawStoryPlaces(canvas: Canvas, width: Float, density: Float, color: Int) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    var x = 52f * density
    while (x < width + 36f * density) {
        canvas.drawCircle(x, 44f * density, 36f * density, paint)
        x += 84f * density
    }
}

/** The first Home frame uses only the phone theme and public controls.
 * A tap that needs a sheet immediately hands the screen to Compose. */
internal fun firstHome(app: App): FrameLayout = object : FrameLayout(app.context) {
    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = app.palette.field.argb() }
    private val ink = app.palette.strong.argb()
    private fun px(dp: Int) = (dp * density).roundToInt()

    init {
        setWillNotDraw(false)
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            setPadding(0, top, 0, 0)
            insets
        }
        val title = TextView(context).apply {
            text = TabTitle
            contentDescription = "Home, loading"
            gravity = Gravity.CENTER_VERTICAL
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(ink)
            textSize = 24f
            typeface = if (app.palette === MokshaLight) resources.getFont(R.font.zen_maru_bold) else Typeface.DEFAULT_BOLD
            ViewCompat.setAccessibilityHeading(this, true)
        }
        addView(title, LayoutParams(LayoutParams.MATCH_PARENT, px(56)).apply {
            marginStart = px(16)
            marginEnd = px(152)
        })
        action(2, Icons.People, "Accounts") { app.accountsMenu() }
        action(1, Icons.Moon, "Appearance") { app.show { LookSheet(app) } }
        action(0, Icons.Settings, "Moksha Settings") { MokshaSettings.show(app.context) }
        val waiting = TextView(context).apply {
            text = Waiting
            setTextColor(app.palette.quiet.argb())
            setBackgroundColor(app.palette.card.argb())
            setPadding(px(14), px(8), px(14), px(8))
            accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
            visibility = INVISIBLE
        }
        addView(waiting, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL).apply {
            topMargin = px(268)
        })
        postDelayed({ if (isShown) waiting.visibility = VISIBLE }, 2_000)
    }

    private fun action(index: Int, glyph: Glyph, label: String, activate: () -> Unit) {
        val button = object : View(context) {
            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ink
                style = Paint.Style.STROKE
                strokeWidth = glyph.line
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            override fun getAccessibilityClassName() = android.widget.Button::class.java.name
            override fun onDraw(canvas: Canvas) {
                canvas.translate(px(12).toFloat(), px(12).toFloat())
                canvas.scale(density, density)
                canvas.drawPath(glyph.path.asAndroidPath(), line)
            }
        }
        button.contentDescription = label
        button.isFocusable = true
        button.setOnClickListener { activate() }
        val feedback = android.util.TypedValue()
        if (context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, feedback, true))
            button.setBackgroundResource(feedback.resourceId)
        addView(button, LayoutParams(px(48), px(48), Gravity.END).apply { marginEnd = px(8 + index * 48) })
    }

    override fun onDraw(canvas: Canvas) {
        val densityScale = density
        canvas.withTranslation(0f, paddingTop + 56f * densityScale) {
            drawStoryPlaces(this, width.toFloat(), densityScale, fill.color)
            translate(0f, 116f * densityScale)
            scale(densityScale, densityScale)
            drawCircle(36f, 28f, 20f, fill)
            drawRoundRect(68f, 21f, 208f, 35f, 4f, 4f, fill)
            val side = width / densityScale
            drawRect(0f, 56f, side, 56f + side / .8f, fill)
        }
    }
}
