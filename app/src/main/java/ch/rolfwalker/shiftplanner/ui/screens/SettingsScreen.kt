package ch.rolfwalker.shiftplanner.ui.screens

import androidx.core.app.NotificationManagerCompat
import ch.rolfwalker.shiftplanner.notify.Channels
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings as SystemSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import ch.rolfwalker.shiftplanner.BuildConfig
import ch.rolfwalker.shiftplanner.core.AppLanguage
import ch.rolfwalker.shiftplanner.core.DateFormatOption
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.HolidayRegion
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Lang
import ch.rolfwalker.shiftplanner.core.PlanData
import ch.rolfwalker.shiftplanner.core.Settings
import ch.rolfwalker.shiftplanner.core.ShiftImages
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.core.TimeFormatOption
import ch.rolfwalker.shiftplanner.core.TimeMath
import ch.rolfwalker.shiftplanner.services.AlarmService
import ch.rolfwalker.shiftplanner.services.CalendarInfo
import ch.rolfwalker.shiftplanner.services.CalendarSync
import ch.rolfwalker.shiftplanner.services.LiveShift
import ch.rolfwalker.shiftplanner.services.NotificationService
import ch.rolfwalker.shiftplanner.services.ServerSync
import ch.rolfwalker.shiftplanner.services.SyncCoordinator
import ch.rolfwalker.shiftplanner.ui.ListRow
import ch.rolfwalker.shiftplanner.ui.ListScreen
import ch.rolfwalker.shiftplanner.ui.LocalNav
import ch.rolfwalker.shiftplanner.ui.RowDivider
import ch.rolfwalker.shiftplanner.ui.SettingsArt
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.ui.ToggleRow
import ch.rolfwalker.shiftplanner.ui.headerSection
import ch.rolfwalker.shiftplanner.ui.section
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Settings (SettingsView.swift): appearance, public holidays, reminders, alarms, shift images, live notification,
 * calendar, data (backup/restore) and "delete all". iCloud sync does not exist on Android, so there are no sync rows.
 */
