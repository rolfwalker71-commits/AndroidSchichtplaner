package ch.rolfwalker.shiftplanner.core

/**
 * Android wording for iOS texts that name Apple-only features (Dynamic Island, iOS calendar, keychain …).
 * Key = German iOS text (as used with L()), value = (German, English) for Android. Checked by [Lang.string] first.
 */
internal object AndroidTexts {
    val map: Map<String, Pair<String, String>> = mapOf(
        "Das Bild dient als Anhaltspunkt für Figur und Stil. Eine exakt gleiche Person kann Image Playground nicht garantieren." to
            ("Das Bild dient als Anhaltspunkt für Figur und Stil. Eine exakt gleiche Person kann die Bildgenerierung nicht garantieren."
                to "The image serves as a guide for figure and style. Image generation cannot guarantee the exact same person."),
        "Deine Schichten im Griff: planen, erinnern und im Blick behalten, auf iPhone und iPad. Alles bleibt auf deinen Geräten." to
            ("Deine Schichten im Griff: planen, erinnern und im Blick behalten. Alles bleibt auf deinem Gerät."
                to "Your shifts under control: plan, get reminded and keep track. Everything stays on your device."),
        "Empfohlenes Modell: gpt-image-1. Modell und Qualität änderst du später unter Mehr › Schichtbilder. Der Schlüssel bleibt im Schlüsselbund dieses Geräts; beim Erzeugen werden Beschreibung und Referenzbild an OpenAI gesendet." to
            ("Empfohlenes Modell: gpt-image-1. Modell und Qualität änderst du später unter Mehr › Schichtbilder. Der Schlüssel bleibt verschlüsselt auf diesem Gerät; beim Erzeugen werden Beschreibung und Referenzbild an OpenAI gesendet."
                to "Recommended model: gpt-image-1. You can change model and quality later under More › Shift images. The key stays encrypted on this device; when generating, the description and reference image are sent to OpenAI."),
        "Funktioniert mit jedem Konto, das in iOS-Kalender eingerichtet ist (iCloud, Google, CalDAV, Exchange). Die App verändert nur Einträge, die sie selbst angelegt hat." to
            ("Funktioniert mit jedem Kalenderkonto auf diesem Gerät (Google, Exchange, CalDAV-Apps). Die App verändert nur Einträge, die sie selbst angelegt hat."
                to "Works with every calendar account on this device (Google, Exchange, CalDAV apps). The app only changes entries it created itself."),
        "Füge Widgets auf Home- und Sperrbildschirm hinzu: gedrückt halten, «+» tippen, «Shiftplanner» wählen. Während einer Schicht zeigt die Live Activity die Restzeit auf dem Sperrbildschirm und in der Dynamic Island." to
            ("Füge Widgets auf dem Startbildschirm hinzu: lange auf eine freie Stelle drücken, «Widgets» tippen, «Shiftplanner» wählen. Während einer Schicht zeigt eine Mitteilung die Restzeit, auch auf dem Sperrbildschirm."
                to "Add widgets to the home screen: long-press an empty spot, tap «Widgets», choose «Shiftplanner». During a shift a notification shows the remaining time, also on the lock screen."),
        "Live Activities sind in den Systemeinstellungen für Shiftplanner ausgeschaltet." to
            ("Mitteilungen sind in den Systemeinstellungen für Shiftplanner ausgeschaltet." to "Notifications are turned off for Shiftplanner in system settings."),
        "Live Activity" to ("Laufende Schicht" to "Running shift"),
        "Live Activity jetzt testen" to ("Laufende Schicht jetzt testen" to "Test running shift now"),
        "Optional: Mit deinem eigenen OpenAI-Schlüssel entstehen die Schichtbilder in hoher Qualität und bleiben nah am Referenzbild. Ohne Schlüssel nutzt die App Image Playground auf dem Gerät." to
            ("Optional: Mit deinem eigenen OpenAI-Schlüssel entstehen die Schichtbilder in hoher Qualität und bleiben nah am Referenzbild. Ohne Schlüssel nutzt die App die mitgelieferten Platzhalterbilder."
                to "Optional: With your own OpenAI key, shift images are created in high quality and stay close to the reference image. Without a key the app uses the bundled placeholder images."),
        "Schichtart wählen – oder auf dem iPad auf einen Tag ziehen." to ("Schichtart wählen, dann auf die Tage tippen." to "Choose a shift type, then tap the days."),
        "Stellt für die nächsten 14 Tage automatisch Wecker, die auch im Stumm- oder Fokus-Modus klingeln. Ändert sich der Plan, werden die Wecker angepasst. Diese Wecker erscheinen nicht in der Uhr-App, sondern nur hier." to
            ("Stellt für die nächsten 14 Tage automatisch Wecker, die auch im Lautlos- oder Bitte-nicht-stören-Modus klingeln. Ändert sich der Plan, werden die Wecker angepasst. Diese Wecker erscheinen nicht in der Uhr-App, sondern nur hier und in der Statusleiste."
                to "Automatically sets alarms for the next 14 days that also ring in silent or Do Not Disturb mode. If the plan changes, the alarms are updated. These alarms do not appear in the Clock app, only here and in the status bar."),
        "Text wird nachträglich über das Bild gelegt, weil Image Playground keine Schrift zeichnen kann." to
            ("Text wird nachträglich über das Bild gelegt." to "Text is drawn over the image afterwards."),
        "Trage deine Schichten automatisch in einen Kalender ein, zum Beispiel iCloud, Google oder dein Firmenkonto. Die App legt dafür einen eigenen Kalender «Shiftplanner» an." to
            ("Trage deine Schichten automatisch in einen Kalender ein, zum Beispiel Google oder dein Firmenkonto. Die App kann dafür auch einen eigenen Kalender «Shiftplanner» auf dem Gerät anlegen."
                to "Add your shifts to a calendar automatically, for example Google or your work account. The app can also create its own «Shiftplanner» calendar on the device."),
        "Widgets und Live Activity" to ("Widgets und laufende Schicht" to "Widgets and running shift"),
        "Zeigt die laufende Schicht mit Restzeit auf dem Sperrbildschirm und in der Dynamic Island. Sie startet automatisch zum Dienstbeginn." to
            ("Zeigt die laufende Schicht mit Restzeit als Mitteilung, auch auf dem Sperrbildschirm. Sie startet automatisch zum Dienstbeginn."
                to "Shows the running shift with the remaining time as a notification, also on the lock screen. It starts automatically when your shift begins."),
        // Help cards
        "Mehrere Geräte" to ("Mehrere Geräte" to "Several devices"),
        "Unter Mehr › Einstellungen › Server verbindest du die App mit deinem Server. Alle verbundenen Geräte zeigen dann dieselben Schichten und Bilder. Ohne Internet planst du weiter, der Abgleich folgt später." to
            ("Unter Mehr › Einstellungen › Server verbindest du die App mit deinem Server. Alle verbundenen Geräte zeigen dann dieselben Schichten und Bilder. Ohne Internet planst du weiter, der Abgleich folgt später."
                to "Under More › Settings › Server you connect the app to your server. All connected devices then show the same shifts and images. Without internet you keep planning; syncing follows later."),
        "Unter Einteilen eine Schichtart wählen und Tage antippen. Auf dem iPad kannst du die Art auch auf einen Tag ziehen." to
            ("Unter Einteilen eine Schichtart wählen und Tage antippen." to "Under Plan, choose a shift type and tap the days."),
        "Die App trägt deine Schichten in einen Kalender ein (iCloud, Google, CalDAV, Exchange). Änderungen werden sofort übernommen." to
            ("Die App trägt deine Schichten in einen Kalender auf dem Gerät ein (Google, Exchange, CalDAV-Apps). Änderungen werden sofort übernommen."
                to "The app adds your shifts to a calendar on the device (Google, Exchange, CalDAV apps). Changes are applied immediately."),
        "Widgets: Home-Bildschirm gedrückt halten, «+» tippen, «Shiftplanner» wählen. Während einer Schicht zeigt die Live Activity die Restzeit." to
            ("Widgets: Startbildschirm lange drücken, «Widgets» tippen, «Shiftplanner» wählen. Während einer Schicht zeigt eine Mitteilung die Restzeit."
                to "Widgets: long-press the home screen, tap «Widgets», choose «Shiftplanner». During a shift a notification shows the remaining time."),
        "Unter Mehr › Einstellungen › Wecker stellt die App vor Frühschichten automatisch einen Wecker, auch im Stumm- oder Fokus-Modus. Sie erscheinen nicht in der Uhr-App; die Liste steht in den Einstellungen." to
            ("Unter Mehr › Einstellungen › Wecker stellt die App vor Frühschichten automatisch einen Wecker, auch im Lautlos- oder Bitte-nicht-stören-Modus. Sie erscheinen nicht in der Uhr-App; die Liste steht in den Einstellungen."
                to "Under More › Settings › Alarms the app automatically sets an alarm before early shifts, also in silent or Do Not Disturb mode. They don't appear in the Clock app; the list is in the settings."),
        "Unter Mehr › Plan teilen lädst du Partner oder Familie ein. Sie sehen deinen Plan nur lesend. Beide Seiten brauchen iCloud und die App." to
            ("Unter Mehr › Plan teilen schickst du deinen Plan als Datei (z. B. per WhatsApp oder Mail). Wer die Datei mit Shiftplanner öffnet, sieht deinen Plan nur lesend. Für Änderungen schickst du ihn erneut."
                to "Under More › Share plan you send your plan as a file (e.g. via WhatsApp or e-mail). Whoever opens it with Shiftplanner sees your plan read-only. Send it again after changes."),
        "Unter Einstellungen findest du Backup (JSON), CSV-Export und den Import. Der Sync-Status zeigt, ob iCloud aktiv ist." to
            ("Unter Einstellungen findest du Backup (JSON), CSV-Export und den Import. Ein Backup vom iPhone lässt sich hier wiederherstellen."
                to "Under Settings you find backup (JSON), CSV export and import. A backup from the iPhone can be restored here."),
    )
}
