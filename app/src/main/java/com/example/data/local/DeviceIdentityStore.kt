package com.example.data.local

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.data.model.RegisteredDevice
import kotlinx.coroutines.flow.first
import java.util.Locale
import java.util.UUID

private val Context.deviceIdentityDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "cyberlab_device_identity_prefs"
)

data class DeviceFirmwareSnapshot(
    val deviceId: String,
    val deviceName: String,
    val manufacturer: String,
    val model: String,
    val osVersion: String,
    val sdkInt: Long,
    val securityPatch: String,
    val firmwareBuild: String,
    val appVersion: String
) {
    fun toRegisteredDevice(
        userId: String,
        syncStatus: String,
        alwaysOnlineEnabled: Boolean,
        biometricProtected: Boolean,
        passkeysReady: Boolean
    ): RegisteredDevice = RegisteredDevice(
        id = deviceId,
        userId = userId,
        deviceName = deviceName,
        manufacturer = manufacturer,
        model = model,
        osVersion = osVersion,
        sdkInt = sdkInt,
        securityPatch = securityPatch,
        firmwareBuild = firmwareBuild,
        appVersion = appVersion,
        syncStatus = syncStatus,
        alwaysOnlineEnabled = alwaysOnlineEnabled,
        biometricProtected = biometricProtected,
        passkeysReady = passkeysReady
    )

    fun compactFirmwareLabel(): String = buildString {
        append(osVersion)
        append(" (SDK ")
        append(sdkInt)
        append(")")
        if (securityPatch.isNotBlank()) {
            append(" • Patch ")
            append(securityPatch)
        }
        append(" • ")
        append(firmwareBuild)
    }
}

object DeviceIdentityStore {
    private val KEY_INSTALLATION_DEVICE_ID = stringPreferencesKey("installation_device_id")

    suspend fun getOrCreateDeviceId(context: Context): String {
        val store = context.applicationContext.deviceIdentityDataStore
        val existing = store.data.first()[KEY_INSTALLATION_DEVICE_ID]
        if (!existing.isNullOrBlank() && existing.matches(VALID_ID_REGEX)) {
            return existing
        }
        val generated = "dev_" + UUID.randomUUID().toString().replace("-", "").take(24)
        var resolved = generated
        store.edit { prefs ->
            val current = prefs[KEY_INSTALLATION_DEVICE_ID]
            if (!current.isNullOrBlank() && current.matches(VALID_ID_REGEX)) {
                resolved = current
            } else {
                prefs[KEY_INSTALLATION_DEVICE_ID] = generated
                resolved = generated
            }
        }
        return resolved
    }

    suspend fun captureFirmwareSnapshot(context: Context): DeviceFirmwareSnapshot {
        val deviceId = getOrCreateDeviceId(context)
        return buildSnapshotForDeviceId(deviceId)
    }

    internal fun buildSnapshotForDeviceId(deviceId: String): DeviceFirmwareSnapshot {
        val rawManufacturer = Build.MANUFACTURER.orEmpty().trim().ifBlank { "Android" }
        val normalizedManufacturer = rawManufacturer.replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString()
        }.take(60)
        val rawModel = Build.MODEL.orEmpty().trim().ifBlank { "Device" }.take(80)
        val deviceName = if (rawModel.startsWith(normalizedManufacturer, ignoreCase = true)) {
            rawModel.take(100)
        } else {
            "$normalizedManufacturer $rawModel".trim().take(100)
        }
        val release = Build.VERSION.RELEASE.orEmpty().trim().ifBlank { Build.VERSION.SDK_INT.toString() }
        val osVersion = "Android $release".take(40)
        val sdkInt = Build.VERSION.SDK_INT.toLong().coerceIn(21L, 100L)
        val securityPatch = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Build.VERSION.SECURITY_PATCH.orEmpty().trim().take(32)
        } else {
            ""
        }
        val firmwareBuild = (Build.DISPLAY ?: Build.ID ?: "android-build")
            .trim()
            .ifBlank { "android-build" }
            .take(120)
        val appVersion = BuildConfig.VERSION_NAME.orEmpty().trim().ifBlank { "1.0" }.take(40)

        return DeviceFirmwareSnapshot(
            deviceId = deviceId,
            deviceName = deviceName,
            manufacturer = normalizedManufacturer,
            model = rawModel,
            osVersion = osVersion,
            sdkInt = sdkInt,
            securityPatch = securityPatch,
            firmwareBuild = firmwareBuild,
            appVersion = appVersion
        )
    }

    private val VALID_ID_REGEX = Regex("^[a-zA-Z0-9_\\-]+$")
}