@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val nav = LocalNav.current
    @Suppress("UNUSED_VARIABLE") val rev = Settings.revision // re-compose on every settings change

    // Refreshed on every resume (e.g. coming back from the system settings).
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose { } }

    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var alarmMessage by remember { mutableStateOf<String?>(null) }
    var calendars by remember { mutableStateOf<List<CalendarInfo>>(emptyList()) }

    val notifState = remember(tick) { NotifPermission.state(ctx) }
    val calendarAuthorized = remember(tick) { CalendarSync.hasPermission(ctx) }
    LaunchedEffect(tick, calendarAuthorized) {
        calendars = if (calendarAuthorized) withContext(Dispatchers.IO) { runCatching { CalendarSync.writableCalendars(ctx) }.getOrDefault(emptyList()) } else emptyList()
    }

    fun change(key: String, value: Any?) {
        Settings.set(key, value)
        SyncCoordinator.run(ctx)
    }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        Settings.set(NotifPermission.ASKED, true)
        tick++
        SyncCoordinator.run(ctx)
    }
    val alarmNotifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        Settings.set(NotifPermission.ASKED, true)
        tick++
        change(Settings.Key.alarmEnabled, granted)
    }
    val calendarLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.all { it }) error = null
        else error = L("Kalenderzugriff wurde nicht erlaubt. Du kannst ihn in den Systemeinstellungen ändern.")
        tick++
    }

    ListScreen(L("Einstellungen")) {
        headerSection { SettingsArt() }

        // ---- Darstellung
        section(L("Darstellung")) {
            OptPickerRow(
                L("Sprache"),
                listOf(AppLanguage.SYSTEM.raw to L("Systemsprache"), AppLanguage.DE.raw to "Deutsch", AppLanguage.EN.raw to "English"),
                Settings.language ?: AppLanguage.SYSTEM.raw,
            ) { change(Settings.Key.language, it) }
            RowDivider()
            OptPickerRow(
                L("Datumsformat"),
                DateFormatOption.entries.map { it.raw to "${it.pattern.lowercase()}  ·  ${Fmt.pattern(it.pattern, LocalDate.now())}" },
                Fmt.dateOption.raw,
            ) { change(Settings.Key.dateFormat, it) }
            RowDivider()
            OptPickerRow(
                L("Zeitformat"),
                listOf(TimeFormatOption.H24.raw to "24 h  ·  18:30", TimeFormatOption.H12.raw to "12 h  ·  6:30 PM"),
                Fmt.timeOption.raw,
            ) { change(Settings.Key.timeFormat, it) }
        }

        // ---- Feiertage
        section(L("Feiertage"), L("Feiertage erscheinen rot im Kalender, in der Woche und in der Jahresübersicht. Sie werden auf dem Gerät berechnet.")) {
            OptPickerRow(L("Region"), HolidayRegion.entries.map { it.raw to L(it.title) }, HolidayRegion.of(Settings.holidayRegion).raw) {
                change(Settings.Key.holidayRegion, it)
            }
        }

        // ---- Erinnerungen
        section(
            L("Erinnerungen"),
            L("Erinnerungen werden auf dem Gerät geplant und funktionieren ohne Internet. Frei- und Urlaubstage lösen keine Erinnerung aus. Die Mitteilung nach Schichtende bietet «Wie geplant» zum schnellen Bestätigen deiner Zeiten an."),
        ) {
            when (notifState) {
                NotifAuth.DENIED -> DeniedBlock(L("Mitteilungen sind für Shiftplanner ausgeschaltet.")) { openNotificationSettings(ctx) }
                NotifAuth.NOT_DETERMINED -> ListRow(L("Mitteilungen erlauben"), titleColor = Tok.accent, onClick = {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                })
                NotifAuth.AUTHORIZED -> {
                    ToggleRow(L("Erinnerung am Vortag"), Settings.dayBeforeReminder) { change(Settings.Key.dayBeforeReminder, it) }
                    if (Settings.dayBeforeReminder) {
                        RowDivider()
                        OptTimeRow(L("Uhrzeit"), Settings.reminderTime) { change(Settings.Key.reminderTime, it) }
                    }
                    RowDivider()
                    OptPickerRow(L("Vor Dienstbeginn"), LEAD_OPTIONS.map { it to if (it == 0) L("Aus") else L("%d Min.", it) }, Settings.startReminderMinutes) {
                        change(Settings.Key.startReminderMinutes, it)
                    }
                    RowDivider()
                    ToggleRow(L("Zeiterfassung nach Schichtende"), Settings.timeEntryReminder) { change(Settings.Key.timeEntryReminder, it) }
                    RowDivider()
                    ListRow(L("Testmitteilung senden"), titleColor = Tok.accent, onClick = { NotificationService.sendTest(ctx) })
                }
            }
        }

        // ---- Wecker
        section(
            L("Wecker"),
            L("Stellt für die nächsten 14 Tage automatisch Wecker, die auch im Stumm- oder Fokus-Modus klingeln. Ändert sich der Plan, werden die Wecker angepasst. Diese Wecker erscheinen nicht in der Uhr-App, sondern nur hier."),
        ) {
            if (!AlarmService.canSchedule(ctx)) {
                DeniedBlock(L("Wecker sind für Shiftplanner ausgeschaltet.")) { openAppSettings(ctx) }
            } else {
                val enabled = Settings.alarmEnabled
                ToggleRow(L("Wecker vor Frühschichten"), enabled) { on ->
                    if (on) {
                        when {
                            NotificationService.isAuthorized(ctx) -> change(Settings.Key.alarmEnabled, true)
                            notifState == NotifAuth.NOT_DETERMINED -> alarmNotifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            else -> openNotificationSettings(ctx)
                        }
                    } else {
                        Settings.set(Settings.Key.alarmEnabled, false)
                        AlarmService.cancelAll(ctx)
                        SyncCoordinator.run(ctx)
                    }
                }
                if (enabled) {
                    // Without the notification the alarm rings, but neither «Stopp» nor the full screen appears.
                    val alarmChannelOff = NotificationManagerCompat.from(ctx).getNotificationChannelCompat(Channels.ALARM)
                        ?.importance == NotificationManagerCompat.IMPORTANCE_NONE
                    if (!NotificationService.isAuthorized(ctx) || alarmChannelOff) {
                        RowDivider()
                        DeniedBlock(
                            if (Lang.current == AppLanguage.EN) "Notifications for alarms are off: a ringing alarm shows no Stop button. Open the app to stop it."
                            else "Mitteilungen für Wecker sind ausgeschaltet: Ein klingelnder Wecker zeigt keine Stopp-Taste. Zum Stoppen die App öffnen.",
                        ) { openNotificationSettings(ctx) }
                    }
                    if (!AlarmService.canUseFullScreen(ctx)) {
                        RowDivider()
                        ListRow(
                            if (Lang.current == AppLanguage.EN) "Allow full-screen alarms" else "Vollbild-Wecker erlauben",
                            if (Lang.current == AppLanguage.EN) "Without this permission the alarm only rings as a notification."
                            else "Ohne diese Berechtigung klingelt der Wecker nur als Mitteilung.",
                            titleColor = Tok.accent, chevron = true,
                            onClick = { AlarmService.fullScreenSettingsIntent(ctx)?.let { runCatching { ctx.startActivity(it) } } },
                        )
                    }
                    RowDivider()
                    OptPickerRow(L("Wecken vor Dienstbeginn"), ALARM_LEAD_OPTIONS.map { it to L("%d Min.", it) }, Settings.alarmLeadMinutes) {
                        change(Settings.Key.alarmLeadMinutes, it)
                    }
                    RowDivider()
                    OptPickerRow(L("Nur Schichten vor"), ALARM_START_OPTIONS.map { it to L("%s Uhr", Fmt.clock(TimeMath.clock(it))) }, Settings.alarmMaxStartMinutes) {
                        change(Settings.Key.alarmMaxStartMinutes, it)
                    }
                    RowDivider()
                    val alarms = AlarmService.scheduled()
                    if (alarms.isEmpty()) {
                        Footnote(L("Aktuell ist kein Wecker gestellt: In den nächsten 14 Tagen beginnt keine Schicht vor der gewählten Uhrzeit, oder die Weckzeit liegt schon in der Vergangenheit."))
                    } else {
                        alarms.take(7).forEach { a ->
                            val fire = LocalDateTime.ofInstant(Instant.ofEpochMilli(a.fire), ZoneId.systemDefault())
                            ListRow(
                                "${Fmt.weekdayDate(fire.toLocalDate())} · ${Fmt.time(fire)}",
                                leading = { Icon(Icons.Filled.Alarm, null, tint = Tok.orange) },
                                trailing = { Text(a.code, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = Tok.secondary) },
                            )
                        }
                        if (alarms.size > 7) Footnote(L("… und %d weitere", alarms.size - 7))
                    }
                    RowDivider()
                    ListRow(L("Testwecker in 1 Minute"), leading = { Icon(Icons.Filled.Alarm, null, tint = Tok.accent) }, titleColor = Tok.accent, onClick = {
                        AlarmService.lastError = null
                        AlarmService.scheduleTest(ctx)
                        alarmMessage = if (AlarmService.lastError == null) L("Testwecker klingelt in einer Minute.") else L("Der Testwecker konnte nicht gestellt werden.")
                    })
                    alarmMessage?.let { Footnote(it) }
                    AlarmService.lastError?.let { Footnote(it, Tok.red) }
                }
            }
        }

        // ---- Schichtbilder
        section {
            ListRow(L("Schichtbilder"), leading = { Icon(Icons.Filled.AutoFixHigh, null, tint = Tok.accent) }, chevron = true,
                onClick = { nav.push { ImageSettingsScreen() } })
        }

        // ---- Live Activity (ongoing notification on Android)
        section(
            L("Live Activity"),
            if (LiveShift.isAvailable) L("Zeigt die laufende Schicht mit Restzeit auf dem Sperrbildschirm und in der Dynamic Island. Sie startet automatisch zum Dienstbeginn.")
            else L("Live Activities sind in den Systemeinstellungen für Shiftplanner ausgeschaltet."),
        ) {
            ToggleRow(L("Laufende Schicht anzeigen"), Settings.liveActivities, enabled = LiveShift.isAvailable) { change(Settings.Key.liveActivities, it) }
            if (BuildConfig.DEBUG) {
                RowDivider()
                ListRow(L("Live Activity jetzt testen"), titleColor = Tok.accent, onClick = {
                    runCatching { LiveShift.startPreview(ctx); error = null }.onFailure { error = "Live Activity: ${it.localizedMessage}" }
                })
            }
        }

        // ---- Kalender
        section(
            L("Kalender"),
            L("Funktioniert mit jedem Konto, das in iOS-Kalender eingerichtet ist (iCloud, Google, CalDAV, Exchange). Die App verändert nur Einträge, die sie selbst angelegt hat."),
        ) {
            if (!calendarAuthorized) {
                ListRow(L("Kalenderzugriff erlauben"), titleColor = Tok.accent, onClick = {
                    calendarLauncher.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
                })
            } else {
                val calendarID = Settings.calendarID
                OptPickerRow(
                    L("Zielkalender"),
                    listOf("" to L("Keiner")) + calendars.map { it.id.toString() to "${it.name} (${it.account})" },
                    calendarID,
                ) { id ->
                    if (id != calendarID && Settings.calendarSync) CalendarSync.removeAllEvents(ctx)
                    if (id.isEmpty() && Settings.calendarSync) Settings.set(Settings.Key.calendarSync, false)
                    change(Settings.Key.calendarID, id)
                }
                if (calendars.none { it.name == CalendarSync.CALENDAR_TITLE }) {
                    RowDivider()
                    ListRow(L("Kalender «Shiftplanner» anlegen"), titleColor = Tok.accent, onClick = {
                        val id = runCatching { CalendarSync.createAppCalendar(ctx) }.getOrNull()
                        if (id != null) {
                            Settings.set(Settings.Key.calendarID, id.toString())
                            change(Settings.Key.calendarSync, true)
                            tick++
                        } else error = L("Kalenderzugriff wurde nicht erlaubt. Du kannst ihn in den Systemeinstellungen ändern.")
                    })
                }
                RowDivider()
                ToggleRow(L("Schichten in Kalender eintragen"), Settings.calendarSync, enabled = calendarID.isNotEmpty()) { on ->
                    if (!on) CalendarSync.removeAllEvents(ctx)
                    change(Settings.Key.calendarSync, on)
                }
            }
        }

        item { DataSection() }

        section(L("Daten")) {
            ListRow(L("Alle Daten löschen"), titleColor = Tok.red, onClick = { confirmDelete = true })
        }

        error?.let { e -> section { Text(e, color = Tok.red, modifier = Modifier.padding(16.dp)) } }
    }

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(L("Alle Schichten und Schichtarten löschen?")) },
        text = {
            Text(
                L("Das kann nicht rückgängig gemacht werden. Kalendereinträge der App werden ebenfalls entfernt.") +
                    if (ServerSync.connected) "\n\n" + ch.rolfwalker.shiftplanner.data.tr(
                        "Das gilt nur für dieses Gerät: Es wird vom Server getrennt, der gemeinsame Plan dort bleibt erhalten.",
                        "This only affects this device: it is disconnected from the server, the shared plan there is kept.",
                    ) else "",
            )
        },
        confirmButton = {
            TextButton(onClick = { confirmDelete = false; deleteAll(ctx) }) { Text(L("Alles löschen"), color = Tok.red) }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(L("Abbrechen")) } },
    )
}

