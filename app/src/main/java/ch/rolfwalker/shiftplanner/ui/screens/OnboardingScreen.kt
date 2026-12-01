package ch.rolfwalker.shiftplanner.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings as SystemSettings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.mutableStateSetOf
import ch.rolfwalker.shiftplanner.ai.OpenAIKey
import ch.rolfwalker.shiftplanner.core.AppLanguage
import ch.rolfwalker.shiftplanner.core.DateFormatOption
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Lang
import ch.rolfwalker.shiftplanner.core.Settings
import ch.rolfwalker.shiftplanner.core.ShiftTemplate
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.core.TimeFormatOption
import ch.rolfwalker.shiftplanner.services.CalendarSync
import ch.rolfwalker.shiftplanner.services.NotificationService
import ch.rolfwalker.shiftplanner.services.SyncCoordinator
import ch.rolfwalker.shiftplanner.ui.ArtPalette
import ch.rolfwalker.shiftplanner.ui.BellArt
import ch.rolfwalker.shiftplanner.ui.CalendarArt
import ch.rolfwalker.shiftplanner.ui.ImageGenArt
import ch.rolfwalker.shiftplanner.ui.ReadyArt
import ch.rolfwalker.shiftplanner.ui.RowDivider
import ch.rolfwalker.shiftplanner.ui.ShiftArt
import ch.rolfwalker.shiftplanner.ui.ShiftsArt
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.ui.WelcomeArt
import ch.rolfwalker.shiftplanner.ui.WidgetsArt
import kotlinx.coroutines.launch

private const val PAGE_COUNT = 7

/**
 * State that survives the UI rebuild after a language change (MainActivity keys the whole UI on the language,
 * which would otherwise reset the onboarding to the first page).
 */
private object OnboardingState {
    var page = 0
    val picked = mutableStateSetOf(0, 1, 2, 3, 4)
}

