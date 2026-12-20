package com.cripta.app.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.cripta.app.R
import com.cripta.app.data.db.FileEntity
import com.cripta.app.media.CompressChoice
import com.cripta.app.media.CompressLevel
import com.cripta.app.str
import com.cripta.app.ui.theme.FigureStyle
import kotlin.math.abs
import kotlin.math.roundToInt

/** One video in the compression dialog; [sizing] is null when its length or pixels are not known (no estimate). */
class CompressVideo(val file: FileEntity, val sizing: CompressLevel.Item?)

/**
 * "Comprimi" on one or more videos: one slider from more quality to smaller, with the three levels
 * as marks on it (a tap on a mark, or a drag that stops on it, picks the level; anywhere else is a
 * custom size). With several videos a strip on top picks what the slider changes: all of them, or
 * one video, which then keeps its own choice. The copy keeps the original until the user answers
 * what to do with it (the service asks at the end). [initial] and [initialPercent] are the last
 * ones used.
 */
@Composable
fun CompressDialog(
    videos: List<CompressVideo>,
    thumb: suspend (FileEntity) -> Bitmap?,
    initial: CompressChoice?,
    initialPercent: Int,
    /** Each video's choice by file id, the choice for all and the last custom size: the last two are remembered. */
    onConfirm: (choices: Map<String, CompressChoice>, forAll: CompressChoice, percent: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val hevc = remember { CompressLevel.hevcEncoderAvailable() }
    var all by remember { mutableStateOf(initial ?: CompressChoice.Preset(CompressLevel.BALANCED)) }
    var percent by remember {
        mutableIntStateOf(((initial as? CompressChoice.Custom)?.keepPercent ?: initialPercent)
            .coerceIn(CompressChoice.MIN_PERCENT, CompressChoice.MAX_PERCENT))
    }
    val per = remember { mutableStateMapOf<String, CompressChoice>() }
    /** The video the slider changes; null: all of them. */
    var target by remember { mutableStateOf<String?>(null) }
    val many = videos.size > 1
    fun choiceOf(id: String): CompressChoice = per[id] ?: all
    val mixed = target == null && per.isNotEmpty()
    val current = target?.let { choiceOf(it) } ?: all

    val marks = listOf(
        Mark(CompressLevel.LIGHT, str(R.string.compress_light), "1080p", 0.25f),
        Mark(CompressLevel.BALANCED, str(R.string.compress_balanced), "720p", 0.6f),
        Mark(CompressLevel.SMALL, str(R.string.compress_small), "480p", 0.85f),
    )
    fun position(c: CompressChoice): Float = when (c) {
        is CompressChoice.Preset -> marks.first { it.level == c.level }.at
        is CompressChoice.Custom -> (CompressChoice.MAX_PERCENT - c.keepPercent).toFloat() / (CompressChoice.MAX_PERCENT - CompressChoice.MIN_PERCENT)
    }
    fun label(c: CompressChoice): String = when (c) {
        is CompressChoice.Preset -> marks.first { it.level == c.level }.name
        is CompressChoice.Custom -> "${c.keepPercent}%"
    }
    fun set(c: CompressChoice) {
        if (c is CompressChoice.Custom) percent = c.keepPercent
        val t = target
        if (t == null) { all = c; per.clear() } else per[t] = c
    }

    // What the slider changes now, and what it would come to.
    val shown = target?.let { id -> videos.filter { it.file.id == id } } ?: videos
    val sizes = shown.mapNotNull { v -> v.sizing?.let { it to choiceOf(v.file.id) } }
    val before = sizes.sumOf { it.first.sizeBytes }
    val after = sizes.sumOf { (item, c) -> minOf(c.estimateBytes(item, hevc), item.sizeBytes) }
    val worth = sizes.isNotEmpty() && before > 0 && after <= before * CompressLevel.MIN_GAIN
    // The size the frame comes to: a level names its own; a custom size on one known video, its plan.
    val resolution = when {
        mixed -> null
        current is CompressChoice.Preset -> marks.first { it.level == (current as CompressChoice.Preset).level }.res
        shown.size == 1 -> shown[0].sizing?.let { item ->
            "${current.plan(item, hevc).shortSide ?: minOf(item.width, item.height)}p"
        }
        else -> null
    }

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
                    val saved = if (worth) " · −${((1 - after.toDouble() / before) * 100).toInt()}%" else ""
                    Text(
                        from + saved + (resolution?.let { " · $it" } ?: ""),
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
                val howMuch = str(R.string.compress_how_much)
                val state = label(current)
                Slider(
                    value = position(current),
                    onValueChange = { s ->
                        // Close to a mark: that level, so a drag that stops on one picks it.
                        val near = marks.firstOrNull { abs(it.at - s) < SNAP }
                        set(near?.let { CompressChoice.Preset(it.level) } ?: CompressChoice.Custom(
                            (CompressChoice.MAX_PERCENT - s * (CompressChoice.MAX_PERCENT - CompressChoice.MIN_PERCENT)).roundToInt()
                                .coerceIn(CompressChoice.MIN_PERCENT, CompressChoice.MAX_PERCENT)))
                    },
                    modifier = Modifier.semantics { contentDescription = howMuch; stateDescription = state },
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = MaterialTheme.colorScheme.surface,
                    ),
                )
                // The levels under the track, each centred on its own place on it.
                Box(Modifier.fillMaxWidth().height(48.dp)) {
                    marks.forEach { m ->
                        val on = !mixed && (current as? CompressChoice.Preset)?.level == m.level
                        val color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        Box(
                            Modifier
                                .layout { measurable, constraints ->
                                    val p = measurable.measure(constraints.copy(minWidth = 0))
                                    val x = (constraints.maxWidth * m.at - p.width / 2f).roundToInt()
                                        .coerceIn(0, (constraints.maxWidth - p.width).coerceAtLeast(0))
                                    layout(constraints.maxWidth, p.height) { p.place(x, 0) }
                                }
                                .height(48.dp).clip(CircleShape)
                                .selectable(selected = on, role = Role.RadioButton, onClick = { set(CompressChoice.Preset(m.level)) })
                                .padding(horizontal = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                m.name, style = MaterialTheme.typography.labelMedium, color = color,
                                textDecoration = if (on) TextDecoration.Underline else null,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(videos.associate { it.file.id to choiceOf(it.file.id) }, all, percent) }) {
                ButtonText(str(R.string.compress_video))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { ButtonText(str(R.string.cancel)) } },
    )
}

/** A level on the slider: its place on the track ([at], 0 = most quality) and the short side it squeezes to. */
private class Mark(val level: CompressLevel, val name: String, val res: String, val at: Float)

/** How close to a mark a drag must stop to pick that level instead of a custom size. */
private const val SNAP = 0.03f

private val StripShape = RoundedCornerShape(16.dp)

/** One place in the strip ("Tutti" or a video): a ring when it is what the slider changes, a dot when the video has its own choice. */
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
