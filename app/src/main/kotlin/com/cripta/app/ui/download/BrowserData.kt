package com.cripta.app.ui.download

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import com.cripta.app.data.BrowserKeep
import kotlin.coroutines.resume

/**
 * The page search's cookies, cache and site storage ([PageVideoFinder]), kept as long as
 * Impostazioni › Import e conversione › "Dati della ricerca nella pagina" says ([BrowserKeep]):
 * until the page closes, until the app closes, or a while after the last page closed.
 *
 * The app cannot run code when its process is killed, so "until the app closes" and the timed
 * choices are also enforced the next time they are checked: when the app comes to the front and
 * when a page search opens. What is stored here is only whether some data may be left, when a page
 * was last used and in which process; nothing of the pages themselves.
 *
 * Every call runs on the main thread (WebView and its cookie store require it).
 */
object BrowserData {
    private const val PREFS = "page_search_data"
    private const val PRESENT = "present"
    private const val LAST_USED = "last_used"
    private const val PID = "pid"

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** A page search is opening: from now on some data may be left behind, even if the app is killed. */
    fun opened(ctx: Context) = mark(ctx)

    /** A page search closed: wiped now with [BrowserKeep.PAGE], else its time noted for the later wipe. */
    fun closed(ctx: Context, keep: BrowserKeep) {
        if (keep == BrowserKeep.PAGE) wipe(ctx)
        else { CookieManager.getInstance().flush(); mark(ctx) }
    }

    /** The app's last screen is finishing: with [BrowserKeep.APP] the data goes now. */
    fun appClosing(ctx: Context, keep: BrowserKeep) {
        if (keep == BrowserKeep.APP && prefs(ctx).getBoolean(PRESENT, false)) wipe(ctx)
    }

    /** Wipe what is due under [keep]: data of a closed process, or older than the chosen time. */
    fun expireIfDue(ctx: Context, keep: BrowserKeep) {
        if (isDue(ctx, keep)) wipe(ctx)
    }

    /** [expireIfDue], returning once the cookies are really gone: before a page loads. */
    suspend fun expireIfDueAndWait(ctx: Context, keep: BrowserKeep) {
        if (!isDue(ctx, keep)) return
        kotlinx.coroutines.suspendCancellableCoroutine { c -> wipe(ctx) { if (c.isActive) c.resume(Unit) } }
    }

    /** Wipe cookies, site storage and the HTTP cache now ([done] once the cookies are gone). */
    fun wipe(ctx: Context, done: () -> Unit = {}) {
        WebStorage.getInstance().deleteAllData()
        // The HTTP cache is cleared through a WebView; it is the same for every WebView of the app.
        runCatching { WebView(ctx.applicationContext).apply { clearCache(true); destroy() } }
        prefs(ctx).edit().putBoolean(PRESENT, false).apply()
        val cookies = CookieManager.getInstance()
        cookies.removeAllCookies { cookies.flush(); done() }
    }

    private fun isDue(ctx: Context, keep: BrowserKeep): Boolean {
        val p = prefs(ctx)
        if (!p.getBoolean(PRESENT, false)) return false
        return when (keep) {
            BrowserKeep.PAGE -> true
            BrowserKeep.APP -> p.getInt(PID, -1) != android.os.Process.myPid()
            else -> {
                val age = System.currentTimeMillis() - p.getLong(LAST_USED, 0L)
                // A clock set back (age below zero) counts as expired rather than keeping data for ever.
                age < 0 || age >= (keep.keepMs ?: 0L)
            }
        }
    }

    /** What [keep] does, in one sentence: under the choice in Settings and at the foot of the page search. */
    fun describe(keep: BrowserKeep): Int = when (keep) {
        BrowserKeep.PAGE -> com.cripta.app.R.string.browser_keep_page_desc
        BrowserKeep.APP -> com.cripta.app.R.string.browser_keep_app_desc
        else -> com.cripta.app.R.string.browser_keep_time_desc
    }

    private fun mark(ctx: Context) {
        prefs(ctx).edit().putBoolean(PRESENT, true).putLong(LAST_USED, System.currentTimeMillis())
            .putInt(PID, android.os.Process.myPid()).apply()
    }
}
