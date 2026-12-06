package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.offlineControlDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "cyberlab_offline_control_prefs"
)

object OfflineModeStore {
    private fun manualOfflineKey(userId: String) = booleanPreferencesKey("manual_offline_mode_$userId")
    private fun alwaysOnlineKey(userId: String) = booleanPreferencesKey("always_online_account_server_$userId")

    fun observeManualOfflineMode(context: Context, userId: String): Flow<Boolean> {
        val key = manualOfflineKey(userId)
        return context.applicationContext.offlineControlDataStore.data.map { prefs ->
            prefs[key] ?: false
        }
    }

    suspend fun isManualOfflineMode(context: Context, userId: String): Boolean {
        val key = manualOfflineKey(userId)
        return context.applicationContext.offlineControlDataStore.data.first()[key] ?: false
    }

    suspend fun setManualOfflineMode(context: Context, userId: String, enabled: Boolean) {
        val offlineKey = manualOfflineKey(userId)
        val onlineKey = alwaysOnlineKey(userId)
        context.applicationContext.offlineControlDataStore.edit { prefs ->
            prefs[offlineKey] = enabled
            if (enabled) {
                prefs[onlineKey] = false
            }
        }
    }

    fun observeAlwaysOnlineAccountServer(context: Context, userId: String): Flow<Boolean> {
        val onlineKey = alwaysOnlineKey(userId)
        val offlineKey = manualOfflineKey(userId)
        return context.applicationContext.offlineControlDataStore.data.map { prefs ->
            val offline = prefs[offlineKey] ?: false
            if (offline) false else (prefs[onlineKey] ?: true)
        }
    }

    suspend fun isAlwaysOnlineAccountServer(context: Context, userId: String): Boolean {
        val prefs = context.applicationContext.offlineControlDataStore.data.first()
        val offline = prefs[manualOfflineKey(userId)] ?: false
        return if (offline) false else (prefs[alwaysOnlineKey(userId)] ?: true)
    }

    suspend fun setAlwaysOnlineAccountServer(context: Context, userId: String, enabled: Boolean) {
        val onlineKey = alwaysOnlineKey(userId)
        val offlineKey = manualOfflineKey(userId)
        context.applicationContext.offlineControlDataStore.edit { prefs ->
            prefs[onlineKey] = enabled
            if (enabled) {
                prefs[offlineKey] = false
            }
        }
    }
}
