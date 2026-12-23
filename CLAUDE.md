# CLAUDE.md

Diese Datei gibt Claude Code (claude.ai/code) Hinweise für die Arbeit mit dem Code in diesem Repository.

androidShiftplanner ist die native Android-App (Kotlin, Jetpack Compose, minSdk 28, compileSdk 37.1, targetSdk 36) zur persönlichen Schichtplanung. Sie ist der 1:1-Nachbau der iOS-App `../../iOS/iosShiftPlanner` (SwiftUI) mit denselben Bildschirmen, Texten und Regeln: Heute, Woche, Monat, Einteilen, Mehr (Schichtarten, Stunden und Saldo, Zeiterfassung, Ferienplanung, Wunschfrei, Schichttausch, Jahresübersicht, Plan teilen, Export, Dienstplan-Import, Einstellungen, Hilfe), dazu Widgets, Erinnerungen, automatische Wecker, Kalender-Sync und Mitteilung für die laufende Schicht. Repo `rolfwalker71-commits/AndroidSchichtplaner` (Ordnername mit Tippfehler `androidShichtplanner` ist so gewollt). Kein README.

## Befehle

Gradle-Projekt ohne Android Studio. Java 21 (Temurin), Android-SDK unter `~/Library/Android/sdk` (`local.properties`).

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
./gradlew assembleDebug                      # Debug-APK
sh scripts/build-apk.sh 2026120102           # signierte Release-APK nach ../androidShiftplanner-<Version>-<Build>.apk
sh scripts/release.sh 2026120102 "Was ist neu"   # bauen, APK nach apk/ legen, committen, taggen, pushen, GitHub-Release mit APK + icon.png
python3 scripts/gen-strings.py               # core/Strings.kt aus dem iOS-String-Catalog neu erzeugen
```

- Testdaten: `adb shell am start -n ch.rolfwalker.shiftplanner/.ui.MainActivity --ez seedDemo true` (nur Debug; wie `-seedDemo` auf iOS, mit Platzhalterbildern).
- Emulator: AVD `hockey_pixel` (Android 16). Keine Tests, kein Lint.

## Architektur

Paket `ch.rolfwalker.shiftplanner`, ein Modul.

- `core/`: `Models.kt` (Port der SwiftData-Modelle, unveränderliche Data-Classes, Tage als `yyyy-MM-dd`), `Store` (alle Daten als Compose-State, gespeichert in `files/data.json`; nur über Store ändern, Main-Thread), `Settings` (SharedPreferences mit denselben Schlüsseln und Defaults wie iOS `AppSettings`; jeder Lesezugriff ist beobachtbar), `Lang.kt` (`L("deutscher iOS-Text")`, `Fmt`, `DayKey` mit java.time), `Logic.kt` (Feiertage, WorkTime, YearStats, Demo-Vorlagen), `SharedPlans.kt` (empfangene Pläne, `DisplayedPlan`), `AlarmStore`, `ShiftImages` (Bilder als `files/ShiftImages/<uuid>.jpg`).
- Texte: Schlüssel sind die deutschen iOS-Texte; Englisch kommt aus `core/Strings.kt` (generiert aus `Localizable.xcstrings`, nicht von Hand ändern). Android-spezifische Formulierungen für iOS-Begriffe (Dynamic Island, iOS-Kalender …) stehen in `core/AndroidTexts.kt` und haben Vorrang.
- `services/SyncCoordinator`: jede Planänderung (Store, entprellt) und jeder App-Start läuft hier durch: Mitteilungen, Kalender, laufende Schicht, Wecker, Widgets. Neue Seiteneffekte dort einhängen.
- Server-Abgleich: `services/ServerSync` (Ablauf, Status, WorkManager), `PlanMerge` (reine Regeln), `ServerApi` (HTTP), `ServerToken` (Keystore), `ui/screens/ServerScreen`. Der Server ist die Quelle; die App schickt nur Unterschiede zum letzten gemeinsamen Stand (`files/server-sync.json`) und übernimmt dann den Server-Plan über `Store.applyServer`, wodurch `SyncCoordinator` den Zielkalender nachführt. Eine verlorene `data.json` gilt nie als Löschung. Abgeglichen werden nur Schichtarten, Bilder und Tage. Lokaler Testserver: Debug-Build erlaubt `http://10.0.2.2:<Port>`; `-Pminify` verkleinert den Debug-Build wie das Release.
- `services/` + `notify/`: `NotificationService` (exakte AlarmManager-Alarme, Vortag/Dienstbeginn/«Wie geplant» nach Schichtende), `AlarmService` (eigene Wecker mit `setAlarmClock`, Vollbild-`AlarmActivity`, Klingeln über `AlarmRingService`, klingelt auch lautlos/DND; erscheinen nicht in der Uhr-App), `CalendarSync` (CalendarContract, Marker `shiftplanner:yyyy-MM-dd` in der Beschreibung), `LiveShift` (laufende Schicht als Mitteilung, ab Android 16 Live Update), `BootReceiver`.
- `widget/`: Glance-Widgets klein, mittel, gross, Monat sowie Sperrbildschirm (rechteckig, rund; Port der iOS-Accessory-Widgets). Alle haben die Kategorie `keyguard`, damit Android 16+ sie auf dem Sperrbildschirm zulässt. Einstellungen pro Widget in `WidgetConfigActivity`. Debug: `--es pinWidget LockRectWidgetReceiver` beim Start fordert das Platzieren eines Widgets an.
- `data/`: Backup (JSON kompatibel zum iOS-`BackupFile`, Austausch iPhone ↔ Android), Export (PDF, PNG, ICS), PDF-Import (pdfbox-Textebene + PdfRenderer-Farbanalyse + kleine Vorlagen-OCR für Code-Bilder), `PlanShare` (Plan teilen per `.shiftplan`-Datei über Messenger, Empfang über Intent-Filter/`IncomingActivity`).
- `ai/`: OpenAI-Bilder und Plan-Assistent (Schlüssel AES/GCM im Android Keystore), Platzhalterbilder aus `assets/placeholders/`.
- `update/`: In-App-Update aus den GitHub-Releases (wie androidHockey); scheitert still, solange das Repo privat ist.
- `ui/`: `Components.kt` (iOS-artige gruppierte Listen, `ShiftArt`, Navigation pro Tab über `LocalNav`), `Theme.kt` (iOS-Systemfarben), `screens/`.

## Konventionen

- Kein iCloud. Mehrere eigene Geräte teilen einen Plan über den Server `../../Web/shiftplanner` («Schichtklar», Entscheid vom Dezember 2026, ersetzt «kein Server»). Ohne Verbindung bleiben die Daten lokal. Plan teilen mit anderen Personen läuft weiter per Datei.
- Version: `versionName` 1.0, `versionCode` `yyyymmddNN` in `app/build.gradle.kts`.
- Signierung: `shiftplanner-release.jks` + `keystore.properties` lokal, in `.gitignore`. Schlüssel sichern, sonst lassen sich installierte Apps nicht mehr aktualisieren.
- UI-Sprache Deutsch (Schweizer Schreibweise, kein «ß»), Englisch wählbar; Datum `dd.MM.yyyy`, Zeit `HH:mm`. Code-Kommentare und Commit-Messages Englisch.
