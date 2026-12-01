package ch.rolfwalker.shiftplanner.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import ch.rolfwalker.shiftplanner.core.DayKey
import ch.rolfwalker.shiftplanner.core.Fmt
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Settings
import ch.rolfwalker.shiftplanner.core.Store
import ch.rolfwalker.shiftplanner.core.WorkTime
import ch.rolfwalker.shiftplanner.core.WorkTimeConfig
import ch.rolfwalker.shiftplanner.ui.ListRow
import ch.rolfwalker.shiftplanner.ui.ListScreen
import ch.rolfwalker.shiftplanner.ui.LocalNav
import ch.rolfwalker.shiftplanner.ui.NavRow
import ch.rolfwalker.shiftplanner.ui.RowDivider
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.ui.section
import java.time.LocalDate

/** Hours and balance: target/actual per month, surcharges, yearly balance and vacation balance (HoursView.swift). */
@Composable
fun HoursScreen() {
    val nav = LocalNav.current
    var monthKey by rememberSaveable { mutableStateOf(DayKey.key(DayKey.monthStart(DayKey.todayDate))) }
    val month = LocalDate.parse(monthKey)
    Settings.revision
    val config = WorkTimeConfig()
    val types = Store.typesByDate
    val entries = Store.timeEntriesByDate
    val b = WorkTime.month(month, types, config, entries)
    val year = month.year
    val cumulative = WorkTime.cumulativeBalance(month, types, config, entries)
    val taken = WorkTime.vacationDaysTaken(year, types)

    ListScreen(L("Stunden und Saldo")) {
        item { WorkMonthSwitcher(month) { monthKey = DayKey.key(it) } }

        item {
            WorkTiles(footer = L("Tage ohne Eintrag zählen nicht als Arbeit. Erfasste Zeiten ersetzen die geplanten Zeiten. Das Soll umfasst Montag bis Freitag ohne Feiertage.")) {
                WorkTile(L("Soll"), DayKey.hoursString(b.target), Tok.gray)
                WorkTile(L("Ist"), DayKey.hoursString(b.actual), Tok.blue)
                WorkTile(L("Saldo"), WorkTime.signedHours(b.balance), if (b.balance < -0.05) Tok.red else Tok.green)
            }
        }

        section(header = L("Ist im Detail")) {
            WorkValueRow(L("Gearbeitet"), L("%s Std. · %d Tage", DayKey.hoursString(b.worked), b.workDays)); RowDivider()
            WorkValueRow(L("Ferien als Gutschrift"), L("%s Std. · %d Tage", DayKey.hoursString(b.vacationCredit), b.vacationDays)); RowDivider()
            WorkValueRow(L("Zuschlag Nacht"), L("%s Std.", DayKey.hoursString(b.nightBonus))); RowDivider()
            WorkValueRow(L("Zuschlag Wochenende"), L("%s Std.", DayKey.hoursString(b.weekendBonus))); RowDivider()
            WorkValueRow(L("Zuschlag Feiertag"), L("%s Std.", DayKey.hoursString(b.holidayBonus)))
        }

        section(header = L("Jahressaldo %s", year.toString())) {
            WorkValueRow(L("Übertrag Jahresbeginn"), L("%s Std.", WorkTime.signedHours(config.carryOverHours))); RowDivider()
            WorkValueRow(
                L("Saldo bis Ende %s", Fmt.pattern("LLLL", month)), L("%s Std.", WorkTime.signedHours(cumulative)),
                bold = true, valueColor = if (cumulative < -0.05) Tok.red else Tok.green,
            )
        }

        section(header = L("Ferienguthaben %s", year.toString())) {
            WorkValueRow(L("Anspruch"), L("%s Tage", DayKey.hoursString(config.vacationDaysPerYear))); RowDivider()
            WorkValueRow(L("Eingetragen"), L("%d Tage", taken)); RowDivider()
            WorkValueRow(L("Noch offen"), L("%s Tage", DayKey.hoursString(config.vacationDaysPerYear - taken)), bold = true)
        }

        section(footer = L("Pensum, Sollstunden und Zuschläge sind Platzhalter. Bitte nach dem gültigen GAV und Arbeitsvertrag anpassen.")) {
            NavRow(Icons.Filled.Tune, Tok.accent, L("Arbeitszeit einstellen")) { nav.push { WorkTimeSettingsScreen() } }
        }
    }
}

/** Pensum, target hours, carry-over, vacation entitlement and surcharges (placeholders) – WorkTimeSettingsView. */
@Composable
fun WorkTimeSettingsScreen() {
    Settings.revision
    val k = Settings.Key
    @Composable
    fun number(title: String, key: String, default: Double) =
        WorkNumberRow(title, Settings.double(key, default)) { v -> if (v != null) Settings.set(key, v) }

    ListScreen(L("Arbeitszeit")) {
        section(
            header = L("Arbeitszeit"),
            footer = L("Soll pro Tag = Wochen-Sollstunden × Pensum ÷ 5. Der Übertrag ist der Stundensaldo zu Jahresbeginn."),
        ) {
            number(L("Pensum (%)"), k.workPensum, 100.0); RowDivider()
            number(L("Wochen-Sollstunden bei 100 %"), k.workWeeklyHours, 42.0); RowDivider()
            number(L("Übertrag Stundensaldo (Std.)"), k.workCarryOver, 0.0); RowDivider()
            number(L("Ferienanspruch (Tage pro Jahr)"), k.workVacationDays, 25.0)
        }
        section(
            header = L("Zuschläge"),
            footer = L("Die Zuschläge werden als Zeitgutschrift auf die gearbeiteten Stunden gerechnet. Die vorgegebenen Werte sind Platzhalter: Bitte nach dem gültigen GAV anpassen."),
        ) {
            WorkTimeRow(L("Nachtzeit von"), Settings.double(k.nightStartMinutes, 23 * 60.0).toInt()) { Settings.set(k.nightStartMinutes, it.toDouble()) }
            RowDivider()
            WorkTimeRow(L("Nachtzeit bis"), Settings.double(k.nightEndMinutes, 6 * 60.0).toInt()) { Settings.set(k.nightEndMinutes, it.toDouble()) }
            RowDivider()
            number(L("Zuschlag Nacht (%)"), k.nightPercent, 10.0); RowDivider()
            number(L("Zuschlag Samstag (%)"), k.saturdayPercent, 0.0); RowDivider()
            number(L("Zuschlag Sonntag (%)"), k.sundayPercent, 25.0); RowDivider()
            number(L("Zuschlag Feiertag (%)"), k.holidayPercent, 25.0)
        }
        section {
            ListRow(L("Auf Platzhalter zurücksetzen"), titleColor = Tok.red, onClick = {
                Settings.set(k.workPensum, 100.0); Settings.set(k.workWeeklyHours, 42.0)
                Settings.set(k.workCarryOver, 0.0); Settings.set(k.workVacationDays, 25.0)
                Settings.set(k.nightStartMinutes, 23 * 60.0); Settings.set(k.nightEndMinutes, 6 * 60.0)
                Settings.set(k.nightPercent, 10.0); Settings.set(k.saturdayPercent, 0.0)
                Settings.set(k.sundayPercent, 25.0); Settings.set(k.holidayPercent, 25.0)
            })
        }
    }
}
