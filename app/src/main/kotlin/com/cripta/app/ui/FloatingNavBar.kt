package com.cripta.app.ui

// The gestures (press and slide, the selection acting on release, the two springs, no overshoot)
// follow the behaviour of Miuix's GlassNavigationBar (https://github.com/compose-miuix-ui/miuix,
// Apache License 2.0, Copyright compose-miuix-ui contributors). Only that behaviour is taken, written
// again here for Cripta: none of Miuix's glass, blur or reflections is used.

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalLayoutDirection
import com.cripta.app.ui.components.LabelText
import com.cripta.app.ui.theme.Motion
import com.cripta.app.ui.theme.accentTint
import com.cripta.app.ui.theme.animationsEnabled
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/** The measures of the floating bar. One step of 16dp everywhere: sides, bottom, and what sits above it. */
object FloatingBar {
    /** From the sides of the screen, from the bottom, and between the bar and what floats above it. */
    val Margin = 16.dp
    val Height = 60.dp
    /** With the font scale at [LargeTextScale] or more the bar grows and only the open tab keeps its name. */
    val LargeTextHeight = 72.dp
    /** The bar's own padding, and so the indent of the indicator from the capsule's edge. */
    val Padding = 3.dp
    /** Extra room a list keeps under its last row where the "+" floats over it. */
    val FabClearance = 72.dp
    const val LargeTextScale = 1.6f

    fun isLargeText(fontScale: Float) = fontScale >= LargeTextScale
    fun height(fontScale: Float): Dp = if (isLargeText(fontScale)) LargeTextHeight else Height
}

/**
 * Where the bar is, seen from the screens under it: [gap] from the bottom edge of the screen to
 * the bar (16dp, plus the system buttons when they are shown), then the bar's [height]. Everything
 * that floats over the content takes its place from [top]; lists end at [listPadding].
 * [None] where no bar is shown.
 */
@Immutable
data class FloatingBarSpace(val gap: Dp = 0.dp, val height: Dp = 0.dp) {
    /** From the bottom edge of the screen to the top of the bar. */
    val top: Dp get() = gap + height
    /** The room a list leaves under its last row: the bar and one step above it. */
    val listPadding: Dp get() = if (height == 0.dp) 0.dp else top + FloatingBar.Margin
    val shown: Boolean get() = height > 0.dp

    companion object { val None = FloatingBarSpace() }
}

val LocalFloatingBar = staticCompositionLocalOf { FloatingBarSpace.None }

/** The bar's space for the current window: 16dp above the system buttons (none with gestures). */
@Composable
fun rememberFloatingBarSpace(shown: Boolean): FloatingBarSpace {
    val density = LocalDensity.current
    val tappable = with(density) { WindowInsets.tappableElement.getBottom(density).toDp() }
    return if (!shown) FloatingBarSpace.None
    else FloatingBarSpace(FloatingBar.Margin + tappable, FloatingBar.height(density.fontScale))
}

/**
 * Lets a screen take the bar's place for a while: the selection toolbar of the vault does, and
 * the bar slides down meanwhile. Reset when the screen leaves.
 */
@Stable
class FloatingBarController {
    var hidden by mutableStateOf(false)
}

val LocalFloatingBarController = staticCompositionLocalOf<FloatingBarController?> { null }

/** The one soft shadow of everything that floats (the bar, the toolbar, the "+"): offset, blur, no halo. */
fun Modifier.floatingShadow(shape: Shape): Modifier = shadow(
    elevation = 10.dp, shape = shape, clip = false,
    ambientColor = Color.Black.copy(alpha = 0.35f), spotColor = Color.Black.copy(alpha = 0.5f),
)

class FloatingNavItem(val label: String, val icon: @Composable (current: Boolean) -> Unit)

// The edge that leads springs quickly, the one that trails follows softer: the indicator stretches
// from where it is to the tab under the finger and then catches up. Critically damped: no overshoot.
private val LeadSpring = spring<Float>(dampingRatio = 1f, stiffness = 650f)
private val TrailSpring = spring<Float>(dampingRatio = 1f, stiffness = 240f)

/**
 * The bar of the main tabs: a full, opaque capsule that floats over the content. Tap selects at
 * once. Press and slide: the indicator follows the finger and the tab opens only on release (one
 * [onSelect] call); leaving the bar upwards, or the system cancelling the touch, puts the indicator
 * back on the current tab and selects nothing. Keyboard and TalkBack activate at once.
 *
 * Placed by its caller at the bottom of the screen; it keeps its own [FloatingBarSpace.gap] below it.
 */
