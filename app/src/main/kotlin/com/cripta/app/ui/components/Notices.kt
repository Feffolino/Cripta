package com.cripta.app.ui.components

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalAccessibilityManager
import com.cripta.app.R
import com.cripta.app.str
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** What the changes summed into one notice add up to. */
data class NoticeSum(
    /** How many different items they touched. */
    val items: Int,
    /** How many changes were summed; 1 = the change as it was made. */
    val changes: Int,
    /** All of them with the same context (e.g. moved to the same folder). */
    val sameContext: Boolean,
)

internal data class Notice(
    val id: Long,
    val text: String,
    val error: Boolean = false,
    /** Oldest first; empty for a notice without "Annulla". */
    val undos: List<suspend () -> Unit> = emptyList(),
    val kind: String? = null,
    val items: Set<Any> = emptySet(),
    val context: Any? = null,
    val sameContext: Boolean = true,
    val onUndoFailed: ((Exception) -> Unit)? = null,
)

/**
 * The notices of one screen, the only thing that talks to its [SnackbarHostState]. One at a time,
 * in this order: a blocking [error], the "Annulla" on offer ([change]), then the plain ones
 * ([say]), which wait for their turn. Shown by [NoticesEffect] in a [CriptaSnackbarHost].
 */
class Notices {
    val host = SnackbarHostState()
    private var lastId = 0L
    private val errors = mutableStateListOf<Notice>()
    private var offer by mutableStateOf<Notice?>(null)
    private val plain = mutableStateListOf<Notice>()
    private var undoing by mutableIntStateOf(0)

    internal val visible: Notice? get() = errors.firstOrNull() ?: offer ?: plain.firstOrNull()

    /** An "Annulla" is on offer or being carried out. */
    val holdsUndo: Boolean get() = offer != null || undoing > 0

    /** A notice with nothing to undo: it never closes an "Annulla", it comes after it. */
    fun say(text: String) {
        if (plain.lastOrNull()?.text != text) plain.add(Notice(++lastId, text))
    }

    /** Something could not be done: shown at once, the "Annulla" on offer comes back after it. */
    fun error(text: String) {
        if (errors.lastOrNull()?.text != text) errors.add(Notice(++lastId, text, error = true))
    }

    /** A change that can be taken back, on its own: it takes the place of the one on offer. */
    fun change(text: String, undo: suspend () -> Unit) = change(null, emptyList(), { text }, undo = undo)

    /**
     * A change that can be taken back. While the "Annulla" of the same [kind] is still on offer the
     * two are summed: [text] words the total, "Annulla" takes them all back (newest first) and the
     * time starts again. A change of another kind takes the old one's place.
     */
    fun change(
        kind: String?,
        items: Collection<Any>,
        text: (NoticeSum) -> String,
        context: Any? = null,
        onUndoFailed: ((Exception) -> Unit)? = null,
        undo: suspend () -> Unit,
    ) {
        // A plain notice on screen gives way for good: it has been seen.
        if (errors.isEmpty() && offer == null && plain.isNotEmpty()) plain.removeAt(0)
        val old = offer?.takeIf { kind != null && it.kind == kind }
        val all = old?.items.orEmpty() + items
        val same = old == null || (old.sameContext && old.context == context)
        val undos = old?.undos.orEmpty() + undo
        offer = Notice(
            old?.id ?: ++lastId, text(NoticeSum(all.size, undos.size, same)),
            undos = undos, kind = kind, items = all, context = context, sameContext = same, onUndoFailed = onUndoFailed,
        )
    }

    /** A change that cannot be undone made the one on offer stale. */
    fun dropUndo() {
        offer = null
    }

    /** Notice [id] went by (time over, closed). */
    internal fun expire(id: Long) {
        errors.removeAll { it.id == id }
        plain.removeAll { it.id == id }
        if (offer?.id == id) offer = null
    }

    /** "Annulla" tapped on notice [id]: hands it out, once. */
    internal fun take(id: Long): Notice? = offer?.takeIf { it.id == id }?.also { offer = null; undoing++ }

    /**
     * Take back everything [notice] (from [take]) sums, newest first and one after the other. When
     * one fails, it and those before it stay on offer, unless something newer took their place.
     */
    internal suspend fun carryOut(notice: Notice) {
        var left = notice.undos.size
        try {
            while (left > 0) {
                notice.undos[left - 1]()
                left--
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (offer == null) offer = notice.copy(id = ++lastId, undos = notice.undos.take(left))
            notice.onUndoFailed?.invoke(e)
        } finally {
            undoing--
        }
    }

    /**
     * Show what [visible] says, one notice at a time, for [millis] of it not counting while
     * [paused]. A notice whose text changes (a sum) stays on screen and starts its time again.
     */
    internal suspend fun run(undoLabel: () -> String, millis: (Notice) -> Long, paused: State<Boolean>) = coroutineScope {
        val screen = this
        snapshotFlow { visible?.id }.collectLatest { id ->
            val first = visible?.takeIf { it.id == id } ?: return@collectLatest
            val undoable = first.undos.isNotEmpty()
            val visuals = NoticeVisuals(first.text, if (undoable) undoLabel() else null, withDismissAction = !undoable)
            coroutineScope {
                val timer = launch {
                    snapshotFlow { visible }.collectLatest { n ->
                        if (n == null || n.id != id) return@collectLatest
                        visuals.message = n.text
                        waitUnlocked(millis(n), paused)
                        expire(n.id)
                    }
                }
                val result = host.showSnackbar(visuals)
                timer.cancel()
                if (result == SnackbarResult.ActionPerformed) {
                    // Not cancelled by leaving the screen: half a sum taken back would be worse.
                    take(first.id)?.let { screen.launch(NonCancellable) { carryOut(it) } }
                } else {
                    expire(first.id)
                }
            }
        }
    }
}

/** A snackbar whose text can change while it is on screen; [Notices] times it out. */
private class NoticeVisuals(
    message: String,
    override val actionLabel: String?,
    override val withDismissAction: Boolean,
) : SnackbarVisuals {
    override var message by mutableStateOf(message)
    override val duration = SnackbarDuration.Indefinite
}

/**
 * Runs [notices] while this screen is up: call it once for each [Notices]. "Annulla" is on offer
 * for [rememberUndoMillis], the others for Material's times, all paused while the vault is locked.
 */
@Composable
fun NoticesEffect(notices: Notices) {
    val a11y = LocalAccessibilityManager.current
    val undoMs = rememberUndoMillis()
    val locked = rememberVaultLocked()
    LaunchedEffect(notices, a11y, undoMs) {
        fun timed(ms: Long) =
            a11y?.calculateRecommendedTimeoutMillis(ms, containsIcons = false, containsText = true, containsControls = true) ?: ms
        notices.run(
            undoLabel = { str(R.string.undo) },
            millis = { n -> if (n.undos.isNotEmpty()) undoMs else timed(if (n.error) ERROR_MS else PLAIN_MS) },
            paused = locked,
        )
    }
}

/** The notices of a screen that lasts as long as it does, already running. */
@Composable
fun rememberNotices(): Notices = remember { Notices() }.also { NoticesEffect(it) }

private const val PLAIN_MS = 4_000L
private const val ERROR_MS = 10_000L
