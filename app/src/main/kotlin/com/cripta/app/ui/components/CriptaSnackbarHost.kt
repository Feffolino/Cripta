package com.cripta.app.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.cripta.app.R
import com.cripta.app.str
import com.cripta.app.ui.LocalFloatingBar
import com.cripta.app.ui.theme.CriptaIcons
import com.cripta.app.ui.theme.RadiusMd

/**
 * The one host of the app's notices ("3 file spostati", with their Annulla). 16dp from the sides
 * (the snackbar carries 12dp of its own) and as wide as the screen up to 560dp, as tall as its
 * text. On the main tabs it sits 16dp above the floating bar, the same step as everything else
 * that floats; a screen with buttons floating there lifts them by this host's height (see the vault).
 * [onHeight] gets the height of the notice itself (0 when none), measured inside the clearance under
 * it: measured outside, the clearance alone counted and the buttons were always lifted by it.
 */
@Composable
fun CriptaSnackbarHost(notices: Notices, modifier: Modifier = Modifier, onHeight: (Int) -> Unit = {}) {
    val bar = LocalFloatingBar.current
    SnackbarHost(
        notices.host,
        modifier.widthIn(max = 560.dp).padding(horizontal = 4.dp).padding(bottom = bar.top + 4.dp).onSizeChanged { onHeight(it.height) },
    ) { data -> CriptaSnackbar(data) }
}

/**
 * One notice: its text, then its action (Annulla) and the close cross at the end. Laid out as a
 * plain row: Material's own snackbar, filling the width with a cross and no action, drew the cross
 * at the start, on top of the text.
 */
@Composable
private fun CriptaSnackbar(data: SnackbarData) {
    val v = data.visuals
    val trailing = v.actionLabel != null || v.withDismissAction
    Surface(
        Modifier.fillMaxWidth().padding(12.dp),
        shape = RadiusMd,
        color = SnackbarDefaults.color,
        contentColor = SnackbarDefaults.contentColor,
        shadowElevation = 6.dp,
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(start = 16.dp, end = if (trailing) 4.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                v.message, style = MaterialTheme.typography.bodyMedium,
                // A sum changes the text of the notice on screen: TalkBack reads the new one.
                modifier = Modifier.weight(1f).padding(vertical = 14.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
            v.actionLabel?.let { label ->
                TextButton(onClick = { data.performAction() }) { ButtonText(label, color = SnackbarDefaults.actionColor) }
            }
            if (v.withDismissAction) {
                IconButton(onClick = { data.dismiss() }) {
                    Icon(CriptaIcons.Close, str(R.string.close), tint = SnackbarDefaults.dismissActionContentColor,
                        modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}