@Composable
fun FloatingNavBar(
    items: List<FloatingNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    space: FloatingBarSpace,
    modifier: Modifier = Modifier,
) {
    val n = items.size
    if (n == 0) return
    val density = LocalDensity.current
    val fontScale = density.fontScale
    val large = FloatingBar.isLargeText(fontScale)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val animate = animationsEnabled()
    val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
    val sections = com.cripta.app.str(com.cripta.app.R.string.nav_sections)

    // What the bar shows as the current tab: the real one, and on release the one chosen, a moment
    // before the navigation catches up (otherwise the indicator would hop back and forth).
    val realIndex by rememberUpdatedState(selectedIndex)
    var shownIndex by remember { mutableIntStateOf(selectedIndex) }
    LaunchedEffect(selectedIndex) { shownIndex = selectedIndex }
    LaunchedEffect(shownIndex) {
        delay(600)
        if (shownIndex != realIndex) shownIndex = realIndex
    }
    var pressed by remember { mutableStateOf(false) }
    var hovered by remember { mutableIntStateOf(-1) }

    // With large text the open tab takes more room, for its name; the others keep an icon.
    val weights = List(n) { i ->
        animateFloatAsState(if (large && i == shownIndex) 2.4f else 1f, Motion.enter(Motion.MEDIUM), label = "navWeight$i").value
    }
    val latestWeights by rememberUpdatedState(weights)
    val latestLarge by rememberUpdatedState(large)

    var innerPx by remember { mutableFloatStateOf(0f) }
    val left = remember { Animatable(0f) }
    val right = remember { Animatable(0f) }
    var placed by remember { mutableStateOf(false) }
    LaunchedEffect(innerPx) {
        // Never beyond the first or the last tab.
        left.updateBounds(0f, innerPx)
        right.updateBounds(0f, innerPx)
    }

    /** Cell edges, left to right on screen, for these weights. */
    fun edgesFor(w: List<Float>, total: Float): FloatArray {
        val v = if (rtl) w.asReversed() else w
        val sum = v.sum()
        val e = FloatArray(n + 1)
        var acc = 0f
        for (k in 0 until n) { e[k] = acc / sum * total; acc += v[k] }
        e[n] = total
        return e
    }
    fun vis(i: Int) = if (rtl) n - 1 - i else i
    /** The weights the cells are heading for, with [current] as the open tab. */
    fun finalWeights(current: Int) = List(n) { i -> if (latestLarge && i == current) 2.4f else 1f }

    fun glideTo(item: Int, current: Int) {
        val total = innerPx
        if (total <= 0f) return
        val e = edgesFor(finalWeights(current), total)
        val v = vis(item.coerceIn(0, n - 1))
        val tl = e[v]; val tr = e[v + 1]
        if (!animate || !placed) {
            placed = true
            scope.launch { left.snapTo(tl); right.snapTo(tr) }
            return
        }
        // Whichever edge is ahead in the direction of travel moves first.
        val toRight = tl + tr > left.value + right.value
        scope.launch { left.animateTo(tl, if (toRight) TrailSpring else LeadSpring) }
        scope.launch { right.animateTo(tr, if (toRight) LeadSpring else TrailSpring) }
    }
    // The tab changed by something other than a finger (keys, TalkBack, a notification), or the bar
    // was resized (rotation, font scale): the indicator goes there.
    LaunchedEffect(shownIndex, large, innerPx, n) { if (!pressed) glideTo(shownIndex, shownIndex) }

    fun itemAt(xInner: Float): Int {
        val e = edgesFor(latestWeights, innerPx)
        val x = xInner.coerceIn(0f, innerPx - 0.01f)
        var v = 0
        while (v < n - 1 && x >= e[v + 1]) v++
        return if (rtl) n - 1 - v else v
    }

    val onSelectNow by rememberUpdatedState(onSelect)
    fun activate(i: Int) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        shownIndex = i
        onSelectNow(i)
    }

    val capsule = CircleShape
    val colors = MaterialTheme.colorScheme
    val onIndicator = if (light) colors.onPrimaryContainer else colors.onSecondaryContainer
    val indicatorAtRest = colors.accentTint
    // Pressed: only the indicator changes (it darkens a little). The labels keep their colour, so
    // they stay readable at 4.5:1 for the whole gesture.
    val indicatorColor by animateColorAsState(
        if (pressed) lerp(indicatorAtRest, Color.Black, 0.14f) else indicatorAtRest,
        tween(Motion.SHORT, 0, Motion.EaseOutQuart), label = "navIndicator",
    )

    Box(
        modifier
            .padding(horizontal = FloatingBar.Margin)
            .padding(bottom = space.gap)
            .fillMaxWidth()
            .height(space.height)
            .semantics { isTraversalGroup = true; traversalIndex = 10f; contentDescription = sections }
            .floatingShadow(capsule)
            .background(colors.surfaceContainer, capsule)
            .clip(capsule)
            .pointerInput(n, rtl) {
                val pad = FloatingBar.Padding.toPx()
                val slop = 8.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (innerPx <= 0f) return@awaitEachGesture
                    down.consume()
                    pressed = true
                    var hover = itemAt(down.position.x - pad)
                    hovered = hover
                    glideTo(hover, shownIndex)
                    var cancelled = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val ch = event.changes.firstOrNull { it.id == down.id }
                        if (ch == null) { cancelled = true; break }
                        if (!ch.pressed) {
                            // A touch the system takes over (a gesture from the bottom edge) is
                            // reported as a release at the very same instant and place: not a tap.
                            cancelled = ch.uptimeMillis == ch.previousUptimeMillis
                            break
                        }
                        if (ch.isConsumed || ch.position.y < -slop) { cancelled = true; break }
                        val at = itemAt(ch.position.x - pad)
                        if (at != hover) {
                            hover = at
                            hovered = at
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            glideTo(at, shownIndex)
                        }
                        ch.consume()
                    }
                    pressed = false
                    hovered = -1
                    if (cancelled) {
                        glideTo(shownIndex, shownIndex)
                    } else {
                        activate(hover)
                        glideTo(hover, hover)
                    }
                }
            }
            .padding(FloatingBar.Padding),
    ) {
        Box(
            Modifier.fillMaxSize()
                .onSizeChanged { innerPx = it.width.toFloat() }
                .drawBehind {
                    val l = min(left.value, right.value)
                    val r = max(left.value, right.value)
                    if (r > l) drawRoundRect(indicatorColor, Offset(l, 0f), Size(r - l, size.height), CornerRadius(size.height / 2f))
                },
        ) {
            Row(Modifier.fillMaxSize()) {
                items.forEachIndexed { i, item ->
                    val current = i == (if (pressed && hovered >= 0) hovered else shownIndex)
                    NavCell(
                        item = item,
                        current = current,
                        selectedForSemantics = i == selectedIndex,
                        showLabel = !large || i == shownIndex,
                        large = large,
                        fontScale = fontScale,
                        onIndicator = onIndicator,
                        modifier = Modifier.weight(weights[i]).fillMaxHeight(),
                        onActivate = { activate(i) },
                    )
                }
            }
        }
    }
}

