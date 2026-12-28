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
 * A tap that needs a sheet immediately hands the screen to Compose. */
internal fun firstHome(app: App): FrameLayout = object : FrameLayout(app.context) {
    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = app.palette.fog.argb() }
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
            contentDescription = "Instagram, loading"
            gravity = Gravity.CENTER_VERTICAL
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(ink)
            textSize = 24f
            letterSpacing = -.02f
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
            topMargin = px(252)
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
            translate(0f, TRAY * densityScale)
            scale(densityScale, densityScale)
            // The head of the first post, as in Bones: a face, two lines, and the square of the picture.
            drawCircle(35f, 29f, 19f, fill)
            drawRoundRect(66f, 14.5f, 206f, 26.5f, 2f, 2f, fill)
            drawRoundRect(66f, 33.5f, 156f, 43.5f, 2f, 2f, fill)
            val side = width / densityScale
            drawRect(0f, 58f, side, 58f + side, fill)
        }
    }
}
