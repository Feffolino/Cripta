package com.cripta.app.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.cripta.app.R
import com.cripta.app.data.db.FileEntity
import com.cripta.app.media.CompressChoice
import com.cripta.app.media.CompressLevel
import com.cripta.app.media.CompressLevels
import com.cripta.app.str
import com.cripta.app.ui.theme.CriptaIcons
import com.cripta.app.ui.theme.FigureStyle
import kotlin.math.abs
import kotlin.math.roundToInt

/** One video in the compression dialog; [sizing] is null when its length or pixels are not known (no estimate). */
class CompressVideo(val file: FileEntity, val sizing: CompressLevel.Item?)

/** The levels' names, in the order of [CompressLevels.all]. */
@Composable
private fun levelNames(): List<String> =
    listOf(str(R.string.compress_light), str(R.string.compress_balanced), str(R.string.compress_small))

/**
 * "Comprimi" on one or more videos: one slider, from more quality to smaller, of how much to reduce
 * them. The three [levels] are points on its track with their names under it: a tap on a name, or
 * a drag that stops close to a point, picks that level. With several videos a strip on top picks
 * what the slider changes: all of them, or one video, which then keeps its own size. The copy keeps
 * the original until the user answers what to do with it (the service asks at the end). [initial]
 * is the last choice used.
 */