/** Onboarding (OnboardingView.swift): 7 pages with language menu, skip, page dots and permission buttons. */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val rev = Settings.revision
    val pager = rememberPagerState(initialPage = OnboardingState.page) { PAGE_COUNT }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { OnboardingState.page = it } }
    BackHandler(enabled = pager.currentPage > 0) { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }

    // The app seeds the demo types on first start; as long as they are untouched the user picks here (like iOS,
    // where the types are only created by the onboarding).
    val types = Store.types
    val seededUntouched = types.isNotEmpty() && Settings.bool("didSeedShiftTypes") && Store.data.shifts.isEmpty() &&
        types.map { it.code }.toSet() == ShiftTemplate.demo.map { it.code }.toSet() && types.none { it.hasImage }
    val showPicker = types.isEmpty() || seededUntouched

    var notificationsOK by remember { mutableStateOf(NotificationService.isAuthorized(ctx)) }
    var calendarOK by remember { mutableStateOf(CalendarSync.hasPermission(ctx) && Settings.calendarID.isNotEmpty()) }
    var openAIKey by remember { mutableStateOf(runCatching { OpenAIKey.load() }.getOrNull() ?: "") }

    fun finish() {
        if (showPicker) {
            val chosen = ShiftTemplate.demo.withIndex().filter { it.index in OnboardingState.picked }
                .mapIndexed { order, t -> t.value.makeType(order) }
            Store.replaceAll(Store.data.copy(shiftTypes = chosen))
        }
        OnboardingState.page = 0
        SyncCoordinator.run(ctx)
        onDone()
    }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        Settings.set(NotifPermission.ASKED, true)
        notificationsOK = NotificationService.isAuthorized(ctx)
    }
    val calendarLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (!result.values.all { it } || !CalendarSync.hasPermission(ctx)) return@rememberLauncherForActivityResult
        if (Settings.calendarID.isEmpty()) runCatching { CalendarSync.createAppCalendar(ctx) }.getOrNull()?.let { Settings.set(Settings.Key.calendarID, it.toString()) }
        Settings.set(Settings.Key.calendarSync, Settings.calendarID.isNotEmpty())
        calendarOK = Settings.calendarSync
    }

    Column(Modifier.fillMaxSize().background(Tok.background).safeDrawingPadding()) {
        TopBar(showSkip = pager.currentPage < PAGE_COUNT - 1, onSkip = ::finish)
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { page ->
            when (page) {
                0 -> PageLayout({ WelcomeArt() }, L("Willkommen bei Shiftplanner"),
                    L("Deine Schichten im Griff: planen, erinnern und im Blick behalten, auf iPhone und iPad. Alles bleibt auf deinen Geräten."))
                1 -> PageLayout({ ShiftsArt() }, L("Deine Schichtarten"),
                    L("Wähle die Schichten, die du brauchst. Zeiten, Pausen und Farben kannst du später jederzeit anpassen oder eigene Arten hinzufügen.")) {
                    if (showPicker) TemplatePicker()
                }
                2 -> PageLayout({ ImageGenArt() }, L("Schichtbilder mit OpenAI"),
                    L("Optional: Mit deinem eigenen OpenAI-Schlüssel entstehen die Schichtbilder in hoher Qualität und bleiben nah am Referenzbild. Ohne Schlüssel nutzt die App Image Playground auf dem Gerät.")) {
                    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        TextField(
                            openAIKey, { v -> openAIKey = v; runCatching { OpenAIKey.save(v) } },
                            Modifier.fillMaxWidth().background(Tok.card, RoundedCornerShape(14.dp)),
                            placeholder = { Text(L("OpenAI-API-Schlüssel (sk-…)"), color = Tok.tertiary) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                            shape = RoundedCornerShape(14.dp),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Tok.card, unfocusedContainerColor = Tok.card,
                                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                            ),
                        )
                        Text(
                            L("Empfohlenes Modell: gpt-image-1. Modell und Qualität änderst du später unter Mehr › Schichtbilder. Der Schlüssel bleibt im Schlüsselbund dieses Geräts; beim Erzeugen werden Beschreibung und Referenzbild an OpenAI gesendet."),
                            style = MaterialTheme.typography.bodySmall, color = Tok.secondary, textAlign = TextAlign.Center,
                        )
                    }
                }
                3 -> PageLayout({ BellArt() }, L("Erinnerungen"),
                    L("Am Vortag um 18:00 und kurz vor Dienstbeginn. Die Erinnerungen werden auf dem Gerät geplant und funktionieren ohne Internet.")) {
                    PermissionButton(notificationsOK, L("Mitteilungen erlauben"), L("Mitteilungen erlaubt"), Icons.Filled.Notifications) {
                        if (Build.VERSION.SDK_INT >= 33 && NotifPermission.state(ctx) == NotifAuth.NOT_DETERMINED) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else runCatching {
                            ctx.startActivity(Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(SystemSettings.EXTRA_APP_PACKAGE, ctx.packageName))
                        }
                    }
                }
                4 -> PageLayout({ CalendarArt() }, L("Kalender-Sync"),
                    L("Trage deine Schichten automatisch in einen Kalender ein, zum Beispiel iCloud, Google oder dein Firmenkonto. Die App legt dafür einen eigenen Kalender «Shiftplanner» an.")) {
                    PermissionButton(calendarOK, L("Kalender verbinden"), L("Kalender verbunden"), Icons.Filled.CalendarMonth) {
                        calendarLauncher.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
                    }
                }
                5 -> PageLayout({ WidgetsArt() }, L("Widgets und Live Activity"),
                    L("Füge Widgets auf Home- und Sperrbildschirm hinzu: gedrückt halten, «+» tippen, «Shiftplanner» wählen. Während einer Schicht zeigt die Live Activity die Restzeit auf dem Sperrbildschirm und in der Dynamic Island."))
                else -> PageLayout({ ReadyArt() }, L("Alles bereit"),
                    L("Teile jetzt deine erste Schicht ein: Tab «Einteilen», Schichtart wählen und Tage antippen. Die Einstellungen findest du unter «Mehr».")) {
                    Column(Modifier.padding(horizontal = 24.dp).fillMaxWidth().background(Tok.card, RoundedCornerShape(14.dp))) {
                        OptPickerRow(L("Datumsformat"), DateFormatOption.entries.map { it.raw to it.pattern.lowercase() }, Fmt.dateOption.raw) {
                            Settings.set(Settings.Key.dateFormat, it)
                        }
                        RowDivider()
                        OptPickerRow(L("Zeitformat"), listOf(TimeFormatOption.H24.raw to "24 h", TimeFormatOption.H12.raw to "12 h"), Fmt.timeOption.raw) {
                            Settings.set(Settings.Key.timeFormat, it)
                        }
                    }
                }
            }
        }
        BottomBar(pager.currentPage) {
            if (pager.currentPage < PAGE_COUNT - 1) scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } else finish()
        }
    }
}

