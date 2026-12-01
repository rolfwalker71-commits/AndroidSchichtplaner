package ch.rolfwalker.shiftplanner.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import ch.rolfwalker.shiftplanner.ShiftplannerApp
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.SharedPlanStore
import ch.rolfwalker.shiftplanner.ui.ListRow
import ch.rolfwalker.shiftplanner.ui.ListScreen
import ch.rolfwalker.shiftplanner.ui.RowDivider
import ch.rolfwalker.shiftplanner.ui.ShiftTheme
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.ui.ToggleRow
import ch.rolfwalker.shiftplanner.ui.section

/**
 * Widget settings, shown when a widget is placed and on reconfigure (port of ShiftWidgetIntent's parameters:
 * plan, layout of this family, images, times, hour total, days off and vacation).
 */
class WidgetConfigActivity : ComponentActivity() {
    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ShiftplannerApp.ensureInit(this)
        appWidgetId = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        // The defaults are valid, so leaving with "back" keeps the widget too.
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        val provider = AppWidgetManager.getInstance(this).getAppWidgetInfo(appWidgetId)?.provider?.className.orEmpty()
        val kind = when {
            provider.endsWith("SmallWidgetReceiver") -> WidgetKind.SMALL
            provider.endsWith("MediumWidgetReceiver") -> WidgetKind.MEDIUM
            provider.endsWith("MonthWidgetReceiver") -> WidgetKind.EXTRA_LARGE
            provider.endsWith("LockRectWidgetReceiver") -> WidgetKind.LOCK_RECT
            provider.endsWith("LockCircleWidgetReceiver") -> WidgetKind.LOCK_CIRCLE
            else -> WidgetKind.LARGE
        }
        val initial = WidgetConfStore.load(this, appWidgetId)

        setContent {
            ShiftTheme {
                var conf by remember { mutableStateOf(initial) }
                fun change(new: WidgetConf) {
                    conf = new
                    WidgetConfStore.save(this, appWidgetId, new)
                }
                ListScreen(
                    title = "Shiftplanner",
                    actions = { TextButton(onClick = { finish() }) { Text(L("Fertig"), fontWeight = FontWeight.Bold) } },
                ) {
                    section(header = tr("Plan", "Plan")) {
                        val plans = listOf(WidgetConf.PLAN_AUTO to tr("Automatisch", "Automatic"), WidgetConf.PLAN_OWN to tr("Eigener Plan", "Own plan")) +
                            SharedPlanStore.plans.map { it.id to it.title }
                        plans.forEachIndexed { i, (id, title) ->
                            Choice(title, conf.plan == id) { change(conf.copy(plan = id)) }
                            if (i < plans.lastIndex) RowDivider()
                        }
                    }
                    val (header, options, selected) = when (kind) {
                        WidgetKind.SMALL -> Triple(L("Layout klein"), listOf("next" to L("Nächste Schicht"), "today" to L("Heute"), "countdown" to tr("Countdown", "Countdown")), conf.small)
                        WidgetKind.MEDIUM -> Triple(L("Layout mittel"), listOf("twoDays" to L("Heute & Morgen"), "week" to L("Woche")), conf.medium)
                        WidgetKind.LARGE -> Triple(L("Layout gross"), listOf("week" to L("Woche"), "twoWeeks" to L("2 Wochen"), "month" to L("Monat")), conf.large)
                        WidgetKind.EXTRA_LARGE -> Triple(tr("Layout extra gross", "Extra large layout"), listOf("month" to L("Monat"), "week" to L("Woche")), conf.extraLarge)
                        // Lock screen widgets have a single layout (like the iOS accessories).
                        WidgetKind.LOCK_RECT, WidgetKind.LOCK_CIRCLE -> Triple("", emptyList<Pair<String, String>>(), "")
                    }
                    if (options.isNotEmpty()) section(header = header) {
                        options.forEachIndexed { i, (id, title) ->
                            Choice(title, selected == id) {
                                change(when (kind) {
                                    WidgetKind.SMALL -> conf.copy(small = id)
                                    WidgetKind.MEDIUM -> conf.copy(medium = id)
                                    WidgetKind.LARGE -> conf.copy(large = id)
                                    WidgetKind.EXTRA_LARGE -> conf.copy(extraLarge = id)
                                    else -> conf
                                })
                            }
                            if (i < options.lastIndex) RowDivider()
                        }
                    }
                    section {
                        ToggleRow(L("Schichtbilder"), conf.showImages) { change(conf.copy(showImages = it)) }
                        RowDivider()
                        ToggleRow(L("Arbeitszeiten"), conf.showTimes) { change(conf.copy(showTimes = it)) }
                        RowDivider()
                        ToggleRow(L("Stunden-Summe"), conf.showHours) { change(conf.copy(showHours = it)) }
                        RowDivider()
                        ToggleRow(L("Frei und Urlaub anzeigen"), conf.showFree) { change(conf.copy(showFree = it)) }
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // Show the new settings right away (also when leaving with "back").
        if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) Widgets.updateAll(this)
    }
}

@Composable
private fun Choice(title: String, checked: Boolean, onClick: () -> Unit) =
    ListRow(title, trailing = { if (checked) Icon(Icons.Filled.Check, null, tint = Tok.accent) }, onClick = onClick)