@Composable
fun CompressDialog(
    videos: List<CompressVideo>,
    thumb: suspend (FileEntity) -> Bitmap?,
    initial: CompressChoice?,
    levels: CompressLevels,
    /** Each video's choice by file id, and the choice for all, which is remembered. */
    onConfirm: (choices: Map<String, CompressChoice>, forAll: CompressChoice) -> Unit,
    onDismiss: () -> Unit,
) {
    val hevc = remember { CompressLevel.hevcEncoderAvailable() }
    val names = levelNames()
    // How much each video is reduced, in percent.
    var all by remember { mutableIntStateOf(initial?.let { levels.reductionOf(it) } ?: levels.balanced) }
    val per = remember { mutableStateMapOf<String, Int>() }
    /** The video the slider changes; null: all of them. */
    var target by remember { mutableStateOf<String?>(null) }
    val many = videos.size > 1
    fun reductionOf(id: String): Int = per[id] ?: all
    val mixed = target == null && per.isNotEmpty()
    val current = target?.let { reductionOf(it) } ?: all
    fun label(r: Int): String = levels.all.indexOf(r).takeIf { it >= 0 }?.let { names[it] } ?: "−$r%"
    fun set(r: Int) {
        val t = target
        if (t == null) { all = r; per.clear() } else per[t] = r
    }

    // What the slider changes now, and what it would come to.
    val shown = target?.let { id -> videos.filter { it.file.id == id } } ?: videos
    val sizes = shown.mapNotNull { v -> v.sizing?.let { it to CompressLevels.choice(reductionOf(v.file.id)) } }
    val before = sizes.sumOf { it.first.sizeBytes }
    val after = sizes.sumOf { (item, c) -> minOf(c.estimateBytes(item, hevc), item.sizeBytes) }
    val worth = sizes.isNotEmpty() && before > 0 && after <= before * CompressLevel.MIN_GAIN

    CriptaAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str(if (many) R.string.compress_q_many else R.string.compress_q)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    str(R.string.compress_keeps_original),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (many) {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 16.dp).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        StripItem(
                            selected = target == null, changed = false,
                            caption = if (mixed) str(R.string.compress_mixed) else label(all),
                            onClick = { target = null },
                        ) {
                            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                                Text(str(R.string.compress_all), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        videos.forEach { v ->
                            StripItem(
                                selected = target == v.file.id, changed = per.containsKey(v.file.id),
                                caption = formatBytes(v.file.sizeBytes), description = v.file.originalName,
                                onClick = { target = v.file.id },
                            ) {
                                MediaThumb(v.file, thumb, Modifier.fillMaxSize(), showFavoriteBadge = false, shape = RoundedCornerShape(0.dp))
                            }
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().padding(top = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        when {
                            sizes.isEmpty() || before <= 0 -> label(current)
                            !worth -> str(R.string.compress_estimate_none)
                            else -> "≈ ${formatBytes(after)}"
                        },
                        style = FigureStyle, color = MaterialTheme.colorScheme.onSurface,
                    )
                    val from = str(R.string.compress_from, formatBytes(if (before > 0) before else shown.sumOf { it.file.sizeBytes }))
                    val saved = if (worth) ((1 - after.toDouble() / before) * 100).toInt() else if (sizes.isEmpty()) current else null
                    Text(
                        from + (saved?.let { " · −$it%" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Row(Modifier.fillMaxWidth().padding(top = 20.dp)) {
                    Text(str(R.string.compress_more_quality), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Text(str(R.string.compress_smaller), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LevelSlider(
                    value = current, levels = levels, faded = mixed, stateText = label(current),
                    onChange = { raw ->
                        // Close to a level: that level, so a drag that stops on a point picks it.
                        set(levels.all.firstOrNull { abs(it - raw) <= SNAP } ?: raw)
                    },
                )
                val on = if (mixed) -1 else levels.all.indexOf(current)
                LevelLabels(levels, names, selected = on, inset = ThumbSize / 2, onPick = { set(levels.all[it]) })
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(videos.associate { it.file.id to CompressLevels.choice(reductionOf(it.file.id)) }, CompressLevels.choice(all))
            }) {
                ButtonText(str(R.string.compress_video))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { ButtonText(str(R.string.cancel)) } },
    )
}

/** How close (in percent) a drag must stop to a level to pick it instead of a size of its own. */
private const val SNAP = 2

private val ThumbSize = 24.dp
private val StripShape = RoundedCornerShape(16.dp)

private fun fraction(v: Int): Float = (v - CompressLevels.MIN).toFloat() / (CompressLevels.MAX - CompressLevels.MIN)

/**
 * The slider of how much to reduce, [value] in percent: its track shows each level as a point, and
 * the part up to the thumb in the accent. [faded]: several videos with different sizes, the thumb
 * stands for their total.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LevelSlider(value: Int, levels: CompressLevels, faded: Boolean, stateText: String, onChange: (Int) -> Unit) {
    val howMuch = str(R.string.compress_how_much)
    val primary = MaterialTheme.colorScheme.primary
    Slider(
        value = value.toFloat(),
        onValueChange = { onChange(it.roundToInt()) },
        valueRange = CompressLevels.MIN.toFloat()..CompressLevels.MAX.toFloat(),
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = howMuch; stateDescription = stateText },
        thumb = {
            Box(Modifier.size(ThumbSize).graphicsLayer { alpha = if (faded) 0.6f else 1f }.background(primary, CircleShape))
        },
        track = { state ->
            LevelTrack(
                levels = levels,
                filled = fraction(state.value.roundToInt()),
                trackColor = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    )
}

/**
 * A bar with each level as a short line across it. [filled] (0 to 1): the part of the bar in the
 * accent, where the lines take the colour on the accent; null: no fill, the lines in the accent.
 */
@Composable
private fun LevelTrack(levels: CompressLevels, filled: Float?, trackColor: Color, modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    val outline = MaterialTheme.colorScheme.outline
    Canvas(modifier.height(16.dp)) {
        val rtl = layoutDirection == LayoutDirection.Rtl
        fun x(f: Float) = if (rtl) size.width * (1 - f) else size.width * f
        val bar = 8.dp.toPx()
        val top = (size.height - bar) / 2
        val round = CornerRadius(bar / 2)
        drawRoundRect(trackColor, Offset(0f, top), Size(size.width, bar), round)
        if (filled != null && filled > 0f) {
            val end = x(filled)
            drawRoundRect(primary, Offset(minOf(x(0f), end), top), Size(abs(end - x(0f)), bar), round)
        }
        val tick = 4.dp.toPx()
        levels.all.forEach { v ->
            val f = fraction(v)
            val color = when {
                filled == null -> primary
                f <= filled -> onPrimary
                else -> outline
            }
            drawRoundRect(color, Offset(x(f) - tick / 2, 0f), Size(tick, size.height), CornerRadius(tick / 2))
        }
    }
}

/**
 * The levels' names and percentages under a bar, each centred on its point ([inset] in from each
 * end, where the bar's points start and stop). Labels too close to fit are pushed apart, never on
 * top of each other ([CompressLevels.placeLabels]). [selected] in the accent; [onPick]: a tap
 * picks that level (null: labels only).
 */
@Composable
private fun LevelLabels(levels: CompressLevels, names: List<String>, selected: Int, inset: Dp, onPick: ((Int) -> Unit)?) {
    Layout(
        content = {
            levels.all.forEachIndexed { i, v ->
                val on = i == selected
                Column(
                    Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp))
                        .then(if (onPick != null) Modifier.selectable(selected = on, role = Role.RadioButton, onClick = { onPick(i) }) else Modifier)
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(names[i], style = MaterialTheme.typography.labelMedium, maxLines = 1,
                        color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    Text("−$v%", style = MaterialTheme.typography.bodySmall, maxLines = 1,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(Constraints(maxWidth = constraints.maxWidth)) }
        val width = constraints.maxWidth
        val pad = inset.roundToPx()
        val centers = levels.all.map { pad + fraction(it) * (width - 2 * pad) }
        val starts = CompressLevels.placeLabels(centers, placeables.map { it.width }, width, 4.dp.roundToPx())
        layout(width, placeables.maxOf { it.height }) {
            // placeRelative: mirrored with the slider in right-to-left languages.
            placeables.forEachIndexed { i, p -> p.placeRelative(starts[i], 0) }
        }
    }
}

/**
 * Settings › Import e conversione › Compressione video: the three levels on a bar, then each with
 * − and + buttons ([CompressLevels.STEP] at a time; a level pushes its neighbours to stay in order).
 */
@Composable
fun CompressLevelsEditor(levels: CompressLevels, onChange: (CompressLevels) -> Unit) {
    val names = levelNames()
    Column(Modifier.fillMaxWidth()) {
        LevelTrack(levels, filled = null, trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        LevelLabels(levels, names, selected = -1, inset = 0.dp, onPick = null)
        levels.all.forEachIndexed { i, v ->
            val less = levels.with(i, v - CompressLevels.STEP)
            val more = levels.with(i, v + CompressLevels.STEP)
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(names[i], style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                StepButton(CriptaIcons.Remove, str(R.string.compress_level_less, names[i]), less) { onChange(it) }
                Text("−$v%", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center, modifier = Modifier.width(56.dp))
                StepButton(CriptaIcons.Add, str(R.string.compress_level_more, names[i]), more) { onChange(it) }
            }
        }
    }
}

/** A round tonal − or + button; [next] is what it sets, null when that is not possible (disabled). */
@Composable
private fun StepButton(icon: ImageVector, description: String, next: CompressLevels?, onClick: (CompressLevels) -> Unit) {
    val enabled = next != null
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(enabled = enabled, role = Role.Button) { next?.let(onClick) }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f), modifier = Modifier.size(20.dp))
    }
}

/** One place in the strip ("Tutti" or a video): a ring when it is what the slider changes, a dot when the video has its own size. */
@Composable
private fun StripItem(
    selected: Boolean,
    changed: Boolean,
    caption: String,
    onClick: () -> Unit,
    description: String? = null,
    content: @Composable () -> Unit,
) {
    Column(
        Modifier.width(72.dp).clip(RoundedCornerShape(18.dp))
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .then(if (description != null) Modifier.semantics { contentDescription = "$description, $caption" } else Modifier)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(68.dp)
                .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(19.dp)) else Modifier)
                .padding(4.dp),
        ) {
            Box(Modifier.fillMaxSize().clip(StripShape)) { content() }
            if (changed) Box(
                Modifier.align(Alignment.TopEnd).padding(4.dp).size(10.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape).padding(2.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
            )
        }
        Text(
            caption, style = MaterialTheme.typography.labelMedium, maxLines = 1,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
