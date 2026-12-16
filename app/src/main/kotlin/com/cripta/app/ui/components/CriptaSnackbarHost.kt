package com.cripta.app.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import com.cripta.app.ui.LocalFloatingBar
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
fun CriptaSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier, onHeight: (Int) -> Unit = {}) {
    val bar = LocalFloatingBar.current
    SnackbarHost(
        state,
        modifier.widthIn(max = 560.dp).padding(horizontal = 4.dp).padding(bottom = bar.top + 4.dp).onSizeChanged { onHeight(it.height) },
    ) { data -> Snackbar(data, Modifier.fillMaxWidth(), shape = RadiusMd) }
}
