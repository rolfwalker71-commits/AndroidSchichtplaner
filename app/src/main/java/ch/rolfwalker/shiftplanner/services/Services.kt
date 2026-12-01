package ch.rolfwalker.shiftplanner.services

/*
 * System services (agent D). The public contract used by the UI lives in one file each:
 *  - NotificationService.kt – reminders (day before, before start, time entry after the shift), test notification
 *  - AlarmService.kt        – automatic wake-up alarms before early shifts (AlarmKit on iOS)
 *  - CalendarSync.kt        – CalendarContract sync (EventKit on iOS), CalendarInfo
 *  - LiveShift.kt           – ongoing "Live Update" notification of the running shift (Live Activity on iOS)
 *  - SyncCoordinator.kt     – runs all of them after plan or settings changes
 * Receivers, the alarm screen and the ring service are in the `notify` package.
 */
