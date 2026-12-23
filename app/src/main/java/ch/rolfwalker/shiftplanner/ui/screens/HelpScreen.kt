package ch.rolfwalker.shiftplanner.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ch.rolfwalker.shiftplanner.core.AppLanguage
import ch.rolfwalker.shiftplanner.core.L
import ch.rolfwalker.shiftplanner.core.Lang
import ch.rolfwalker.shiftplanner.ui.IllustratedHeader
import ch.rolfwalker.shiftplanner.ui.Screen
import ch.rolfwalker.shiftplanner.ui.Tok
import ch.rolfwalker.shiftplanner.ui.WelcomeArt

/**
 * Help (HelpView.swift): illustrated header and tip cards in an adaptive grid.
 * Cards about features that do not exist on Android (Siri/Shortcuts, Focus automation, Apple Watch) are left out.
 */
private val cards: List<Pair<String, String>> = listOf(
    "Schichtarten selbst definieren" to "Code (F2, S1, N …), Start, Ende und Pause sind frei. Die Netto-Stunden rechnet die App.",
    "Einteilen" to "Unter Einteilen eine Schichtart wählen und Tage antippen. Auf dem iPad kannst du die Art auch auf einen Tag ziehen.",
    "Woche wischen" to "In der Wochenansicht wischst du nach links oder rechts, um die Woche zu wechseln. Tippe einen Tag, um die Schicht zu ändern.",
    "Nachtdienst" to "Endet die Zeit vor dem Start (z. B. 22:00–06:00), liegt die Schicht über Mitternacht.",
    "Erinnerungen" to "Am Vortag und vor Dienstbeginn. Zeit und Vorlauf stellst du unter Mehr › Einstellungen ein.",
    "Kalender-Sync" to "Die App trägt deine Schichten in einen Kalender ein (iCloud, Google, CalDAV, Exchange). Änderungen werden sofort übernommen.",
    "Mehrere Geräte" to "Unter Mehr › Einstellungen › Server verbindest du die App mit deinem Server. Alle verbundenen Geräte zeigen dann dieselben Schichten und Bilder. Ohne Internet planst du weiter, der Abgleich folgt später.",
    "Widgets und Live Activity" to "Widgets: Home-Bildschirm gedrückt halten, «+» tippen, «Shiftplanner» wählen. Während einer Schicht zeigt die Live Activity die Restzeit.",
    "Feiertage" to "Feiertage erscheinen rot im Kalender. Die Region (Kanton Uri oder Bund) stellst du unter Mehr › Einstellungen ein.",
    "Jahresübersicht" to "Unter Mehr › Jahresübersicht siehst du Arbeitstage, Nachtdienste, Wochenenden, Feiertage und freie Tage pro Jahr.",
    "Exportieren" to "Unter Mehr › Exportieren teilst du den Monatsplan als PDF oder Bild. Die Kalenderdatei (.ics) kann jeder in seinen Kalender laden.",
    "Wecker" to "Unter Mehr › Einstellungen › Wecker stellt die App vor Frühschichten automatisch einen Wecker, auch im Stumm- oder Fokus-Modus. Sie erscheinen nicht in der Uhr-App; die Liste steht in den Einstellungen.",
    "Plan teilen (read-only)" to "Unter Mehr › Plan teilen lädst du Partner oder Familie ein. Sie sehen deinen Plan nur lesend. Beide Seiten brauchen iCloud und die App.",
    "Bild vergrössern" to "Halte ein Schichtbild gedrückt (Heute, Schichtarten, Schichtart bearbeiten), um es gross zu sehen.",
    "Stunden, Wünsche, Tausch" to "Unter Mehr › Stunden und Saldo siehst du Soll, Ist und Zuschläge (Platzhalterwerte, bitte nach GAV anpassen). Wünsche und Tausche erfasst du unter Wunschfrei und Ferien beziehungsweise Schichttausch.",
    "Zeiten erfassen und vergleichen" to "Unter Mehr › Zeiterfassung (oder auf «Heute») bestätigst du deine Zeiten mit einem Tipp als «wie geplant» oder passt sie an. Am Monatsende vergleichst du sie mit der Abrechnung des Geschäfts und exportierst eine CSV-Datei. Optional erinnert dich eine Mitteilung nach Schichtende.",
    "Ferien planen und eintragen" to "Unter Mehr › Ferienplanung legst du Ferienblöcke an (geplant, beantragt, bewilligt). Mit Wischen nach rechts trägst du sie im Plan ein. Im Kalender erscheinen sie mit einem Schirm-Symbol.",
    "Backup und Export" to "Unter Einstellungen findest du Backup (JSON), CSV-Export und den Import. Der Sync-Status zeigt, ob iCloud aktiv ist.",
    "Sprache und Formate" to "Sprache, Datums- und Zeitformat wählst du unter Mehr › Einstellungen › Darstellung.",
)

@Composable
fun HelpScreen() = Screen(L("Hilfe")) { pad ->
    LazyVerticalGrid(
        GridCells.Adaptive(280.dp),
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { IllustratedHeader(170.dp, Modifier.padding(top = 4.dp)) { WelcomeArt() } }
        items(cards) { (title, text) ->
            Column(
                Modifier.fillMaxWidth().background(Tok.card, RoundedCornerShape(18.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(L(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Tok.label)
                Text(translated(text), style = MaterialTheme.typography.bodyMedium, color = Tok.secondary)
            }
        }
    }
}

/**
 * Translation with a fallback: some keys in the string table only contain the first sentences of the Swift text
 * (e.g. the alarm card); the English text there is complete, so try shorter prefixes ending at a sentence.
 */
private fun translated(text: String): String {
    val t = L(text)
    if (t != text || Lang.current != AppLanguage.EN) return t
    var cut = text
    while (true) {
        val i = cut.dropLast(1).lastIndexOf(". ")
        if (i < 0) return t
        cut = cut.substring(0, i + 1)
        val e = L(cut)
        if (e != cut) return e
    }
}
