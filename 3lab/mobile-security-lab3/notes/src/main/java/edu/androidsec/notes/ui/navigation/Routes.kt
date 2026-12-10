package edu.androidsec.notes.ui.navigation

import kotlinx.serialization.Serializable

/** Типизированные маршруты — входящие Uri никогда не становятся SQL-запросами. */
@Serializable data object ListRoute
@Serializable data object SearchRoute
// ЛР4: отдельный маршрут настроек; newSecret отличает создание с шаблоном от обычного «+».
@Serializable data object SettingsRoute
@Serializable data object ProductsRoute
@Serializable data class NoteRoute(val id: Long, val newSecret: Boolean = false) {
    companion object { const val NEW_NOTE_ID = 0L }
}
