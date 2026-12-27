package app.votify.mobile

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import app.votify.mobile.data.AppIcons
import app.votify.mobile.data.AppLocale
import app.votify.mobile.data.parseCustomPrefs
import app.votify.mobile.ui.VotifyRoot
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* optional */ }

    /** Applies the saved interface language (Settings → General → Language) before any UI loads. */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    var openPlayerRequested by mutableStateOf(false)
        internal set

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("open_player", false)) {
            openPlayerRequested = true
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Keep the player WebView alive through rotation, then force a fresh measure
        // so its controls and viewport match the new orientation immediately.
        window.decorView.requestLayout()
        window.decorView.invalidate()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.getBooleanExtra("open_player", false) == true) {
            openPlayerRequested = true
        }
        enableEdgeToEdge()
        enableHighRefreshRate()
        requestNotificationPermissionIfNeeded()
        restoreAliasesCompatibility()
        setContent {
            // VotifyRoot applies VotifyTheme itself (the palette comes from user settings).
            VotifyRoot()
        }
    }

    /**
     * Resets any previously disabled legacy alias states to DEFAULT so any existing home screen
     * shortcuts from older versions can cleanly resolve to MainActivity without being redirected
     * to system App Info.
     */
    private fun restoreAliasesCompatibility() {
        val legacy = listOf("Current", "Crimson", "Mono", "Mint", "Lime", "Violet", "Bw", "Glass", "Classic", "Custom")
        legacy.forEach { suffix ->
            runCatching {
                packageManager.setComponentEnabledSetting(
                    android.content.ComponentName(this, "app.votify.mobile.VotifyLauncher.$suffix"),
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                    PackageManager.DONT_KILL_APP
                )
            }
        }
    }

    /**
     * Enables 120Hz / high refresh rate display mode on devices that support it,
     * ensuring ultra-smooth scrolling and animations across the entire UI.
     */
    private fun enableHighRefreshRate() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val modes = display?.supportedModes.orEmpty()
                val maxRefreshRateMode = modes.maxByOrNull { it.refreshRate }
                if (maxRefreshRateMode != null && maxRefreshRateMode.refreshRate >= 90f) {
                    val params = window.attributes
                    params.preferredDisplayModeId = maxRefreshRateMode.modeId
                    window.attributes = params
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                @Suppress("DEPRECATION")
                val modes = window.windowManager.defaultDisplay.supportedModes
                val maxRefreshRateMode = modes?.maxByOrNull { it.refreshRate }
                if (maxRefreshRateMode != null && maxRefreshRateMode.refreshRate >= 90f) {
                    val params = window.attributes
                    params.preferredDisplayModeId = maxRefreshRateMode.modeId
                    window.attributes = params
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        VotifyApp.instance.player.connect()
    }

    override fun onResume() {
        super.onResume()
        VotifyApp.instance.updateManager.checkForUpdate()
    }

    override fun onStop() {
        // Playback keeps running in PlaybackService; we only drop the UI-side controller.
        VotifyApp.instance.player.disconnect()
        super.onStop()
    }

    /**
     * Иконку мог сменить другой телефон пользователя (настройки синхронизируются через
     * аккаунт/пресеты) — приводим лаунчер к сохранённому варианту. Ничего не делаем, если
     * вариант совпадает или для «своей» иконки нет картинки.
     */
    private fun reconcileAppIcon() {
        val app = VotifyApp.instance
        app.appScope.launch {
            runCatching {
                val prefs = parseCustomPrefs(app.settings.settings.first().customPrefs)
                AppIcons.reconcile(this@MainActivity, prefs.appIcon)
            }
        }
    }

    /** Android 13+: media notification is silent without this permission. */
    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
