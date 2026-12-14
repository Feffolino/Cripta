// Cripta — words never split.
//
// Android breaks a word letter by letter whenever that single word is wider than its line
// (Compose inherits this from StaticLayout). LineBreak and Hyphens cannot stop it, because they only
// choose *where between words* to break. This file is the one place that prevents it:
//
//   1. Typography.wholeWords()   theme-wide: titles and body break between words, no hyphens.
//   2. WholeWordText             drop-in for Text: shrinks a little, then ellipsizes the one word
//                                that still cannot fit, so the layout never has to split it.
//   3. LabelText                 one-line labels (buttons, chips, tabs, nav): shrink, then ellipsis.
//   4. ButtonRowOrColumn         buttons side by side when their labels fit, stacked when not.
//   5. joinUnits() / breakableName()   string helpers for "21 g" and long file names.
//   6. TextLayoutResult.splitsAWord()  a check for UI tests at font scale 2.0.
//
// Copy it into the app (and into Cripta) and use these instead of bare Text where text is short
// and space is tight. Requires Compose Foundation 1.8+ (BasicText autoSize).

package com.cripta.app.ui.components

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp

// ---------------------------------------------------------------------------------------------
// 1. Theme-wide defaults. In the theme: MaterialTheme(typography = PulseTypography.wholeWords())
// ---------------------------------------------------------------------------------------------

private fun TextStyle.titleBreaks() = copy(lineBreak = LineBreak.Heading, hyphens = Hyphens.None)
private fun TextStyle.bodyBreaks() = copy(lineBreak = LineBreak.Paragraph, hyphens = Hyphens.None)
private fun TextStyle.labelBreaks() = copy(lineBreak = LineBreak.Simple, hyphens = Hyphens.None)

fun Typography.wholeWords(): Typography = copy(
    displayLarge = displayLarge.titleBreaks(),
    displayMedium = displayMedium.titleBreaks(),
    displaySmall = displaySmall.titleBreaks(),
    headlineLarge = headlineLarge.titleBreaks(),
    headlineMedium = headlineMedium.titleBreaks(),
    headlineSmall = headlineSmall.titleBreaks(),
    titleLarge = titleLarge.titleBreaks(),
    titleMedium = titleMedium.titleBreaks(),
    titleSmall = titleSmall.titleBreaks(),
    bodyLarge = bodyLarge.bodyBreaks(),
    bodyMedium = bodyMedium.bodyBreaks(),
    bodySmall = bodySmall.bodyBreaks(),
    labelLarge = labelLarge.labelBreaks(),
    labelMedium = labelMedium.labelBreaks(),
    labelSmall = labelSmall.labelBreaks(),
)

// ---------------------------------------------------------------------------------------------
// 2. WholeWordText: multi-line text that can never split a word.
// ---------------------------------------------------------------------------------------------

/**
 * Like Text, but no word is ever broken across lines.
 *
 * It measures every word against the width it gets. If one is too wide, the font steps down
 * (to [minScale] of its size at most). If a word still does not fit, that word alone is cut
 * with "…", so the layout never has to split it. Short, normal text is drawn exactly as Text would.
 */
@Composable
fun WholeWordText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    minScale: Float = 0.85f,
) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val maxWidth = constraints.maxWidth
        val base = style.withSize()
        val (shown, shownStyle) = remember(text, base, maxWidth, minScale) {
            if (maxWidth == Constraints.Infinity) return@remember text to base
            val words = text.split(' ', '\n', '​').filter { it.isNotEmpty() }.distinct()
            fun widest(s: TextStyle) =
                words.maxOfOrNull { measurer.measure(it, s, maxLines = 1, softWrap = false).size.width } ?: 0

            // Step the size down 5% at a time until the widest word fits, or we reach minScale.
            var scale = 1f
            var s = base
            while (widest(s) > maxWidth && scale - 0.05f >= minScale - 0.001f) {
                scale -= 0.05f
                s = base.copy(fontSize = base.fontSize * scale)
            }
            if (widest(s) <= maxWidth) return@remember text to s

            // Still too wide: cut only the words that do not fit, each with an ellipsis.
            var out = text
            for (w in words) {
                if (measurer.measure(w, s, maxLines = 1, softWrap = false).size.width <= maxWidth) continue
                var cut = w
                while (cut.length > 1 &&
                    measurer.measure("$cut…", s, maxLines = 1, softWrap = false).size.width > maxWidth
                ) cut = cut.dropLast(1)
                out = out.replace(w, "$cut…")
            }
            out to s
        }
        BasicText(
            text = shown,
            style = if (color.isSpecified) shownStyle.copy(color = color) else shownStyle,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// 3. LabelText: one line, shrinks to 85%, then ellipsis. For buttons, chips, tabs, nav, pills.
// ---------------------------------------------------------------------------------------------

@Composable
fun LabelText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: ColorProducer? = null,
    minScale: Float = 0.85f,
    /** The finished layout: a test reads [TextLayoutResult.hasVisualOverflow] to see the name was cut. */
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) {
    val base = style.withSize()
    BasicText(
        text = text,
        modifier = modifier,
        style = base,
        color = color,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = onTextLayout,
        autoSize = TextAutoSize.StepBased(
            minFontSize = base.fontSize * minScale,
            maxFontSize = base.fontSize,
            stepSize = 0.5.sp,
        ),
    )
}

