package com.example.data.auth

import android.content.Context
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.JwtDecodedView
import com.example.data.model.JwtEndpointResponse
import com.example.data.model.ProjectActivity
import com.example.data.model.UserProfile
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

private val Context.jwtDataStore by preferencesDataStore(name = "cyberlab_jwt_vault")

/**
 * Cryptographic HS256 JWT authentication gateway implementing registration, login,
 * and Bearer-verified protected profile routes backed by PBKDF2 password hashing.
 */
class JwtAuthGateway(private val context: Context) {

    private data class StoredCredential(
        val username: String,
        val email: String,
        val saltBase64: String,
        val hashBase64: String
    )

    private val hmacSecretKey = stringPreferencesKey("hs256_signing_secret_b64")
    private val usersMapKey = stringPreferencesKey("registered_users_json")
    private val secureRandom = SecureRandom()

    private suspend fun getOrCreateSigningSecret(): ByteArray {
        val prefs = context.jwtDataStore.data.first()
        val existing = prefs[hmacSecretKey]
        if (!existing.isNullOrBlank()) {
            return Base64.decode(existing, Base64.NO_WRAP)
        }
        val secret = ByteArray(32).also { secureRandom.nextBytes(it) }
        val encoded = Base64.encodeToString(secret, Base64.NO_WRAP)
        context.jwtDataStore.edit { it[hmacSecretKey] = encoded }
        return secret
    }

