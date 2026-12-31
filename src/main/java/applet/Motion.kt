package applet

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

/**
 * Every duration, curve and spring of the applet. Nothing else names a number of milliseconds for a movement.
 * With animations turned off on the phone, each of these ends at once.
 */
object Motion {
    /** What arrives starts fast and settles. */
    val ease = CubicBezierEasing(.2f, 0f, 0f, 1f)
    /** What leaves gathers speed. */
    val away = CubicBezierEasing(.4f, 0f, 1f, 1f)

    private const val PRESS = 100
    private const val RELEASE = 170
    private const val STATE = 180
    private const val PICK = 160
    private const val LEAVE = 150
    private const val TAB = 180
    private const val PAGE_IN = 300
    private const val PAGE_OUT = 240
    private const val SHEET_IN = 280
    private const val SHEET_OUT = 200

    /** How far a page comes in from its edge, how far the pages of two tabs pass each other, and how far the page below steps back. */
    val SLIDE = 24.dp
    val PASS = 8.dp
    /** The size a menu or a question starts from. */
    const val SMALL = .96f
    const val RECEDE = .03f
    const val HEART_MS = 760

    fun press(down: Boolean): TweenSpec<Float> = if (down) tween(PRESS, easing = LinearOutSlowInEasing) else tween(RELEASE, easing = LinearOutSlowInEasing)
    fun <T> quick(): TweenSpec<T> = tween(STATE, easing = ease)
    /** A choice that changes its colour or its count, and content that takes the place of its bones. */
    fun <T> pick(): TweenSpec<T> = tween(PICK, easing = ease)
    /** A menu or a question that goes. */
    fun <T> leave(): TweenSpec<T> = tween(LEAVE, easing = away)
    fun <T> tab(): TweenSpec<T> = tween(TAB, easing = ease)
    fun <T> page(): TweenSpec<T> = tween(PAGE_IN, easing = ease)
    fun <T> back(): TweenSpec<T> = tween(PAGE_OUT, easing = away)
    fun <T> rise(): TweenSpec<T> = tween(SHEET_IN, easing = ease)
    fun <T> fall(): TweenSpec<T> = tween(SHEET_OUT, easing = away)
    /** Ends a gesture without swinging past its place. Give it the finger's speed. */
    fun <T> settle(): SpringSpec<T> = spring(Spring.DampingRatioNoBouncy, 420f)
    /** A mark that glides to its next place. */
    fun <T> glide(): SpringSpec<T> = spring(.9f, 700f)
    /** The small jump of something that was just chosen. */
    fun <T> pop(): SpringSpec<T> = spring(.45f, 900f)
    fun turn(): InfiniteRepeatableSpec<Float> = infiniteRepeatable(tween(750, easing = LinearEasing))
    fun heart(): TweenSpec<Float> = tween(HEART_MS, easing = LinearEasing)
    /** Progress that is told in steps, such as an upload. */
    fun <T> flow(): TweenSpec<T> = tween(PAGE_IN, easing = LinearOutSlowInEasing)

    /** A number that rolls up when it grows and down when it shrinks. */
    fun roll(up: Boolean): ContentTransform {
        val way = if (up) 1 else -1
        return ContentTransform(slideInVertically(pick()) { it * way } + fadeIn(pick()), slideOutVertically(pick()) { -it * way } + fadeOut(pick()), sizeTransform = SizeTransform(false))
    }

    fun swap(): ContentTransform = ContentTransform(fadeIn(pick()), fadeOut(pick()), sizeTransform = SizeTransform(false))
    /** Something small that appears in its place, and goes from it. */
    val show: EnterTransition = fadeIn(quick()) + scaleIn(quick(), .9f)
    val hide: ExitTransition = fadeOut(tween(PRESS)) + scaleOut(tween(PRESS), .94f)
    val open: EnterTransition = expandVertically(quick()) + fadeIn(quick())
    val shut: ExitTransition = shrinkVertically(quick()) + fadeOut(tween(PRESS))
}

/** A row that glides when others come or go. */
fun LazyItemScope.moving(modifier: Modifier = Modifier): Modifier = with(this) { modifier.animateItem(Motion.quick(), Motion.settle<IntOffset>(), Motion.quick()) }
fun LazyGridItemScope.moving(modifier: Modifier = Modifier): Modifier = with(this) { modifier.animateItem(Motion.quick(), Motion.settle<IntOffset>(), Motion.quick()) }
