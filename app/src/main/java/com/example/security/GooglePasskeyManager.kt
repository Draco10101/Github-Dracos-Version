package com.example.security

import android.content.Context
import android.util.Base64
import android.util.Log
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.CreateCredentialNoCreateOptionException
import androidx.credentials.exceptions.CreateCredentialProviderConfigurationException
import androidx.credentials.exceptions.publickeycredential.CreatePublicKeyCredentialDomException
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom

sealed interface PasskeyRegistrationOutcome {
    data class Success(val credentialId: String, val rawJson: String) : PasskeyRegistrationOutcome
    data object Canceled : PasskeyRegistrationOutcome
    data class Failure(val message: String) : PasskeyRegistrationOutcome
}

object GooglePasskeyManager {
    private const val TAG = "CyberLabPasskeys"
    const val DEFAULT_RP_ID = "draco10101-cyberlab.ai.studio"
    const val DEFAULT_RP_NAME = "CyberLab Studio"

    private val secureRandom = SecureRandom()

    fun generateChallengeBase64Url(): String {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    fun buildCreatePasskeyRequestJson(
        userId: String,
        email: String,
        displayName: String,
        rpId: String = DEFAULT_RP_ID
    ): String {
        val userIdEncoded = Base64.encodeToString(
            userId.toByteArray(Charsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        val safeEmail = email.ifBlank { "${userId.take(12)}@cyberlab.local" }
        val safeDisplayName = displayName.ifBlank { "CyberLab Operator" }

        return JSONObject().apply {
            put("challenge", generateChallengeBase64Url())
            put(
                "rp",
                JSONObject().apply {
                    put("name", DEFAULT_RP_NAME)
                    put("id", rpId)
                }
            )
            put(
                "user",
                JSONObject().apply {
                    put("id", userIdEncoded)
                    put("name", safeEmail)
                    put("displayName", safeDisplayName)
                }
            )
            put(
                "pubKeyCredParams",
                JSONArray().apply {
                    put(JSONObject().put("type", "public-key").put("alg", -7))
                    put(JSONObject().put("type", "public-key").put("alg", -257))
                }
            )
            put("timeout", 60000)
            put("attestation", "none")
            put("excludeCredentials", JSONArray())
            put(
                "authenticatorSelection",
                JSONObject().apply {
                    put("authenticatorAttachment", "platform")
                    put("requireResidentKey", true)
                    put("residentKey", "required")
                    put("userVerification", "required")
                }
            )
        }.toString()
    }

    fun buildGetPasskeyRequestJson(rpId: String = DEFAULT_RP_ID): String {
        return JSONObject().apply {
            put("challenge", generateChallengeBase64Url())
            put("timeout", 60000)
            put("rpId", rpId)
            put("userVerification", "required")
        }.toString()
    }

    fun createGetPasskeyOption(rpId: String = DEFAULT_RP_ID): GetPublicKeyCredentialOption {
        return GetPublicKeyCredentialOption(requestJson = buildGetPasskeyRequestJson(rpId))
    }

    suspend fun registerGooglePasskey(
        activityContext: Context,
        userId: String,
        email: String,
        displayName: String
    ): PasskeyRegistrationOutcome {
        return try {
            val requestJson = buildCreatePasskeyRequestJson(
                userId = userId,
                email = email,
                displayName = displayName
            )
            val request = CreatePublicKeyCredentialRequest(requestJson = requestJson)
            val credentialManager = CredentialManager.create(activityContext)
            val response = credentialManager.createCredential(activityContext, request)
            if (response is CreatePublicKeyCredentialResponse) {
                val parsedId = runCatching {
                    JSONObject(response.registrationResponseJson).optString("id")
                }.getOrNull().orEmpty().ifBlank { "passkey_${System.currentTimeMillis()}" }
                PasskeyRegistrationOutcome.Success(
                    credentialId = parsedId,
                    rawJson = response.registrationResponseJson
                )
            } else {
                PasskeyRegistrationOutcome.Failure("Unexpected credential response received.")
            }
        } catch (e: CreateCredentialCancellationException) {
            Log.i(TAG, "User canceled Google Passkey registration", e)
            PasskeyRegistrationOutcome.Canceled
        } catch (e: CreatePublicKeyCredentialDomException) {
            Log.w(TAG, "Passkey DOM validation error: ${e.domError.type}", e)
            PasskeyRegistrationOutcome.Failure(
                e.localizedMessage
                    ?: "Passkey domain verification failed (${e.domError.type}). Ensure Google Password Manager & Digital Asset Links are configured."
            )
        } catch (e: CreateCredentialProviderConfigurationException) {
            Log.w(TAG, "Passkey provider configuration missing", e)
            PasskeyRegistrationOutcome.Failure(
                "Google Passkey provider unavailable on this device configuration."
            )
        } catch (e: CreateCredentialNoCreateOptionException) {
            Log.w(TAG, "No passkey provider available on device", e)
            PasskeyRegistrationOutcome.Failure(
                "No Google Password Manager or screen lock available to create a passkey."
            )
        } catch (e: CreateCredentialException) {
            Log.e(TAG, "Passkey registration failed", e)
            PasskeyRegistrationOutcome.Failure(
                e.localizedMessage ?: "Failed to create Google Passkey."
            )
        }
    }
}