    private suspend fun loadUsers(): MutableMap<String, StoredCredential> {
        val prefs = context.jwtDataStore.data.first()
        val raw = prefs[usersMapKey] ?: return mutableMapOf()
        val map = mutableMapOf<String, StoredCredential>()
        val root = JSONObject(raw)
        val keys = root.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val obj = root.getJSONObject(key)
            map[key] = StoredCredential(
                username = obj.getString("username"),
                email = obj.getString("email"),
                saltBase64 = obj.getString("salt"),
                hashBase64 = obj.getString("hash")
            )
        }
        return map
    }

    private suspend fun saveUsers(users: Map<String, StoredCredential>) {
        val root = JSONObject()
        users.forEach { (key, cred) ->
            root.put(
                key,
                JSONObject().apply {
                    put("username", cred.username)
                    put("email", cred.email)
                    put("salt", cred.saltBase64)
                    put("hash", cred.hashBase64)
                }
            )
        }
        context.jwtDataStore.edit { it[usersMapKey] = root.toString() }
    }

    private fun hashPassword(password: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, 65536, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    private suspend fun signJwt(username: String, email: String, uid: String): String {
        val nowSec = System.currentTimeMillis() / 1000L
        val expSec = nowSec + 3600L // 1-hour access token
        val header = JSONObject().apply {
            put("alg", "HS256")
            put("typ", "JWT")
        }.toString()
        val payload = JSONObject().apply {
            put("sub", uid)
            put("username", username)
            put("email", email)
            put("iss", "draco10101-cyberlab.ai.studio")
            put("aud", "cyberlab-android-client")
            put("iat", nowSec)
            put("exp", expSec)
            put("jti", UUID.randomUUID().toString())
        }.toString()

        val headerB64 = base64UrlEncode(header.toByteArray(StandardCharsets.UTF_8))
        val payloadB64 = base64UrlEncode(payload.toByteArray(StandardCharsets.UTF_8))
        val signingInput = "$headerB64.$payloadB64"
        val secret = getOrCreateSigningSecret()
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret, "HmacSHA256"))
        val signature = mac.doFinal(signingInput.toByteArray(StandardCharsets.UTF_8))
        return "$signingInput.${base64UrlEncode(signature)}"
    }

    suspend fun verifyBearerToken(bearerHeader: String?): Result<JSONObject> {
        if (bearerHeader.isNullOrBlank() || !bearerHeader.startsWith("Bearer ", ignoreCase = true)) {
            return Result.failure(SecurityException("Missing Authorization: Bearer <token> header"))
        }
        val token = bearerHeader.substringAfter(" ").trim()
        val parts = token.split(".")
        if (parts.size != 3) {
            return Result.failure(SecurityException("Malformed JWT structure"))
        }
        return try {
            val signingInput = "${parts[0]}.${parts[1]}"
            val secret = getOrCreateSigningSecret()
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(secret, "HmacSHA256"))
            val expectedSig = mac.doFinal(signingInput.toByteArray(StandardCharsets.UTF_8))
            val actualSig = base64UrlDecode(parts[2])
            if (!MessageDigest.isEqual(expectedSig, actualSig)) {
                return Result.failure(SecurityException("Invalid JWT signature"))
            }
            val payloadJson = JSONObject(String(base64UrlDecode(parts[1]), StandardCharsets.UTF_8))
            val exp = payloadJson.optLong("exp", 0L)
            val nowSec = System.currentTimeMillis() / 1000L
            if (exp <= nowSec) {
                return Result.failure(SecurityException("JWT token expired"))
            }
            Result.success(payloadJson)
        } catch (e: Exception) {
            Result.failure(SecurityException("JWT verification failed: ${e.message}"))
        }
    }

    suspend fun register(
        username: String,
        email: String,
        password: String,
        firebaseUid: String
    ): JwtEndpointResponse {
        val cleanUser = username.trim()
        val cleanEmail = email.trim().lowercase()
        if (cleanUser.length < 3) {
            return JwtEndpointResponse(
                route = "POST /api/auth/register",
                statusCode = 400,
                statusText = "400 Bad Request",
                token = null,
                payloadJson = JSONObject().put("error", "Username must be at least 3 characters.").toString(2)
            )
        }
        if (!cleanEmail.contains("@")) {
            return JwtEndpointResponse(
                route = "POST /api/auth/register",
                statusCode = 400,
                statusText = "400 Bad Request",
                token = null,
                payloadJson = JSONObject().put("error", "Valid email address required.").toString(2)
            )
        }
        if (password.length < 6) {
            return JwtEndpointResponse(
                route = "POST /api/auth/register",
                statusCode = 400,
                statusText = "400 Bad Request",
                token = null,
                payloadJson = JSONObject().put("error", "Password must be at least 6 characters.").toString(2)
            )
        }

        val users = loadUsers()
        if (users.containsKey(cleanUser.lowercase()) || users.values.any { it.email == cleanEmail }) {
            return JwtEndpointResponse(
                route = "POST /api/auth/register",
                statusCode = 409,
                statusText = "409 Conflict",
                token = null,
                payloadJson = JSONObject().put("error", "Account already registered. Use POST /api/auth/login.").toString(2)
            )
        }

        val salt = ByteArray(16).also { secureRandom.nextBytes(it) }
        val hash = hashPassword(password, salt)
        users[cleanUser.lowercase()] = StoredCredential(
            username = cleanUser,
            email = cleanEmail,
            saltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP),
            hashBase64 = Base64.encodeToString(hash, Base64.NO_WRAP)
        )
        saveUsers(users)

        val jwt = signJwt(cleanUser, cleanEmail, firebaseUid)
        val body = JSONObject().apply {
            put("status", "registered")
            put("username", cleanUser)
            put("email", cleanEmail)
            put("tokenType", "Bearer")
            put("expiresIn", 3600)
            put("accessToken", jwt)
        }.toString(2)

        return JwtEndpointResponse(
            route = "POST /api/auth/register",
            statusCode = 201,
            statusText = "201 Created",
            token = jwt,
            payloadJson = body
        )
    }

    suspend fun login(
        usernameOrEmail: String,
        password: String,
        firebaseUid: String
    ): JwtEndpointResponse {
        val lookup = usernameOrEmail.trim().lowercase()
        val users = loadUsers()
        val matched = users[lookup] ?: users.values.firstOrNull { it.email == lookup }
        if (matched == null) {
            return JwtEndpointResponse(
                route = "POST /api/auth/login",
                statusCode = 401,
                statusText = "401 Unauthorized",
                token = null,
                payloadJson = JSONObject().put("error", "Invalid username/email or password.").toString(2)
            )
        }
        val salt = Base64.decode(matched.saltBase64, Base64.NO_WRAP)
        val expectedHash = Base64.decode(matched.hashBase64, Base64.NO_WRAP)
        val candidateHash = hashPassword(password, salt)
        if (!MessageDigest.isEqual(expectedHash, candidateHash)) {
            return JwtEndpointResponse(
                route = "POST /api/auth/login",
                statusCode = 401,
                statusText = "401 Unauthorized",
                token = null,
                payloadJson = JSONObject().put("error", "Invalid username/email or password.").toString(2)
            )
        }

        val jwt = signJwt(matched.username, matched.email, firebaseUid)
        val body = JSONObject().apply {
            put("status", "authenticated")
            put("username", matched.username)
            put("email", matched.email)
            put("tokenType", "Bearer")
            put("expiresIn", 3600)
            put("accessToken", jwt)
        }.toString(2)

        return JwtEndpointResponse(
            route = "POST /api/auth/login",
            statusCode = 200,
            statusText = "200 OK",
            token = jwt,
            payloadJson = body
        )
    }

    suspend fun getProtectedProfile(
        bearerHeader: String?,
        profile: UserProfile?,
        activities: List<ProjectActivity>
    ): JwtEndpointResponse {
        val verification = verifyBearerToken(bearerHeader)
        if (verification.isFailure) {
            val reason = verification.exceptionOrNull()?.message ?: "Unauthorized"
            return JwtEndpointResponse(
                route = "GET /api/profile",
                statusCode = 401,
                statusText = "401 Unauthorized",
                token = null,
                payloadJson = JSONObject().apply {
                    put("error", reason)
                    put("protected", true)
                }.toString(2)
            )
        }
        val claims = verification.getOrThrow()
        val prefsJson = JSONObject().apply {
            put("preferredTheme", profile?.preferredTheme ?: "CYBER_DARK")
            put("preferredLanguage", profile?.preferredLanguage ?: "Kotlin")
            put("defaultMusicStyle", profile?.defaultMusicStyle ?: "Synthwave")
            put("sidebarAutoFetch", profile?.sidebarAutoFetch ?: true)
            put("immersiveWeb", profile?.immersiveWeb ?: false)
        }
        val activityArray = JSONArray()
        activities.take(5).forEach { act ->
            activityArray.put(
                JSONObject().apply {
                    put("actionType", act.actionType)
                    put("title", act.title)
                    put("topic", act.topic)
                }
            )
        }
        val body = JSONObject().apply {
            put("authenticatedUser", claims.optString("username"))
            put("subjectUid", claims.optString("sub"))
            put("preferences", prefsJson)
            put("recentActivityCount", activities.size)
            put("recentActivities", activityArray)
        }.toString(2)

        return JwtEndpointResponse(
            route = "GET /api/profile",
            statusCode = 200,
            statusText = "200 OK",
            token = bearerHeader?.substringAfter(" "),
            payloadJson = body
        )
    }

    fun decodeJwtForDisplay(rawToken: String?): JwtDecodedView? {
        if (rawToken.isNullOrBlank()) return null
        val parts = rawToken.split(".")
        if (parts.size != 3) return null
        return try {
            val headerStr = String(base64UrlDecode(parts[0]), StandardCharsets.UTF_8)
            val payloadStr = String(base64UrlDecode(parts[1]), StandardCharsets.UTF_8)
            val headerPretty = JSONObject(headerStr).toString(2)
            val payloadObj = JSONObject(payloadStr)
            val exp = payloadObj.optLong("exp", 0L)
            val nowSec = System.currentTimeMillis() / 1000L
            JwtDecodedView(
                rawToken = rawToken,
                headerJson = headerPretty,
                payloadJson = payloadObj.toString(2),
                signaturePreview = parts[2].take(24) + "...",
                subject = payloadObj.optString("sub", "unknown"),
                issuer = payloadObj.optString("iss", "unknown"),
                expiresAtEpochSec = exp,
                expired = exp in 1..nowSec
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun base64UrlEncode(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    private fun base64UrlDecode(str: String): ByteArray =
        Base64.decode(str, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
}
