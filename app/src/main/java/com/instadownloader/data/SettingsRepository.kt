package com.instadownloader.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SettingsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    val noticeAccepted: Flow<Boolean> = dataStore.data.map { it[NOTICE_ACCEPTED] ?: false }

    val notificationPermissionAsked: Flow<Boolean> =
        dataStore.data.map { it[NOTIFICATION_PERMISSION_ASKED] ?: false }

    suspend fun setNoticeAccepted(value: Boolean = true) {
        dataStore.edit { it[NOTICE_ACCEPTED] = value }
    }

    suspend fun setNotificationPermissionAsked(value: Boolean = true) {
        dataStore.edit { it[NOTIFICATION_PERMISSION_ASKED] = value }
    }

    private companion object {
        val NOTICE_ACCEPTED = booleanPreferencesKey("notice_accepted")
        val NOTIFICATION_PERMISSION_ASKED = booleanPreferencesKey("notification_permission_asked")
    }
}