private val LEAD_OPTIONS = listOf(0, 15, 30, 60, 90, 120)
private val ALARM_LEAD_OPTIONS = listOf(30, 45, 60, 90, 120, 150)
private val ALARM_START_OPTIONS = listOf(7 * 60, 8 * 60, 9 * 60, 10 * 60, 12 * 60)

/** UNAuthorizationStatus equivalent. */
internal enum class NotifAuth { AUTHORIZED, NOT_DETERMINED, DENIED }

/** Notification permission state shared by settings and onboarding. */
internal object NotifPermission {
    const val ASKED = "askedNotificationPermission"

    fun state(ctx: Context): NotifAuth {
        if (NotificationService.isAuthorized(ctx)) return NotifAuth.AUTHORIZED
        if (Build.VERSION.SDK_INT < 33) return NotifAuth.DENIED
        val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (granted) return NotifAuth.DENIED // permission granted but switched off in the system settings
        val asked = Settings.bool(NotifPermission.ASKED)
        val activity = ctx.findActivity()
        // After a denial Android only shows the dialog again while a rationale is suggested; otherwise it's "denied".
        return if (!asked || activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == true) NotifAuth.NOT_DETERMINED
        else NotifAuth.DENIED
    }
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

private fun openNotificationSettings(ctx: Context) {
    val i = Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(SystemSettings.EXTRA_APP_PACKAGE, ctx.packageName)
    runCatching { ctx.startActivity(i) }.onFailure { openAppSettings(ctx) }
}

private fun openAppSettings(ctx: Context) {
    runCatching { ctx.startActivity(Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))) }
}

@Composable
private fun DeniedBlock(text: String, open: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text, color = Tok.label)
        TextButton(onClick = open, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text(L("In den Systemeinstellungen öffnen")) }
    }
}

@Composable
private fun Footnote(text: String, color: androidx.compose.ui.graphics.Color = Tok.secondary) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = color, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))

/** Deletes all shifts, types, wishes, swaps, time entries and vacations (and the app's calendar entries). */
private fun deleteAll(ctx: Context) {
    ServerSync.disconnect(ctx) // only this device is cleared, the shared plan on the server stays
    if (Settings.calendarSync) CalendarSync.removeAllEvents(ctx)
    Store.data.shiftTypes.forEach { ShiftImages.delete(it.uuid) }
    Store.replaceAll(PlanData())
    Settings.set("didSeedShiftTypes", true)
}
