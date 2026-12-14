package com.cripta.app.ui.components

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import com.cripta.app.R
import com.cripta.app.str

import com.cripta.app.ui.theme.CriptaIcons
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cripta.app.data.VaultRepository
import com.cripta.app.data.db.FileEntity
import com.cripta.app.ui.theme.CoverShape

const val MIME_NOTE = "text/cripta-note"

private val sizeUnits = arrayOf("B", "KB", "MB", "GB", "TB")

/** Human-readable byte size, e.g. "3.1 MB" (the space is a no-break one). */
fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return String.format(com.cripta.app.Strings.locale, "%d\u00A0B", 0)
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024.0 && unit < sizeUnits.size - 1) { value /= 1024.0; unit++ }
    // Just under a unit (1 048 575 B = 1023.999 KB) one decimal rounds to "1024.0 KB": the next one.
    if (unit in 1 until sizeUnits.size - 1 && Math.round(value * 10) >= 10240) { value /= 1024.0; unit++ }
    // A no-break space: the number never ends a line without its unit (see WholeWords.kt).
    val pattern = if (unit == 0) "%.0f\u00A0%s" else "%.1f\u00A0%s"
    return String.format(com.cripta.app.Strings.locale, pattern, value, sizeUnits[unit])
}

/** Media duration as "m:ss" or "h:mm:ss"; null when unknown/not applicable. */
fun formatDuration(ms: Long?): String? {
    if (ms == null || ms <= 0) return null
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) String.format(com.cripta.app.Strings.locale, "%d:%02d:%02d", h, m, s)
    else String.format(com.cripta.app.Strings.locale, "%d:%02d", m, s)
}

/**
 * Caption line for a media item: "1:23 · 3.1 MB" for timed media, otherwise just the size.
 * [withDuration] false where the cover already carries the length badge.
 */
fun fileMeta(file: FileEntity, withDuration: Boolean = true): String {
    val size = formatBytes(file.sizeBytes)
    val dur = if (withDuration) formatDuration(file.durationMs) else null
    return if (dur != null) "$dur · $size" else size
}

fun typeIconFor(mime: String): ImageVector = when {
    VaultRepository.isImage(mime) -> CriptaIcons.Image
    VaultRepository.isVideo(mime) -> CriptaIcons.Movie
    VaultRepository.isNote(mime) -> CriptaIcons.Description
    mime == "application/pdf" -> CriptaIcons.PictureAsPdf
    else -> CriptaIcons.InsertDriveFile
}

/**
 * Rounded cover with type/favorite/selection marks. Reusable across screens. The cover is
 * decorative (no content description): the cell around it carries the file name as text.
 */
@Composable
fun MediaThumb(
    file: FileEntity,
    thumb: suspend (FileEntity) -> Bitmap?,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    coverVersion: Int = 0,
    selectionMode: Boolean = false,
    /** false where the screen draws its own star (Preferiti's remove button). */
    showFavoriteBadge: Boolean = true,
    shape: Shape = CoverShape,
) {
    // Keyed on the file: a slot reused for another file (a list without keys) started from the
    // previous file's cover and showed it until the new one came.
    val bmp by key(file.id) { produceState<Bitmap?>(initialValue = null, coverVersion) { value = thumb(file) } }
    val icon = typeIconFor(file.mimeType)
    val isVideo = VaultRepository.isVideo(file.mimeType)
    SelectableThumbFrame(
        selected = selected,
        shape = shape,
        modifier = modifier,
        overlay = { CornerSelectionCheck(selected, selectionMode, size = 24.dp) },
    ) {
        CoverPlaceholderBackground()
        ThumbCrossfade(bmp, contentDescription = null, modifier = Modifier.fillMaxSize()) {
            CoverPlaceholder(icon, 28.dp)
        }
        if (isVideo) CoverPlayMark(Modifier.align(Alignment.Center))
        AnimatedCoverStar(file.isFavorite && showFavoriteBadge, Modifier.align(Alignment.TopStart).padding(8.dp))
    }
}

/** Neutral tile behind a cover while it loads (and around images with transparency). */
@Composable
fun CoverPlaceholderBackground() {
    Box(Modifier.fillMaxSize().background(LocalTileContainer.current ?: MaterialTheme.colorScheme.surfaceContainer))
}

/** A cover without an image: the file type's icon on the neutral tile. */
@Composable
fun CoverPlaceholder(icon: ImageVector, size: Dp) {
    Box(Modifier.fillMaxSize().background(LocalTileContainer.current ?: MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(size))
    }
}

/** Short text on a cover (a video's length): white on the dark glass, round. */
@Composable
fun CoverBadge(text: String, modifier: Modifier = Modifier) {
    Box(modifier.heightIn(min = 22.dp).clip(CircleShape).background(OnImageGlass).padding(horizontal = 8.dp, vertical = 2.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = Color.White, maxLines = 1)
    }
}

/** The favourite star on a cover, on the dark glass so it reads on light pictures too. */
@Composable
fun CoverStar(modifier: Modifier = Modifier, size: Dp = 28.dp, description: String? = str(R.string.favorite)) {
    // DS `cr-glass--round` 28dp with an 18dp filled star.
    Box(modifier.size(size).clip(CircleShape).background(OnImageGlass), contentAlignment = Alignment.Center) {
        Icon(CriptaIcons.Star, description, tint = com.cripta.app.ui.theme.Favorite, modifier = Modifier.size(size * 0.64f))
    }
}