@Composable
private fun TopBar(showSkip: Boolean, onSkip: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Box {
            Row(
                Modifier.background(Tok.fill, RoundedCornerShape(50)).clickable { menu = true }.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Filled.Public, null, tint = Tok.accent, modifier = Modifier.size(18.dp))
                Text(if (Lang.current == AppLanguage.DE) "Deutsch" else "English", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = Tok.accent)
            }
            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                listOf(AppLanguage.SYSTEM to L("Systemsprache"), AppLanguage.DE to "Deutsch", AppLanguage.EN to "English").forEach { (lang, title) ->
                    DropdownMenuItem(
                        text = { Text(title) },
                        trailingIcon = { if (Settings.language == lang.raw) Icon(Icons.Filled.CheckCircle, null, tint = Tok.accent) },
                        onClick = { menu = false; Settings.set(Settings.Key.language, lang.raw) },
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f))
        if (showSkip) TextButton(onClick = onSkip) { Text(L("Überspringen"), color = Tok.secondary) }
    }
}

@Composable
private fun BottomBar(page: Int, onNext: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 16.dp, top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            for (i in 0 until PAGE_COUNT) {
                val w by animateDpAsState(if (i == page) 22.dp else 7.dp, label = "dot")
                val c by animateColorAsState(if (i == page) Tok.accent else Tok.secondary.copy(alpha = 0.3f), label = "dotColor")
                Box(Modifier.size(w, 7.dp).background(c, RoundedCornerShape(50)))
            }
        }
        Button(onClick = onNext, modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth().heightIn(min = 50.dp), shape = RoundedCornerShape(14.dp)) {
            Text(if (page == PAGE_COUNT - 1) L("Los geht's") else L("Weiter"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun PageLayout(art: @Composable () -> Unit, title: String, text: String, extra: @Composable ColumnScope.() -> Unit = {}) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val minH = maxHeight
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.widthIn(max = 520.dp).fillMaxWidth().heightIn(min = minH).padding(bottom = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
            ) {
                Box(Modifier.padding(top = 4.dp)) { art() }
                Column(Modifier.padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, color = Tok.label)
                    Text(text, style = MaterialTheme.typography.bodyLarge, color = Tok.secondary, textAlign = TextAlign.Center)
                }
                extra()
            }
        }
    }
}

@Composable
private fun TemplatePicker() {
    val picked = OnboardingState.picked
    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ShiftTemplate.demo.forEachIndexed { i, t ->
            val on = i in picked
            Row(
                Modifier.fillMaxWidth().background(Tok.card, RoundedCornerShape(14.dp))
                    .clickable { if (on) picked.remove(i) else picked.add(i) }.padding(10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ShiftArt(t.code, t.colorHex, null, size = 40.dp)
                Text(L(t.name), color = Tok.label, modifier = Modifier.weight(1f))
                Text(t.timeRange, style = MaterialTheme.typography.labelMedium, color = Tok.secondary)
                Icon(if (on) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, null, tint = if (on) Tok.accent else Tok.secondary)
            }
        }
    }
}

@Composable
private fun PermissionButton(done: Boolean, title: String, doneTitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, action: () -> Unit) {
    Row(
        Modifier.background(if (done) ArtPalette.vacation.copy(alpha = 0.25f) else Tok.accent.copy(alpha = 0.14f), RoundedCornerShape(50))
            .clickable(enabled = !done, onClick = action).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(if (done) Icons.Filled.CheckCircle else icon, null, tint = if (done) Tok.secondary else Tok.accent, modifier = Modifier.size(20.dp))
        Text(if (done) doneTitle else title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            color = if (done) Tok.secondary else Tok.accent)
    }
}