@Composable
private fun NavCell(
    item: FloatingNavItem,
    current: Boolean,
    selectedForSemantics: Boolean,
    showLabel: Boolean,
    large: Boolean,
    fontScale: Float,
    onIndicator: Color,
    modifier: Modifier,
    onActivate: () -> Unit,
) {
    val tint by animateColorAsState(
        if (current) onIndicator else MaterialTheme.colorScheme.onSurfaceVariant,
        tween(Motion.SHORT, 0, Motion.EaseOutQuart), label = "navTint",
    )
    var focused by remember { mutableStateOf(false) }
    val ring = MaterialTheme.colorScheme.primary
    Column(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .semantics(mergeDescendants = true) {
                role = Role.Tab
                selected = selectedForSemantics
                contentDescription = item.label
                onClick(label = item.label) { onActivate(); true }
            }
            .focusable()
            .onKeyEvent {
                val activates = it.key == Key.Enter || it.key == Key.NumPadEnter || it.key == Key.Spacebar || it.key == Key.DirectionCenter
                if (activates && it.type == KeyEventType.KeyUp) { onActivate(); true } else activates
            }
            // A visible focus ring, inside the capsule.
            .then(if (focused) Modifier.border(2.dp, ring, CircleShape) else Modifier),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CompositionLocalProvider(LocalContentColor provides tint) {
            Box(Modifier.size(24.dp).clearAndSetSemantics { }) { item.icon(current) }
            if (showLabel) {
                // 12sp, growing with the font scale up to 1.15 (a tab is 80dp wide). With large text
                // the open tab alone has a name, 16dp tall on screen whatever the scale.
                val sp = if (large) 16f / fontScale else 12f * min(fontScale, 1.15f) / fontScale
                val size = sp.sp
                LabelText(
                    item.label,
                    Modifier.padding(horizontal = 4.dp).clearAndSetSemantics { },
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = size, lineHeight = (sp * 1.2f).sp, letterSpacing = 0.sp,
                        fontWeight = if (current) FontWeight.Bold else FontWeight.SemiBold,
                    ),
                    color = { tint },
                )
            }
        }
    }
}