// ---------------------------------------------------------------------------------------------
// 4. ButtonRowOrColumn: equal-width row while every label fits; a column otherwise.
// ---------------------------------------------------------------------------------------------

/**
 * Lays its children (buttons) out in one row with equal widths when each one's natural width
 * fits its share; otherwise stacks them full width. A label is never squeezed, so it never wraps.
 */
@Composable
fun ButtonRowOrColumn(
    modifier: Modifier = Modifier,
    spacing: Dp = 8.dp,
    content: @Composable () -> Unit,
) {
    Layout(content, modifier) { measurables, constraints ->
        val gap = spacing.roundToPx()
        val n = measurables.size
        if (n == 0) return@Layout layout(0, 0) {}
        val width = constraints.maxWidth
        val natural = measurables.map { it.maxIntrinsicWidth(constraints.maxHeight) }
        val share = (width - gap * (n - 1)) / n
        val asRow = constraints.hasBoundedWidth && natural.all { it <= share }

        if (asRow) {
            val placeables = measurables.map { it.measure(Constraints.fixedWidth(share)) }
            val h = placeables.maxOf { it.height }
            layout(width, h) {
                var x = 0
                placeables.forEach { it.placeRelative(x, (h - it.height) / 2); x += share + gap }
            }
        } else {
            val placeables = measurables.map {
                it.measure(constraints.copy(minWidth = if (constraints.hasBoundedWidth) width else 0, minHeight = 0))
            }
            val h = placeables.sumOf { it.height } + gap * (n - 1)
            layout(placeables.maxOf { it.width }, h) {
                var y = 0
                placeables.forEach { it.placeRelative(0, y); y += it.height + gap }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 5. Strings: numbers keep their unit; long names may break only at separators.
// ---------------------------------------------------------------------------------------------

private val unitSpace =
    Regex("""(?<=[\d~]) (?=(?:g|kg|h|min|s|mm|cm|KB|MB|GB|TB|€|%|°C)(?![\p{L}\d]))""")

/** "21 g" → "21 g": a number never ends a line without its unit. Apply when formatting. */
fun String.joinUnits(): String = replace(unitSpace, " ")

private val separators = Regex("""([_\-./\\])""")

/** "cilindro_plate(02)_PLA.gcode" may break after _ - . / \ only, never inside a word. */
fun String.breakableName(): String = replace(separators, "$1​")

// ---------------------------------------------------------------------------------------------
// 6. Test helper: fail a screenshot / UI test if any line ends inside a word.
// ---------------------------------------------------------------------------------------------

/**
 * True when a line ends between two letters or digits of the same word. Use it from
 * onTextLayout in a test that runs every screen at 320dp and 360dp wide, font scale 1.0 and 2.0.
 */
fun TextLayoutResult.splitsAWord(): Boolean {
    val text = layoutInput.text.text
    for (line in 0 until lineCount - 1) {
        val end = getLineEnd(line, visibleEnd = false)
        if (end <= 0 || end >= text.length) continue
        val before = text[end - 1]
        val after = text[end]
        if (before.isLetterOrDigit() && after.isLetterOrDigit()) return true
    }
    return false
}

private fun TextStyle.withSize(): TextStyle =
    if (fontSize.isSpecified) this else copy(fontSize = 14.sp)

private operator fun TextUnit.times(f: Float): TextUnit = (value * f).sp
