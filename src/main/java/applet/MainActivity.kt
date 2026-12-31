package applet

import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.FrameLayout
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import computer.nirvana.moksha.client.SessionSignal
import computer.nirvana.moksha.runtime.DebugControls
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible

/** Draws the applet, opens its session and passes on what happens to the website and the account. */
class MainActivity : ComponentActivity() {
    /** The speed the phone is set to for animations. Off means every change is immediate. */
    private var speed = 1f
    /** The same, unless the reader asked this applet to move less. Nobody's settings are read before it is known whose they are. */
    private val pace = object : MotionDurationScale { override val scaleFactor get() = if (::app.isInitialized && app.accounts.loaded && app.mediaSettings.calm) 0f else speed }
    // Compose's own dispatcher, because the pages animate from here.
    private val scope = CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main + pace)
    private lateinit var app: App
    private var session: Session? = null
    /** The applet's view fills the window, so nothing shows the window's own background. */
    private var filled = false
        set(value) { field = value; back() }

    private lateinit var root: FrameLayout
    private lateinit var floor: FrameLayout

    // WebsiteStage can raise a sheet only inside its own container. Keep the
    // other browser laid out for reads, outside touch and accessibility.
    private fun showDesktop(visible: Boolean) {
        val front = if (visible) floor else root
        val behind = if (visible) root else floor
        behind.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        root.visibility = if (visible) View.INVISIBLE else View.VISIBLE
        front.isClickable = true
        front.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        front.bringToFront()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DebugControls.install(this)
        val appearance = Appearance(Store(this, "appearance"), dark(resources.configuration))
        app = App(this, appearance, scope)
        app.picker = Picker(this)
        app.picker.excess = { most -> app.warn("Only the first $most were taken. Send the rest afterwards.") }
        receiveLink(intent)
        paint(appearance.palette())
        root = FrameLayout(this)
        floor = FrameLayout(this)
        setContentView(FrameLayout(this).apply { addView(floor); addView(root) })
        showDesktop(false)
        // The foreground stays mounted through the handoff. No account data is
        // needed for the first draw or for any of its three actions.
        val screen = Touches(this)
        app.gestures.cancel = screen::cut
        screen.setBackgroundColor(app.palette.page.argb())
        screen.addView(FirstHome(app))
        // Let Android submit the native frame before loading Compose. Its
        // snapshot observer must be active even while the browser is starting.
        root.doOnPreDraw {
            root.post { if (!isDestroyed && !isFinishing) compose(screen, appearance) }
        }
        root.addView(screen)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            /** What [Gestures.count] was when the finger began, or null for a press on the button. */
            private var began: Int? = null
            override fun handleOnBackStarted(backEvent: BackEventCompat) { began = app.gestures.count; app.peek(0f, backEvent.swipeEdge == BackEventCompat.EDGE_LEFT) }
            override fun handleOnBackProgressed(backEvent: BackEventCompat) = app.peek(backEvent.progress, backEvent.swipeEdge == BackEventCompat.EDGE_LEFT)
            override fun handleOnBackCancelled() { began = null; app.unpeek(false) }
            override fun handleOnBackPressed() {
                val stale = began.let { it != null && it != app.gestures.count }
                began = null
                if (stale) return app.unpeek(false)
                if (!app.back()) finish()
                app.unpeek(true)
            }
        })
        // A session that ends takes this view out of the window, so the screen that offers to start again needs it back.
        fun ended() {
            showDesktop(false)
            filled = false
            app.end()
            if (screen.parent == null) root.addView(screen)
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                app.accounts.load()
                app.accounts.finish()
                if (app.accounts.unsure != null) return@launch
                val opened = Session.open(this@MainActivity, Bindings.CONFIG, Bindings.MODULE, profile = app.accounts.handle)
                session = opened
                root.removeAllViews()
                val live = app.begin(opened, floor)
                opened.onSignal { signal -> scope.launch { react(live, signal) } }
                opened.mount(PRIMARY, root, screen, app.palette.page.argb()) { }
                filled = true
                opened.failure.collect { if (it != null) ended() }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { ended() }
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun compose(screen: FrameLayout, appearance: Appearance) {
        var opening = screen.getChildAt(0)
        val content = ComposeView(this).apply {
            // Opening the session moves this view. Its pages must survive that.
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            // The window's own recomposer only knows the speed of the phone. This one hangs on the window, because the session moves the view itself.
            setParentCompositionContext(window.decorView.createLifecycleAwareWindowRecomposer(pace, lifecycle))
            setContent {
                // Whose settings apply is not known before that.
                if (!app.accounts.loaded) return@setContent
                // Once ownership, recovery or an action needs the shell, Compose
                // owns all later transitions, including a return to STARTING.
                opening?.let { first ->
                    if (!needsShell(app.live?.account?.phase, app.ended,
                            app.accounts.unsure != null || app.sheet != null || app.question != null || app.toast != null)) return@setContent
                    SideEffect {
                        first.isVisible = false
                        opening = null
                        screen.post { screen.removeView(first) }
                    }
                }
                val palette = appearance.palette()
                val dark = app.visits.run { top.dark || top.clear && stack.getOrNull(stack.lastIndex - 1)?.dark == true } && app.live?.account?.phase == Phase.READY && !app.away
                // Its own opaque background is the only one the graphics chip has to paint.
                SideEffect { screen.setBackgroundColor(palette.page.argb()) }
                LaunchedEffect(palette, dark) { paint(palette, dark) }
                val phone = LocalDensity.current
                val scaled = Density(phone.density, phone.fontScale * app.mediaSettings.textScale / 100f)
                Themed(palette) {
                    CompositionLocalProvider(LocalImages provides app.images, LocalDensity provides scaled) {
                        Shell(app, ::recreate)
                    }
                }
            }
        }
        // Keep the native controls in front until the first real composition.
        screen.addView(content, 0)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receiveLink(intent)
    }

    private fun receiveLink(intent: Intent) {
        if (intent.action != Intent.ACTION_VIEW) return
        val url = intent.dataString ?: return
        if (url.length <= 2048 && Site.inside(url) != null) app.incoming = url
    }

    private fun dark(configuration: Configuration) = configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    private fun react(live: Live, signal: SessionSignal) {
        if (app.live !== live) return
        when (signal) {
            is SessionSignal.Account -> if (signal.context == DESK && !signal.verified) live.desk.lost()
            else if (signal.context == PRIMARY && !signal.verified) {
                app.speaker.pause()
                if (app.visits.top is StoriesScreen && live.account.moving > 0 && live.account.sure != 0L)
                    app.playback.suspendStory()
                else app.playback.leave()
                live.account.lost()
            }
            is SessionSignal.Website -> if (signal.context == PRIMARY || signal.context == DESK && (live.desk.visiting || app.websiteContext == DESK)) {
                if (!signal.visible && app.websiteContext != signal.context) return
                app.websiteContext = signal.context.takeIf { signal.visible }
                showDesktop(app.websiteContext == DESK)
                live.account.visiting = signal.visible
                if (signal.visible) { live.web.departed(); app.speaker.pause(); app.playback.leave() }
                when (live.account.phase) {
                    Phase.READY -> {
                        live.account.cover()
                        // Both pages share one sign-in, so a change made on either counts for both.
                        if (!signal.visible) live.web.returned()
                    }
                    Phase.STUCK -> if (!signal.visible) live.account.retry()
                    Phase.SIGN_IN, Phase.STARTING -> if (!signal.visible) scope.launch { live.account.prove() }
                }
                if (signal.context == DESK && !signal.visible) live.desk.returned()
            }
            else -> Unit
        }
    }

    private fun paint(palette: Palette, dark: Boolean = false) {
        app.palette = palette
        val bars = if (palette.dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
        (if (dark) SystemBarStyle.dark(0) else bars).let { enableEdgeToEdge(it, it) }
        back()
    }

    private fun back() = window.setBackgroundDrawable(if (filled) null else ColorDrawable(app.palette.page.argb()))

    override fun onStart() {
        super.onStart()
        app.shown = true
        val account = app.live?.account ?: return
        account.stopped = false
        if (account.phase == Phase.READY && !app.away) scope.launch { account.prove() }
    }

    override fun onResume() {
        super.onResume()
        speed = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        app.resumed = true
        app.playback.awake = true
    }

    override fun onPause() {
        app.resumed = false
        app.playback.awake = false
        app.speaker.pause()
        super.onPause()
    }

    override fun onStop() {
        app.shown = false
        app.speaker.pause()
        app.playback.leave()
        app.live?.let { live ->
            live.account.stopped = true
            if (live.account.phase == Phase.READY) { live.account.cover(); live.web.shelter() }
        }
        super.onStop()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Leaving for a moment alone takes nothing away.
        @Suppress("DEPRECATION")
        if (level == TRIM_MEMORY_RUNNING_LOW || level == TRIM_MEMORY_RUNNING_CRITICAL || level >= TRIM_MEMORY_BACKGROUND) app.images.trim()
    }

    override fun onDestroy() {
        if (isFinishing) Accounts.closed()
        scope.cancel()
        app.speaker.stop()
        app.playback.release()
        session?.close()
        app.net.close()
        super.onDestroy()
    }
}
