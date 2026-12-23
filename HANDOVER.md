# androidShiftplanner – Übergabe

Stand: 01.12.2026 14:27

## Neuer Signierschlüssel (09.12.2026)
Ab Build 2026120901 ist die App mit einem neuen Schlüssel signiert, weil der Mac nicht erreichbar war. Er liegt auf dem
Windows-PC unter `C:/Users/rolf/Android/keys/shiftplanner/`. Den alten Mac-Schlüssel nicht mehr für Releases verwenden.
Installationen bis Build 2026120102 müssen einmal deinstalliert werden (vorher Backup exportieren).

## Ziel
Native Android-App (Kotlin, Jetpack Compose) zur persönlichen Schichtplanung, ein 1:1-Nachbau der iOS-App
`../../iOS/iosShiftPlanner` mit denselben Bildschirmen, Texten und Regeln. Dazu kommen Widgets, Mitteilungen und
automatische Wecker.

- **Repo:** https://github.com/rolfwalker71-commits/AndroidSchichtplaner (seit 01.12.2026 öffentlich)
- **Lokal:** `/Volumes/INT_SSD_VOL2/DEVELOPMENT/Android/androidShichtplanner` (der Tippfehler im Ordnernamen ist gewollt)
- **Projektbeschreibung:** Befehle, Architektur und Konventionen stehen in `CLAUDE.md`.

