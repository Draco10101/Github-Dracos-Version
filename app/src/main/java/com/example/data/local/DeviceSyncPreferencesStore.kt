package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

private val Context.deviceSyncPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "cyberlab_device_sync_preferences"
)

data class DeviceSyncPreferences(
    val hasSyncPin: Boolean = false,
    val powerUsersEnabled: Boolean = false,
    val googleSyncEnabled: Boolean = true,
    val whatsappSyncEnabled: Boolean = false,
    val whatsappLastSyncedMs: Long? = null,
    val facebookSyncEnabled: Boolean = false,
    val facebookLastSyncedMs: Long? = null,
    val githubSyncEnabled: Boolean = false,
    val githubUsername: String = "",
    val githubPublicRepos: Int = 0,
    val githubLastSyncedMs: Long? = null
)

object DeviceSyncPreferencesStore {

    private fun pinSaltKey(userId: String) = stringPreferencesKey("sync_pin_salt_$userId")
    private fun pinHashKey(userId: String) = stringPreferencesKey("sync_pin_hash_$userId")
    private fun powerUsersKey(userId: String) = booleanPreferencesKey("power_users_enabled_$userId")
    private fun googleSyncKey(userId: String) = booleanPreferencesKey("sync_google_enabled_$userId")
    private fun whatsappSyncKey(userId: String) = booleanPreferencesKey("sync_whatsapp_enabled_$userId")
    private fun whatsappSyncedAtKey(userId: String) = longPreferencesKey("sync_whatsapp_at_$userId")
    private fun facebookSyncKey(userId: String) = booleanPreferencesKey("sync_facebook_enabled_$userId")
    private fun facebookSyncedAtKey(userId: String) = longPreferencesKey("sync_facebook_at_$userId")
    private fun githubSyncKey(userId: String) = booleanPreferencesKey("sync_github_enabled_$userId")
    private fun githubUserKey(userId: String) = stringPreferencesKey("sync_github_user_$userId")
    private fun githubReposKey(userId: String) = intPreferencesKey("sync_github_repos_$userId")
    private fun githubSyncedAtKey(userId: String) = longPreferencesKey("sync_github_at_$userId")

    fun observe(context: Context, userId: String): Flow<DeviceSyncPreferences> {
        return context.applicationContext.deviceSyncPrefsDataStore.data.map { prefs ->
            DeviceSyncPreferences(
                hasSyncPin = !prefs[pinHashKey(userId)].isNullOrBlank() &&
                    !prefs[pinSaltKey(userId)].isNullOrBlank(),
                powerUsersEnabled = prefs[powerUsersKey(userId)] ?: false,
                googleSyncEnabled = prefs[googleSyncKey(userId)] ?: true,
                whatsappSyncEnabled = prefs[whatsappSyncKey(userId)] ?: false,
                whatsappLastSyncedMs = prefs[whatsappSyncedAtKey(userId)],
                facebookSyncEnabled = prefs[facebookSyncKey(userId)] ?: false,
                facebookLastSyncedMs = prefs[facebookSyncedAtKey(userId)],
                githubSyncEnabled = prefs[githubSyncKey(userId)] ?: false,
                githubUsername = prefs[githubUserKey(userId)] ?: "",
                githubPublicRepos = prefs[githubReposKey(userId)] ?: 0,
                githubLastSyncedMs = prefs[githubSyncedAtKey(userId)]
            )
        }
    }

    suspend fun get(context: Context, userId: String): DeviceSyncPreferences {
        return observe(context, userId).first()
    }

    suspend fun setSyncPin(context: Context, userId: String, pin: String) {
        require(pin.length == 4 && pin.all { it.isDigit() }) {
            "Device Sync PIN must be exactly 4 digits."
        }
        val saltBytes = ByteArray(16)
        SecureRandom().nextBytes(saltBytes)
        val salt = Base64.getEncoder().encodeToString(saltBytes)
        val hash = sha256Hex("$salt:$pin")
        context.applicationContext.deviceSyncPrefsDataStore.edit { prefs ->
            prefs[pinSaltKey(userId)] = salt
            prefs[pinHashKey(userId)] = hash
        }
    }

    suspend fun verifySyncPin(context: Context, userId: String, candidatePin: String): Boolean {
        val prefs = context.applicationContext.deviceSyncPrefsDataStore.data.first()
        val salt = prefs[pinSaltKey(userId)] ?: return false
        val expectedHash = prefs[pinHashKey(userId)] ?: return false
        val actualHash = sha256Hex("$salt:$candidatePin")
        return MessageDigest.isEqual(
            expectedHash.toByteArray(Charsets.UTF_8),
            actualHash.toByteArray(Charsets.UTF_8)
        )
    }

    suspend fun clearSyncPin(context: Context, userId: String) {
        context.applicationContext.deviceSyncPrefsDataStore.edit { prefs ->
            prefs.remove(pinSaltKey(userId))
            prefs.remove(pinHashKey(userId))
        }
    }

    suspend fun setPowerUsersEnabled(context: Context, userId: String, enabled: Boolean) {
        context.applicationContext.deviceSyncPrefsDataStore.edit { prefs ->
            prefs[powerUsersKey(userId)] = enabled
        }
    }

    suspend fun setGoogleSyncEnabled(context: Context, userId: String, enabled: Boolean) {
        context.applicationContext.deviceSyncPrefsDataStore.edit { prefs ->
            prefs[googleSyncKey(userId)] = enabled
        }
    }

    suspend fun setWhatsAppSync(
        context: Context,
        userId: String,
        enabled: Boolean,
        syncedAtMs: Long? = null
    ) {
        context.applicationContext.deviceSyncPrefsDataStore.edit { prefs ->
            prefs[whatsappSyncKey(userId)] = enabled
            if (syncedAtMs != null) {
                prefs[whatsappSyncedAtKey(userId)] = syncedAtMs
            }
        }
    }

    suspend fun setFacebookSync(
        context: Context,
        userId: String,
        enabled: Boolean,
        syncedAtMs: Long? = null
    ) {
        context.applicationContext.deviceSyncPrefsDataStore.edit { prefs ->
            prefs[facebookSyncKey(userId)] = enabled
            if (syncedAtMs != null) {
                prefs[facebookSyncedAtKey(userId)] = syncedAtMs
            }
        }
    }

    suspend fun setGitHubSync(
        context: Context,
        userId: String,
        enabled: Boolean,
        username: String,
        publicRepos: Int = 0,
        syncedAtMs: Long? = null
    ) {
        context.applicationContext.deviceSyncPrefsDataStore.edit { prefs ->
            prefs[githubSyncKey(userId)] = enabled
            prefs[githubUserKey(userId)] = username.trim()
            prefs[githubReposKey(userId)] = publicRepos
            if (syncedAtMs != null) {
                prefs[githubSyncedAtKey(userId)] = syncedAtMs
            }
        }
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
