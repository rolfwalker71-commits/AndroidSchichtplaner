package ch.rolfwalker.shiftplanner.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import ch.rolfwalker.shiftplanner.BuildConfig
import ch.rolfwalker.shiftplanner.core.Settings
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.services.ServerSync
import ch.rolfwalker.shiftplanner.notify.AlarmActivity
import ch.rolfwalker.shiftplanner.notify.Ringer
import ch.rolfwalker.shiftplanner.services.SyncCoordinator
import ch.rolfwalker.shiftplanner.ui.screens.OnboardingScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (BuildConfig.DEBUG && intent?.getBooleanExtra("seedDemo", false) == true) {
            Settings.set(Settings.Key.onboarded, true)
            Store.seedDemo()
            // Like RootView.swift: placeholder images on all types without an image.
            for (t in Store.types) if (!t.hasImage) ch.rolfwalker.shiftplanner.ai.ShiftImageService.placeholder(t)?.let { Store.setImage(t.uuid, it) }
        }
        // Debug: `--es pinWidget LockRectWidgetReceiver` asks the launcher to place a widget (for testing layouts).
        if (BuildConfig.DEBUG) intent?.getStringExtra("pinWidget")?.let { name ->
            getSystemService(android.appwidget.AppWidgetManager::class.java)
                ?.requestPinAppWidget(android.content.ComponentName(this, "ch.rolfwalker.shiftplanner.widget.$name"), null, null)
        }
        handle(intent)
        // While the app is visible, changes from other devices arrive within a minute.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) { ServerSync.sync(); delay(60_000) }
            }
        }
        setContent {
            ShiftTheme {
                // Language and formats apply everywhere: rebuild the UI when they change (like `.id(...)` on iOS).
                val r = Settings.revision
                key(Settings.language, Settings.dateFormat, Settings.timeFormat, Settings.holidayRegion) {
                    Box(Modifier.fillMaxSize().background(Tok.background)) {
                        if (Settings.onboarded || r < 0) MainTabs()
                        else OnboardingScreen { Settings.set(Settings.Key.onboarded, true) }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Opening the app must always offer «Stopp»: the alarm notification may be hidden or the screen dismissed.
        if (Ringer.ringing != null) startActivity(Intent(this, AlarmActivity::class.java))
        SyncCoordinator.run(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** shiftplanner://tab/{0-4} from widgets and notifications; opening a .shiftplan file imports a shared plan. */
    private fun handle(intent: Intent?) {
        intent ?: return
        val uri = intent.data
        if (uri?.scheme == "shiftplanner" && uri.host == "tab") uri.pathSegments.firstOrNull()?.toIntOrNull()?.let { Tabs.selected = it }
        else if (uri != null || intent.action == Intent.ACTION_SEND) DeepLinks.handle(this, intent)
    }
}

/** Incoming files (shared plans, backups). Implemented by the sharing service. */
object DeepLinks {
    var handler: ((android.content.Context, Intent) -> Unit)? = null
    fun handle(ctx: android.content.Context, intent: Intent) = handler?.invoke(ctx, intent)
}
