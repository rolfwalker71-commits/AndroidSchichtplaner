package ch.rolfwalker.shiftplanner.core

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableIntStateOf

/**
 * Settings, port of AppSettings.swift (same keys and defaults). Stored in SharedPreferences so widgets,
 * receivers and workers read the same values.
 *
 * Compose screens observe [revision]: every write bumps it, so `Settings.revision` read in a composable
 * re-composes after a change (like @AppStorage).
 */
object Settings {
    object Key {
        const val dayBeforeReminder = "dayBeforeReminder"
        const val reminderTime = "reminderTime"                 // minutes since midnight
        const val startReminderMinutes = "startReminderMinutes" // 0 = off
        const val calendarSync = "calendarSync"
        const val calendarID = "calendarID"
        const val liveActivities = "liveActivities"
        const val language = "language"
        const val dateFormat = "dateFormat"
        const val timeFormat = "timeFormat"
        const val onboarded = "onboarded"
        const val imageWorkplace = "imageWorkplace"
        const val imagePerson = "imagePerson"
        const val imageRole = "imageRole"
        const val imageBadge = "imageBadge"
        const val imageUseReference = "imageUseReference"
        const val imageProvider = "imageProvider"               // "openai" (Android has no on-device generator)
        const val openAIModel = "openAIModel"
        const val openAICustomModel = "openAICustomModel"
        const val openAIQuality = "openAIQuality"               // low | medium | high
        const val holidayRegion = "holidayRegion"               // none | uri | federal
        const val workPensum = "workPensum"
        const val workWeeklyHours = "workWeeklyHours"
        const val workCarryOver = "workCarryOver"
        const val workVacationDays = "workVacationDays"
        const val nightStartMinutes = "nightStartMinutes"
        const val nightEndMinutes = "nightEndMinutes"
        const val nightPercent = "nightPercent"
        const val saturdayPercent = "saturdayPercent"
        const val sundayPercent = "sundayPercent"
        const val holidayPercent = "holidayPercent"
        const val shareDisplayName = "shareDisplayName"
        const val timeEntryReminder = "timeEntryReminder"
        const val alarmEnabled = "alarmEnabled"
        const val alarmLeadMinutes = "alarmLeadMinutes"
        const val alarmMaxStartMinutes = "alarmMaxStartMinutes"
        const val alarmRevision = "alarmRevision"
        const val displayedPlan = "displayedPlan"               // see PlanChoice
    }

    object PlanChoice {
        const val auto = "auto"
        const val own = "own"
    }

    private lateinit var prefs: SharedPreferences
    private val rev = mutableIntStateOf(0)

    /** Read this in a composable to re-compose when any setting changes. */
    val revision: Int get() = rev.intValue

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
    }

    // Generic access. Every read also reads [rev], so any composable scope (including lazy list items) that reads a
    // setting is recomposed when settings change.
    fun bool(key: String, default: Boolean = false): Boolean { rev.intValue; return prefs.getBoolean(key, default) }
    fun int(key: String, default: Int = 0): Int { rev.intValue; return prefs.getInt(key, default) }
    fun double(key: String, default: Double): Double {
        rev.intValue
        return if (prefs.contains(key)) java.lang.Double.longBitsToDouble(prefs.getLong(key, 0)) else default
    }
    fun string(key: String, default: String? = null): String? { rev.intValue; return prefs.getString(key, default) }
    fun has(key: String): Boolean { rev.intValue; return prefs.contains(key) }

    fun set(key: String, value: Any?) {
        prefs.edit().apply {
            when (value) {
                null -> remove(key)
                is Boolean -> putBoolean(key, value)
                is Int -> putInt(key, value)
                is Double -> putLong(key, java.lang.Double.doubleToRawLongBits(value))
                is String -> putString(key, value)
                else -> error("unsupported setting type for $key")
            }
        }.apply()
        rev.intValue++
    }

    // Typed accessors with the iOS defaults
    val dayBeforeReminder get() = bool(Key.dayBeforeReminder, true)
    val reminderTime get() = int(Key.reminderTime, 18 * 60)
    val startReminderMinutes get() = int(Key.startReminderMinutes, 0)
    val calendarSync get() = bool(Key.calendarSync)
    val calendarID get() = string(Key.calendarID, "") ?: ""
    val liveActivities get() = bool(Key.liveActivities, true)
    val timeEntryReminder get() = bool(Key.timeEntryReminder)
    val alarmEnabled get() = bool(Key.alarmEnabled)
    val alarmLeadMinutes get() = int(Key.alarmLeadMinutes, 90)
    val alarmMaxStartMinutes get() = int(Key.alarmMaxStartMinutes, 9 * 60)
    val onboarded get() = bool(Key.onboarded)
    val language get() = string(Key.language, AppLanguage.SYSTEM.raw)
    val dateFormat get() = string(Key.dateFormat, DateFormatOption.DMY.raw)
    val timeFormat get() = string(Key.timeFormat, TimeFormatOption.H24.raw)
    val holidayRegion get() = string(Key.holidayRegion, HolidayRegion.URI.raw)
    val displayedPlan get() = string(Key.displayedPlan, PlanChoice.auto) ?: PlanChoice.auto
    val shareDisplayName get() = string(Key.shareDisplayName, "") ?: ""
}
