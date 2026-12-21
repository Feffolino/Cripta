package com.cripta.app

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.compose.ui.graphics.luminance
import androidx.core.view.WindowCompat
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import com.cripta.app.ui.components.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.cripta.app.data.SettingsStore
import com.cripta.app.data.VaultRepository
import com.cripta.app.security.BiometricAuth
import com.cripta.app.security.KeyVault
import com.cripta.app.security.SessionManager
import com.cripta.app.ui.AppRoot
import com.cripta.app.ui.auth.AuthUiState
import com.cripta.app.ui.auth.PinStep
import com.cripta.app.ui.auth.KeyInvalidatedDialog
import com.cripta.app.ui.theme.CriptaTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject lateinit var keyVault: KeyVault
    @Inject lateinit var session: SessionManager
    @Inject lateinit var settings: SettingsStore
    @Inject lateinit var repo: VaultRepository
    @Inject lateinit var downloadQueue: com.cripta.app.data.DownloadQueue
    @Inject lateinit var sharedLinks: com.cripta.app.data.SharedLinkStore
    @Inject lateinit var sharedFiles: com.cripta.app.data.SharedFilesStore
    @Inject lateinit var dupStore: com.cripta.app.data.dedup.DupScanStore

    companion object {
        /** Intent extra from the "scan finished" notification: open the duplicate results. */
        const val EXTRA_OPEN_DUPLICATES = "open_duplicates"
        const val EXTRA_OPEN_PEOPLE = "open_people"
        private const val REQ_NOTIFICATIONS = 42
        private const val UI_PREFS = "cripta_ui"
        private const val PREF_NOTIF_ASKED = "notif_permission_asked"
        /** Longest time in a system picker that still doesn't count as "leaving the app". */
        private const val PICKER_GRACE_MS = 5 * 60_000L

        /**
         * The last auto-lock setting read in this process. An activity recreated after Back (the
         * process and its unlocked session still alive) found it null and showed the vault for
         * the frames DataStore took to answer; the session only exists in this process anyway.
         */
        @Volatile private var lastAutoLockMinutes: Int? = null
        /** For the whole process: a share being classified outlives the activity that received it. */
        private val shareScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main)
    }

    private fun handleOpenDuplicates(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_DUPLICATES, false) == true) {
            intent.removeExtra(EXTRA_OPEN_DUPLICATES)
            dupStore.requestOpen()
        }
        if (intent?.getBooleanExtra(EXTRA_OPEN_PEOPLE, false) == true) {
            intent.removeExtra(EXTRA_OPEN_PEOPLE)
            com.cripta.app.ui.people.PeopleNav.request()
        }
    }

    /**
     * True while a screen of ours is waiting for a result from a system activity (file picker,
     * "save as" dialog, delete confirmation…). Returning from it is not "coming back to the app",
     * so it must not trigger the auto-lock — with "Subito" it locked on every picked file.
     */
    @Volatile private var awaitingResult = false

    /**
     * The screen went off while a picker of ours was open. Then the absence counts as leaving the
     * app: a picker left open on a phone that locked itself kept the vault open on return.
     */
    @Volatile private var screenOffInPicker = false
    private val screenOff = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            if (awaitingResult) screenOffInPicker = true
        }
    }

    /**
     * The auto-lock setting, kept current from onCreate so [onStart] can lock before the first
     * frame. Read from DataStore there, the lock came a few frames late: the vault showed briefly
     * to whoever reopened the app after the timeout. Null until loaded. Kept for the process (see
     * [lastAutoLockMinutes]): an activity left with Back and reopened is a new one.
     */
    private var autoLockMinutes: Int?
        get() = lastAutoLockMinutes
        set(value) { lastAutoLockMinutes = value }

    /** When this activity last stopped (SystemClock.elapsedRealtime(), 0 = never), locked or not. */
    private var stoppedAt = 0L

    /** Set when the Keystore key is permanently invalidated; drives the reset-vault dialog. */
    private val keyInvalidated = MutableStateFlow(false)

    /** What the lock screen shows (first run, last error, missing device credential). */
    private val authUi = MutableStateFlow(AuthUiState())
    /** A BiometricPrompt is on screen: don't stack a second one on a double tap. */
    private var authInFlight = false

    /** Drives the one-time notification-permission rationale (asked at the first background job). */
    private val askNotifications = MutableStateFlow(false)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShare(intent)
        handleOpenDuplicates(intent)
    }

    /**
     * Something was shared into Cripta.
     *
     * Files (EXTRA_STREAM, one or many) are kept in [SharedFilesStore] and encrypted into the vault
     * as soon as it is unlocked (AppRoot starts the import and shows Cartelle with its progress).
     *
     * A link (text/plain) goes to the Download screen (AppRoot navigates there) so the user can pick
     * a resolution instead of downloading blind. It is remembered even when the vault is locked:
     * the download needs an unlocked vault, but there is no reason to make the user re-share it.
     */
    private fun handleShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND && intent?.action != Intent.ACTION_SEND_MULTIPLE) return
        val shared = Intent(intent)
        // Consume once before async work: recreation must not import the browser preview twice.
        intent?.action = null
        intent?.removeExtra(Intent.EXTRA_STREAM)
        // Classified outside this activity's life: recreated meanwhile (language, font size), the
        // new one skips the consumed share, and the work cancelled with the old one lost it.
        val app = applicationContext
        val links = sharedLinks
        val files = sharedFiles
        val vaultSession = session
        shareScope.launch {
            val payload = withContext(Dispatchers.IO) {
                com.cripta.app.data.classifySharedContent(shared, app.contentResolver)
            }
            when (payload) {
                is com.cripta.app.data.SharedContent.WebLink -> {
                    links.set(payload.url)
                    if (vaultSession.locked.value) Toast.makeText(app,
                        str(R.string.share_unlock_for_download), Toast.LENGTH_LONG).show()
                }
                is com.cripta.app.data.SharedContent.Files -> {
                    files.add(payload.uris)
                    val n = payload.uris.size
                    val message = if (vaultSession.locked.value) str(R.string.share_unlock_for_import)
                        else plural(R.plurals.share_importing, n)
                    Toast.makeText(app, message, Toast.LENGTH_SHORT).show()
                }
                // Nothing Cripta can take (plain text with no link, no attachment): say so, not silence.
                com.cripta.app.data.SharedContent.None ->
                    Toast.makeText(app, str(R.string.share_unsupported), Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // An orientation asked for outlives a recreation, what would have handed it back does not.
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        // Block screenshots and hide content in the recents switcher.
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        lifecycleScope.launch { runCatching { settings.settings.collect { autoLockMinutes = it.autoLockMinutes } } }
        // Edge-to-edge with transparent system bars (Compose Scaffolds handle the insets).
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        // Extend the window into the display cutout so that strip shows the app background (tinted
        // below) instead of a black system letterbox; content is kept out of it via insets.
        window.attributes = window.attributes.apply {
            // ALWAYS (not SHORT_EDGES): lets the window extend into the cutout on every edge and
            // rotation, so the cutout inset is reported consistently — including reverse
            // landscape (180° flip) where SHORT_EDGES let the system letterbox instead.
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        window.isStatusBarContrastEnforced = false
        window.isNavigationBarContrastEnforced = false
        authUi.value = AuthUiState(
            firstRun = !keyVault.isInitialized,
            // "Solo PIN dell'app" needs no screen lock on the phone.
            noDeviceCredential = needsSystemPrompt() && !BiometricAuth.canAuthenticate(this),
            pin = pinStepFor(keyVault.unlockMode),
            secretKind = keyVault.secretKind,
        )
        // A recreated activity gets its original intent back: don't import a share twice. Nor
        // when relaunched from Recents, which hands back the task's original SEND intent.
        val fromHistory = intent?.flags?.and(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) ?: 0
        if (savedInstanceState == null && fromHistory == 0) handleShare(intent)
        handleOpenDuplicates(intent)
        watchBackgroundWorkForNotificationPermission()
        runCatching { registerReceiver(screenOff, android.content.IntentFilter(Intent.ACTION_SCREEN_OFF)) }
        setContent {
            val set by settings.settings.collectAsState(initial = settings.lastRead ?: com.cripta.app.data.Settings())
            // Honour the "allow screenshots" setting: FLAG_SECURE on unless the user opted out.
            LaunchedEffect(set.allowScreenshots) {
                if (set.allowScreenshots) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            // Global colour of the tags without one of their own (read by tagColor()).
            androidx.compose.runtime.SideEffect {
                com.cripta.app.ui.theme.DefaultTagColor.argb = set.display.defaultTagColor
                com.cripta.app.ui.theme.TagColorsEnabled.on = set.display.tagColors
                com.cripta.app.ui.theme.RecentTagsCount.value = set.display.recentTagsCount
                com.cripta.app.ui.vault.CoverTagStyleNow.value = set.display.coverTagStyle
                com.cripta.app.ui.vault.CoverTagStyleNow.size = set.display.coverTagSize
            }
            val invalidated by keyInvalidated.collectAsStateWithLifecycle()
            val auth by authUi.collectAsStateWithLifecycle()
            val askNotif by askNotifications.collectAsStateWithLifecycle()
            CriptaTheme(themeMode = set.themeMode, dynamicColor = set.dynamicColor) {
                // System bars stay transparent so the content drawn behind them shows through and
                // the bar / camera-cutout strips ADAPT to the current screen — the app surface on
                // the library/settings, black in the video player — instead of a fixed colour.
                val lightBars = androidx.compose.material3.MaterialTheme.colorScheme.background.luminance() > 0.5f
                androidx.compose.runtime.SideEffect {
                    val controller = WindowCompat.getInsetsController(window, window.decorView)
                    controller.isAppearanceLightStatusBars = lightBars
                    controller.isAppearanceLightNavigationBars = lightBars
                }
                AppRoot(
                    session = session,
                    onAuthenticate = { authenticate() },
                    authState = auth,
                    onOpenSecuritySettings = { openSecuritySettings() },
                    onSubmitPin = { submitPin(it) },
                )
                if (invalidated) {
                    KeyInvalidatedDialog(
                        onReset = {
                            lifecycleScope.launch {
                                // Closes and deletes the database: never on the main thread.
                                val reset = withContext(Dispatchers.IO) { runCatching { keyVault.resetVault() }.getOrDefault(false) }
                                if (!reset) {
                                    // The old data is still there and so are the settings: the dialog
                                    // stays, and the reset can be tried again.
                                    android.widget.Toast.makeText(this@MainActivity, str(R.string.reset_failed), android.widget.Toast.LENGTH_LONG).show()
                                    return@launch
                                }
                                runCatching { settings.forgetVaultIds() }
                                // A fresh process for the new vault: a job of the old one still
                                // running (an import holding its keys) wrote its row into the new
                                // database, and the screens kept the old vault's folder, path and
                                // queues. The restarted app runs the first-time setup (key gone).
                                startActivity(Intent.makeRestartActivityTask(componentName))
                                Runtime.getRuntime().exit(0)
                            }
                        },
                        onDismiss = { keyInvalidated.value = false },
                    )
                }
                if (askNotif) {
                    AlertDialog(
                        onDismissRequest = { notificationRationaleAnswered(allow = false) },
                        title = { Text(str(R.string.notif_rationale_title)) },
                        text = {
                            Text(
                                str(R.string.notif_rationale_text)
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = { notificationRationaleAnswered(allow = true) }) { com.cripta.app.ui.components.ButtonText(str(R.string.allow)) }
                        },
                        dismissButton = {
                            TextButton(onClick = { notificationRationaleAnswered(allow = false) }) { com.cripta.app.ui.components.ButtonText(str(R.string.not_now)) }
                        },
                    )
                }
            }
        }
    }

    private fun needsNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED

    /**
     * Ask for the notification permission (Android 13+) the first time a background job starts —
     * that is when the progress notification becomes useful — with a short explanation first,
     * instead of a bare system dialog at the very first launch.
     */
    private fun watchBackgroundWorkForNotificationPermission() {
        val prefs = getSharedPreferences(UI_PREFS, MODE_PRIVATE)
        if (!needsNotificationPermission() || prefs.getBoolean(PREF_NOTIF_ASKED, false)) return
        lifecycleScope.launch {
            // Any job of the service counts (a backup, an export, a scan, an update as the first
            // one too): watching only imports, downloads and conversions, an export could run with
            // no permission asked, its Annulla in a notification never shown.
            combine(repo.importState, downloadQueue.downloads, repo.convertStatus,
                com.cripta.app.work.ConversionService.working) { imp, dl, conv, service ->
                service || imp.active || conv.active || dl.any { !it.finished }
            }.distinctUntilChanged().collect { busy ->
                if (busy && needsNotificationPermission() && !prefs.getBoolean(PREF_NOTIF_ASKED, false)) {
                    askNotifications.value = true
                }
            }
        }
    }

    private fun notificationRationaleAnswered(allow: Boolean) {
        askNotifications.value = false
        getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit().putBoolean(PREF_NOTIF_ASKED, true).apply()
        if (allow && needsNotificationPermission()) {
            runCatching { requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS) }
        }
    }

    /** No screen lock / biometrics: open the system screen where the user can set one up. */
    private fun openSecuritySettings() {
        val candidates = buildList {
            if (BiometricAuth.status(this@MainActivity) == androidx.biometric.BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED
            ) {
                add(Intent(android.provider.Settings.ACTION_BIOMETRIC_ENROLL).putExtra(
                    android.provider.Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED, BiometricAuth.AUTHENTICATORS,
                ))
            }
            add(Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS))
            add(Intent(android.provider.Settings.ACTION_SETTINGS))
        }
        for (i in candidates) {
            if (runCatching { startActivity(i) }.isSuccess) return
        }
    }

    /** The system prompt is part of unlocking (always for the first setup). */
    private fun needsSystemPrompt(): Boolean = !keyVault.isInitialized || keyVault.unlockMode.usesSystem

    private fun pinStepFor(mode: com.cripta.app.security.UnlockMode): PinStep = when (mode) {
        com.cripta.app.security.UnlockMode.SYSTEM -> PinStep.NONE
        com.cripta.app.security.UnlockMode.SYSTEM_OR_PIN -> PinStep.OPTIONAL
        com.cripta.app.security.UnlockMode.SYSTEM_AND_PIN -> PinStep.NONE // SECOND after the prompt
        com.cripta.app.security.UnlockMode.PIN -> PinStep.REQUIRED
    }

    /** Two-step unlock: what the system prompt unwrapped, waiting for the app PIN. Memory only. */
    private var systemLayer: ByteArray? = null

    private fun clearSystemLayer() {
        systemLayer?.fill(0)
        systemLayer = null
    }

    /** Checks the app PIN off the main thread and unlocks (see [KeyVault.unlockWithPin]). */
    private fun submitPin(pin: CharArray) {
        if (authUi.value.pinBusy) { pin.fill('0'); return }
        authUi.value = authUi.value.copy(pinBusy = true, error = null)
        lifecycleScope.launch {
            val r = withContext(Dispatchers.Default) {
                runCatching { keyVault.unlockWithPin(pin, systemLayer) }.also { pin.fill('0') }
            }
            r.onSuccess { res ->
                when (res) {
                    KeyVault.PinResult.Ok -> {
                        // Left (Home, screen off) while the PIN was being checked: onStop saw a
                        // locked vault and recorded nothing, so the vault stayed open for good.
                        // The absence counts from that stop, as for any other.
                        if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) && stoppedAt > 0L) {
                            session.backgroundedAt = stoppedAt
                        }
                        clearSystemLayer()
                        authUi.value = authUi.value.copy(pinBusy = false, error = null, firstRun = false,
                            pin = pinStepFor(keyVault.unlockMode))
                    }
                    is KeyVault.PinResult.Wrong -> {
                        val what = if (keyVault.secretKind == com.cripta.app.security.SecretKind.PIN) str(R.string.pin_wrong) else str(R.string.password_wrong)
                        authUi.value = authUi.value.copy(pinBusy = false,
                            error = if (res.waitSeconds > 0) str(R.string.unlock_wrong_wait, what, waitText(res.waitSeconds))
                            else str(R.string.unlock_wrong_retry, what))
                    }
                    is KeyVault.PinResult.Wait -> authUi.value = authUi.value.copy(pinBusy = false,
                        error = str(R.string.unlock_wait, waitText(res.seconds)))
                }
            }.onFailure {
                logException(android.util.Log.ERROR, "MainActivity", "PIN unlock failed", it)
                authUi.value = authUi.value.copy(pinBusy = false, error = str(R.string.unlock_failed))
            }
        }
    }

    private fun waitText(seconds: Long): String =
        if (seconds < 60) plural(R.plurals.wait_seconds, seconds.toInt()) else plural(R.plurals.wait_minutes, ((seconds + 59) / 60).toInt())

    /** Runs setup on first launch, otherwise unlock. */
    private fun authenticate() {
        if (authInFlight) return
        val mode = keyVault.unlockMode
        authUi.value = authUi.value.copy(secretKind = keyVault.secretKind)
        if (keyVault.isInitialized && !mode.usesSystem) {
            // "Solo PIN dell'app": nothing to prompt, the lock screen shows the PIN field.
            authUi.value = authUi.value.copy(firstRun = false, noDeviceCredential = false, pin = PinStep.REQUIRED)
            return
        }
        if (keyVault.isInitialized && mode == com.cripta.app.security.UnlockMode.SYSTEM_AND_PIN && systemLayer != null) {
            authUi.value = authUi.value.copy(pin = PinStep.SECOND) // first step already done
            return
        }
        if (keyVault.isInitialized && mode == com.cripta.app.security.UnlockMode.SYSTEM_OR_PIN &&
            !BiometricAuth.canAuthenticate(this)) {
            // No usable screen lock / fingerprint right now: the app PIN alone still opens the vault.
            authUi.value = authUi.value.copy(firstRun = false, noDeviceCredential = false, pin = PinStep.REQUIRED)
            return
        }
        if (!BiometricAuth.canAuthenticate(this)) {
            // Explained on the lock screen itself, with a shortcut to the security settings.
            authUi.value = authUi.value.copy(noDeviceCredential = true, error = null)
            return
        }
        val setup = !keyVault.isInitialized
        val twoStep = !setup && mode == com.cripta.app.security.UnlockMode.SYSTEM_AND_PIN
        authUi.value = authUi.value.copy(firstRun = setup, noDeviceCredential = false, error = null,
            pin = if (setup) PinStep.NONE else pinStepFor(mode))
        val cipher = runCatching {
            if (setup) keyVault.cipherForSetup() else keyVault.cipherForUnlock()
        }.getOrElse {
            logException(android.util.Log.ERROR, "MainActivity", "cipher init failed", it)
            if (keyVault.isKeyInvalidated(it) && mode == com.cripta.app.security.UnlockMode.SYSTEM_OR_PIN) {
                // The PIN still opens the vault: no reset needed.
                authUi.value = authUi.value.copy(error = str(R.string.fingerprint_invalidated))
            } else if (keyVault.isKeyInvalidated(it)) {
                keyInvalidated.value = true
            } else {
                authUi.value = authUi.value.copy(
                    error = str(R.string.keystore_failed),
                )
            }
            return
        }
        authInFlight = true
        BiometricAuth.authenticate(
            activity = this,
            cipher = cipher,
            title = if (setup) str(R.string.bio_setup_title) else str(R.string.bio_unlock_title),
            subtitle = if (setup) str(R.string.bio_setup_subtitle) else str(R.string.bio_unlock_subtitle),
            onSuccess = { authed ->
                authInFlight = false
                lifecycleScope.launch {
                    runCatching {
                        // Off the main thread, as the PIN is checked: the Keystore, Tink, the
                        // database key and (at setup) a synchronous write stalled the first frame.
                        if (setup) {
                            withContext(Dispatchers.Default) { keyVault.completeSetup(authed) }
                        } else if (twoStep) {
                            val layer = withContext(Dispatchers.Default) { keyVault.unwrapSystemLayer(authed) }
                            clearSystemLayer()
                            systemLayer = layer
                        } else {
                            withContext(Dispatchers.Default) { keyVault.completeUnlock(authed) }
                        }
                    }.onSuccess {
                        authUi.value = authUi.value.copy(firstRun = false, error = null,
                            pin = if (twoStep) PinStep.SECOND else pinStepFor(keyVault.unlockMode))
                    }.onFailure {
                        logException(android.util.Log.ERROR, "MainActivity", "unlock failed", it)
                        if (keyVault.isKeyInvalidated(it)) {
                            keyInvalidated.value = true
                        } else {
                            authUi.value = authUi.value.copy(
                                error = if (setup) str(R.string.setup_failed)
                                else str(R.string.unlock_failed),
                            )
                        }
                    }
                }
            },
            onError = { msg ->
                authInFlight = false
                // null = the user dismissed the prompt: nothing to report.
                authUi.value = authUi.value.copy(error = msg)
            },
        )
    }

    /** Leaving the app while a video plays: continue it in Picture-in-Picture if the user enabled it. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // A locked vault keeps the viewer composed under the lock screen: no PiP of that.
        if (session.locked.value) return
        val aspect = com.cripta.app.viewer.PipController.armedAspect ?: return
        runCatching {
            enterPictureInPictureMode(
                com.cripta.app.viewer.PipController.params(this, aspect, com.cripta.app.viewer.PipController.playing)
            )
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        com.cripta.app.viewer.PipController.setInPip(isInPictureInPictureMode)
    }

    // Every ActivityResult launcher (pickers, CreateDocument, permission-free system screens) ends
    // up here; startActivity() goes through it too, with requestCode -1 (not a result: ignored).
    @Deprecated("Deprecated in ComponentActivity; overridden only to observe launches")
    @Suppress("DEPRECATION")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        if (requestCode >= 0) awaitingResult = true
        super.startActivityForResult(intent, requestCode, options)
    }

    @Deprecated("Deprecated in ComponentActivity; overridden only to observe launches")
    @Suppress("DEPRECATION")
    override fun startIntentSenderForResult(
        intent: android.content.IntentSender,
        requestCode: Int,
        fillInIntent: Intent?,
        flagsMask: Int,
        flagsValues: Int,
        extraFlags: Int,
        options: Bundle?,
    ) {
        if (requestCode >= 0) awaitingResult = true
        super.startIntentSenderForResult(intent, requestCode, fillInIntent, flagsMask, flagsValues, extraFlags, options)
    }

    override fun onResume() {
        super.onResume()
        // Back from a picker shown as a window (tablet, split screen): no stop/start happened,
        // so onStart never consumed the flag, and a later absence of up to five minutes skipped
        // the auto-lock. When the picker did stop us, onStart has already read it.
        awaitingResult = false
        screenOffInPicker = false
        // Back from the security settings with a screen lock now set up: offer the prompt again.
        if (authUi.value.noDeviceCredential && (!needsSystemPrompt() || BiometricAuth.canAuthenticate(this))) {
            authUi.value = authUi.value.copy(noDeviceCredential = false, error = null)
            if (session.locked.value) authenticate()
        }
    }

    override fun onStop() {
        super.onStop()
        // Leaving halfway through a two-step unlock: start over next time.
        if (systemLayer != null) {
            clearSystemLayer()
            authUi.value = authUi.value.copy(pin = pinStepFor(keyVault.unlockMode))
        }
        stoppedAt = android.os.SystemClock.elapsedRealtime()
        if (session.isUnlocked) session.backgroundedAt = stoppedAt
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenOff) }
        // The app's last screen closing (not a rotation): the page search's data may go now.
        if (isFinishing && !isChangingConfigurations) {
            settings.lastRead?.browserKeep?.let { com.cripta.app.ui.download.BrowserData.appClosing(this, it) }
        }
        super.onDestroy()
    }

    override fun onStart() {
        super.onStart()
        // Page search data left by a closed process or older than the chosen time goes now.
        lifecycleScope.launch {
            com.cripta.app.ui.download.BrowserData.expireIfDue(this@MainActivity, settings.settings.first().browserKeep)
        }
        val fromPicker = awaitingResult && !screenOffInPicker
        awaitingResult = false
        screenOffInPicker = false
        val backgroundedAt = session.backgroundedAt
        // Consumed here: a later start without a stop in between (a new activity in the
        // foreground) must not count this absence again.
        session.backgroundedAt = 0L
        if (session.isUnlocked && backgroundedAt > 0L) {
            val elapsed = android.os.SystemClock.elapsedRealtime() - backgroundedAt
            // Coming back from a picker/dialog we opened ourselves is not leaving the app (within
            // a sane limit, so a picker left open for ages still locks).
            if (fromPicker && elapsed < PICKER_GRACE_MS) return
            // minutes < 0 means "Mai" (never auto-lock). Background work keeps running: the
            // session keeps its keys until it ends (see SessionManager.lock).
            fun expired(minutes: Int) = minutes >= 0 && elapsed >= minutes * 60_000L
            val known = autoLockMinutes
            // Locked right here, before anything is drawn. Only a brand-new activity, whose
            // setting is not loaded yet, has to wait for it.
            if (known != null) {
                if (expired(known)) session.lock()
            } else lifecycleScope.launch {
                if (expired(settings.settings.first().autoLockMinutes)) session.lock()
            }
        }
    }
}
