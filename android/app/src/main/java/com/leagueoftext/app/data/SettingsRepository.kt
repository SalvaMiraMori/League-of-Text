package com.leagueoftext.app.data

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Vista del calendari de partits (quan està activat a la configuració). */
enum class CalendarMode { MONTH, WEEK, DAY }

/**
 * Preferències de l'usuari, desades al dispositiu.
 *
 * Fa servir *explicit backing fields* (estables des de Kotlin 2.4): fora de la classe la
 * propietat és un `StateFlow` de només lectura, i a dins es pot modificar directament,
 * sense el parell `_hideScores` / `asStateFlow()`.
 */
class SettingsRepository(private val prefs: SharedPreferences) {

    /** Com a Riot Mobile: els resultats s'amaguen fins que l'usuari els vol veure. */
    val hideScores: StateFlow<Boolean>
        field = MutableStateFlow(prefs.getBoolean(KEY_HIDE_SCORES, true))

    val notificationsEnabled: StateFlow<Boolean>
        field = MutableStateFlow(prefs.getBoolean(KEY_NOTIFICATIONS, true))

    /**
     * Grups de notificacions que l'usuari vol rebre (vegeu [NotificationCategory]). Es desa el nivell
     * i, només si és personalitzat, la llista de grups: així els nivells predefinits inclouen sols
     * els grups que s'afegeixin en versions noves.
     */
    val notificationCategories: StateFlow<Set<NotificationCategory>>
        field = MutableStateFlow(readNotificationCategories())

    /** Si està activat, la pantalla d'Esports mostra un calendari en lloc de la llista de dies. */
    val calendarView: StateFlow<Boolean>
        field = MutableStateFlow(prefs.getBoolean(KEY_CALENDAR_VIEW, false))

    /** Última vista del calendari que ha triat l'usuari (mensual, setmanal o diària). */
    val calendarMode: StateFlow<CalendarMode>
        field = MutableStateFlow(
            CalendarMode.entries.firstOrNull { it.name == prefs.getString(KEY_CALENDAR_MODE, null) } ?: CalendarMode.MONTH,
        )

    fun setHideScores(value: Boolean) {
        prefs.edit { putBoolean(KEY_HIDE_SCORES, value) }
        hideScores.value = value
    }

    fun setNotificationsEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_NOTIFICATIONS, value) }
        notificationsEnabled.value = value
    }

    /** Aplica un nivell predefinit. [NotificationLevel.CUSTOM] no fa res: es tria grup a grup. */
    fun setNotificationLevel(level: NotificationLevel) {
        level.categories?.let(::saveNotificationCategories)
    }

    fun setNotificationCategory(category: NotificationCategory, enabled: Boolean) {
        val current = notificationCategories.value
        saveNotificationCategories(if (enabled) current + category else current - category)
    }

    private fun saveNotificationCategories(categories: Set<NotificationCategory>) {
        val level = NotificationLevel.of(categories)
        prefs.edit {
            putString(KEY_NOTIFICATION_LEVEL, level.name)
            if (level == NotificationLevel.CUSTOM) {
                putStringSet(KEY_NOTIFICATION_CATEGORIES, categories.map { it.name }.toSet())
            } else {
                remove(KEY_NOTIFICATION_CATEGORIES)
            }
        }
        notificationCategories.value = categories
    }

    private fun readNotificationCategories(): Set<NotificationCategory> {
        val level = NotificationLevel.entries.firstOrNull { it.name == prefs.getString(KEY_NOTIFICATION_LEVEL, null) }
            ?: NotificationLevel.DEFAULT
        level.categories?.let { return it }
        val names = prefs.getStringSet(KEY_NOTIFICATION_CATEGORIES, null) ?: return NotificationLevel.DEFAULT.categories.orEmpty()
        return NotificationCategory.entries.filter { it.name in names }.toSet()
    }

    fun setCalendarView(value: Boolean) {
        prefs.edit { putBoolean(KEY_CALENDAR_VIEW, value) }
        calendarView.value = value
    }

    fun setCalendarMode(value: CalendarMode) {
        prefs.edit { putString(KEY_CALENDAR_MODE, value.name) }
        calendarMode.value = value
    }

    private companion object {
        const val KEY_HIDE_SCORES = "hide_scores"
        const val KEY_NOTIFICATIONS = "notifications_enabled"
        const val KEY_NOTIFICATION_LEVEL = "notification_level"
        const val KEY_NOTIFICATION_CATEGORIES = "notification_categories"
        const val KEY_CALENDAR_VIEW = "calendar_view"
        const val KEY_CALENDAR_MODE = "calendar_mode"
    }
}