## Erledigter Stand (Version 1.0 / Build 2026120102)
- **Veröffentlichung:** GitHub-Release [v1.0-2026120102](https://github.com/rolfwalker71-commits/AndroidSchichtplaner/releases/tag/v1.0-2026120102)
  vom 01.12.2026 mit `androidShiftplanner-1.0-2026120102.apk` und `icon.png`.
  - Die APK liegt zusätzlich unter `apk/` im Repo, `icon.png` im Hauptordner.
  - Die App erscheint in repohub unter «Android» (geprüft).
  - Davor gab es das Release v1.0-2026120101.
- **Port aller Bildschirme:** Heute, Woche, Monat, Einteilen und Mehr mit allen Unterseiten (`ui/screens/`).
  - Im Emulator `hockey_pixel` (Android 16) geöffnet, ohne Absturz.
  - Die Texte kommen aus dem iOS-String-Catalog (`core/Strings.kt`). Android-spezifische Formulierungen stehen in `core/AndroidTexts.kt`.
- **Daten:**
  - `core/Store.kt` speichert in `files/data.json`.
  - Die Einstellungen (`core/Settings.kt`) verwenden die iOS-Schlüssel.
  - Das Backup ist JSON und mit dem iOS-`BackupFile` kompatibel (`data/Backup.kt`). **Den Austausch mit dem iPhone habe ich nicht geprüft.**
- **Automatische Wecker:** `services/AlarmService`, `notify/AlarmRinging`, `notify/AlarmActivity`.
  - Standard: 90 Minuten vor Dienstbeginn, nur für Schichten, die vor 09:00 beginnen, 14 Tage im Voraus.
  - Vorlauf und Uhrzeitgrenze lassen sich in den Einstellungen ändern.
  - **Geprüft im Emulator:** Der Wecker klingelt im Vollbild über dem Sperrbildschirm, mit Stopp-Taste und Wecker-Symbol in der Statusleiste.
- **Mitteilungen:** Erinnerung am Vortag, zu Dienstbeginn und die Rückfrage «Wie geplant» (`services/NotificationService`).
  Die laufende Schicht wird als Mitteilung angezeigt, ab Android 16 als Live Update (`services/LiveShift`). Nur teilweise geprüft.
- **Widgets** (`widget/`): klein, mittel, gross, Monat, Sperrbildschirm rechteckig und Sperrbildschirm rund.
  - Alle haben die Kategorie `keyguard`.
  - Die beiden Sperrbildschirm-Widgets habe ich im Emulator auf dem Startbildschirm geprüft.
  - **Auf dem Sperrbildschirm selbst nicht geprüft**, der Emulator bietet das nicht an.
  - **Die übrigen Widgets auf einem echten Gerät nicht geprüft.**
- **Diese Funktionen sind gebaut, aber nicht live geprüft:**
  - Kalender-Sync (`services/CalendarSync`)
  - PDF-Dienstplan-Import (`data/PlanPdfImporter`)
  - Plan teilen per `.shiftplan`-Datei (`data/PlanShare`)
  - OpenAI-Bilder und Plan-Assistent (`ai/`)
  - Export als PDF, PNG und ICS
- **In-App-Update** (`update/`): Es liest `releases/latest` aus dem nun öffentlichen Repo. Die API antwortet mit HTTP 200.
  **Den Update-Ablauf in der App habe ich noch nicht durchgespielt.**

## Server-Abgleich (Stand 23.12.2026, veröffentlicht als Build 2026122301)
- Schichten, Schichtarten und Bilder werden über den Server abgeglichen (Einstellungen › Server, Code aus der Web-Version).
- **Geprüft mit zwei Emulatoren und einem lokalen Testserver:** Änderungen in beide Richtungen, offline, im Hintergrund, Datenverlust auf einem Gerät, Zielkalender je Tag genau ein Eintrag.
- **Nicht geprüft:** echtes Gerät, Live-Server, Google- oder CalDAV-Konto als Zielkalender.
- Reihenfolge: zuerst den Server aktualisieren, dann die App veröffentlichen.
- Behoben: Tippen in «Einteilen» trug nichts ein (`onTap = ::apply` behielt die erste Auswahl).

## Offene Punkte
- Nicht auf einem echten Gerät geprüft:
  - Widgets auf dem Sperrbildschirm
  - Kalender-Sync
  - PDF-Import mit einem echten Dienstplan
  - Plan teilen zwischen zwei Android-Geräten
  - Wecker bei aktivem «Bitte nicht stören» und nach einem Neustart (`BootReceiver`)
- Die OpenAI-Funktionen brauchen einen API-Schlüssel, den nur Rolf in der App eingeben kann.
- Die Release-Commits aus `scripts/release.sh` tragen keine Co-Author-Zeile.
- Der Signierschlüssel `shiftplanner-release.jks` und `keystore.properties` liegen nur lokal, nicht im Repo.
  **Sichern**, sonst lassen sich installierte Apps nicht mehr aktualisieren.
- Die Debug-App und die Release-App haben verschiedene Signaturen. Für einen Wechsel muss die App deinstalliert werden, dabei gehen die Daten verloren.

## Nächste Schritte
1. Die APK aus dem Release auf Rolfs Handy installieren und die offenen Punkte oben durchgehen.
2. Gefundene Fehler beheben und mit neuer Build-Nummer veröffentlichen:
   ```bash
   export JAVA_HOME=$(/usr/libexec/java_home -v 21)
   sh scripts/release.sh 2026MMDDNN "Was ist neu"
   ```
3. Das In-App-Update mit einer installierten älteren Version gegen ein neueres Release testen.

## Entscheidungen
- **Server für mehrere Geräte:** Rolf hat im Dezember 2026 entschieden, den Server `../../Web/shiftplanner` («Schichtklar») zu nutzen: ein gemeinsamer Plan, zuerst nur Android.
  Weiterhin kein iCloud. Plan teilen mit anderen Personen läuft per `.shiftplan`-Datei über einen Messenger.
- **Eigene Wecker:** Die Wecker laufen über `setAlarmClock` mit eigener Klingel-Activity. Die Wecker-App von Android kennt keine Schnittstelle, über die man dort automatisch Wecker anlegen und wieder löschen kann.
  Deshalb erscheinen diese Wecker nicht in der Uhr-App.
- **Öffentliches Repo:** Das Repo ist seit 01.12.2026 öffentlich, damit repohub und das In-App-Update die Releases ohne Token finden.
  Im Verlauf sind keine Geheimnisse (geprüft).
- **Keine Inline-Variante:** Das iOS-Widget «Inline» (Textzeile über der Uhr) hat kein Android-Gegenstück. Die Weckzeit zeigt das Wecker-Symbol in der Statusleiste.