/**
 * [CoverStar] that comes and goes: made a favourite while on screen, it grows in from 0.7 on the
 * quint ease-out; a cover that opens (or scrolls in) already starred shows it as is.
 */
@Composable
fun AnimatedCoverStar(visible: Boolean, modifier: Modifier = Modifier, size: Dp = 28.dp) {
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = androidx.compose.animation.scaleIn(com.cripta.app.ui.theme.Motion.enter(com.cripta.app.ui.theme.Motion.LONG), initialScale = 0.7f) +
            androidx.compose.animation.fadeIn(com.cripta.app.ui.theme.Motion.enter(com.cripta.app.ui.theme.Motion.SHORT)),
        exit = androidx.compose.animation.scaleOut(com.cripta.app.ui.theme.Motion.exit(com.cripta.app.ui.theme.Motion.SHORT), targetScale = 0.7f) +
            androidx.compose.animation.fadeOut(com.cripta.app.ui.theme.Motion.exit(com.cripta.app.ui.theme.Motion.SHORT)),
    ) { CoverStar(size = size) }
}

/** "This is a video" mark in the middle of a cover, when no length badge says it already. */
@Composable
fun CoverPlayMark(modifier: Modifier = Modifier, size: Dp = 34.dp) {
    Box(modifier.size(size).clip(CircleShape).background(OnImageGlass), contentAlignment = Alignment.Center) {
        Icon(CriptaIcons.PlayArrow, str(R.string.video), tint = Color.White, modifier = Modifier.size(size * 0.62f))
    }
}

/**
 * A folder's sign, never on a disc: its [icon] (an emoji) alone, or the [emoji] of an older vault
 * (until it is turned into an icon); otherwise the folder symbol in the mark tone of its [color]
 * (the accent without one). [open]: the folder symbol drawn open (a drag hovering it).
 */
@Composable
fun FolderGlyph(color: Int?, icon: String?, emoji: String?, size: Dp, open: Boolean = false) {
    val resolved = com.cripta.app.ui.tagicons.rememberResolvedTagIcon(icon)
    val vector = com.cripta.app.ui.tagicons.rememberTagIcon(resolved)
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (resolved != null) {
            // Blank for the frame it takes to build, rather than flashing the folder symbol.
            if (vector != null) Icon(vector, null, tint = Color.Unspecified, modifier = Modifier.matchParentSize())
        } else if (!emoji.isNullOrBlank()) {
            // Sized in dp (not scaled by the user's font size) so the emoji always fits its box.
            val emojiSize = with(LocalDensity.current) { (size * 0.82f).toSp() }
            Text(emoji, fontSize = emojiSize, lineHeight = emojiSize, maxLines = 1, softWrap = false)
        } else {
            // The tones only for the folder symbol: an icon or an emoji does not use them.
            val tones = com.cripta.app.ui.theme.rememberTagTones(color?.let { Color(it) }, colored = true)
            Icon(if (open) CriptaIcons.FolderOpen else CriptaIcons.Folder, null, tint = tones.mark, modifier = Modifier.matchParentSize())
        }
    }
}

/** App logo + title, for the top bar of the main screens. Kept identical across every screen so
 *  the logo is the same size everywhere and the bar stays compact. A title too long for the bar
 *  (a folder's name) glides sideways so it can be read whole; with animations off it is cut. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun HeaderTitle(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        // DS: the keyhole mark in accent, 28dp, beside the headline.
        Icon(
            painterResource(com.cripta.app.R.drawable.ic_cripta_logo),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(28.dp),
        )
        val glide = com.cripta.app.ui.theme.animationsEnabled()
        val fontScale = LocalDensity.current.fontScale
        if (com.cripta.app.ui.FloatingBar.isLargeText(fontScale)) {
            // Large text: up to two lines, between words, on a size that grows at most 1.3 times; a
            // word that still does not fit steps down to 70% of it before it is cut, so the title is
            // never a letter and "…".
            val base = MaterialTheme.typography.headlineSmall
            val sp = base.fontSize.value * 1.3f / fontScale
            WholeWordText(
                text,
                Modifier.weight(1f, fill = false).semantics { heading() }.padding(start = 12.dp),
                style = base.copy(fontSize = sp.sp, lineHeight = (base.lineHeight.value * 1.3f / fontScale).sp),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                minScale = 0.7f,
            )
        } else Text(text, maxLines = 1, overflow = if (glide) TextOverflow.Clip else TextOverflow.Ellipsis,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() }.padding(start = 12.dp).then(
                if (glide) Modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1200, repeatDelayMillis = 2000)
                else Modifier,
            ))
    }
}

/** Square thumbnail + caption used in shelves and favorite grids. */
@Composable
fun MediaThumbCell(
    file: FileEntity,
    thumb: suspend (FileEntity) -> Bitmap?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    coverVersion: Int = 0,
    showFavoriteBadge: Boolean = true,
) {
    Column(modifier.clip(CoverShape).clickable(onClickLabel = str(R.string.open), onClick = onClick).padding(bottom = 6.dp)) {
        MediaThumb(file, thumb, Modifier.fillMaxWidth().aspectRatio(1f), coverVersion = coverVersion,
            showFavoriteBadge = showFavoriteBadge)
        Text(file.originalName, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp, start = 2.dp))
        Text(fileMeta(file), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 2.dp))
    }
}

/** Title of a pushed page (an open folder): DS `title-lg`, one line. */
@Composable
fun PageTitle(text: String) {
    Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.semantics { heading() })
}
