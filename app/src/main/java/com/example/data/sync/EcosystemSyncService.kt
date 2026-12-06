package com.example.data.sync

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class GitHubSyncResult(
    val username: String,
    val displayName: String,
    val publicRepos: Int,
    val profileUrl: String
)

object EcosystemSyncService {

    suspend fun fetchGitHubAccountSummary(rawUsername: String): Result<GitHubSyncResult> =
        withContext(Dispatchers.IO) {
            val cleanUser = rawUsername.trim().removePrefix("@")
            if (cleanUser.isBlank() || !cleanUser.matches(Regex("^[a-zA-Z0-9-]{1,39}$"))) {
                return@withContext Result.failure(
                    IllegalArgumentException("Enter a valid GitHub username (letters, numbers, or hyphens).")
                )
            }

            runCatching {
                val url = URL("https://api.github.com/users/$cleanUser")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8000
                    readTimeout = 8000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "CyberLab-Android")
                }
                try {
                    val code = conn.responseCode
                    val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                        ?.bufferedReader()
                        ?.use { it.readText() }
                        .orEmpty()
                    if (code !in 200..299) {
                        val msg = runCatching { JSONObject(body).optString("message") }
                            .getOrNull()
                            ?.takeIf { it.isNotBlank() }
                            ?: "GitHub returned HTTP $code"
                        throw IllegalStateException(msg)
                    }
                    val json = JSONObject(body)
                    GitHubSyncResult(
                        username = json.optString("login", cleanUser),
                        displayName = json.optString("name", "").ifBlank { cleanUser },
                        publicRepos = json.optInt("public_repos", 0),
                        profileUrl = json.optString("html_url", "https://github.com/$cleanUser")
                    )
                } finally {
                    conn.disconnect()
                }
            }
        }

    fun launchWhatsAppSyncBridge(
        context: Context,
        deviceName: String,
        firmwareLabel: String,
        trackCount: Int
    ): Boolean {
        val message = "CyberLab Sync • $deviceName ($firmwareLabel) is synced with $trackCount saved tracks."
        val waUri = Uri.parse("https://wa.me/?text=${Uri.encode(message)}")
        val viewIntent = Intent(Intent.ACTION_VIEW, waUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val launchedView = runCatching {
            context.startActivity(viewIntent)
            true
        }.getOrDefault(false)
        if (launchedView) return true

        val shareIntent = Intent.createChooser(
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, message)
            },
            "Sync Status via WhatsApp"
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(shareIntent)
            true
        }.getOrDefault(false)
    }

    fun launchFacebookSyncBridge(
        context: Context,
        deviceName: String
    ): Boolean {
        val quote = "Synced $deviceName on CyberLab Studio"
        val fbUri = Uri.parse(
            "https://www.facebook.com/sharer/sharer.php?u=${Uri.encode("https://draco10101-cyberlab.ai.studio/")}&quote=${Uri.encode(quote)}"
        )
        val viewIntent = Intent(Intent.ACTION_VIEW, fbUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(viewIntent)
            true
        }.getOrDefault(false)
    }

    fun openGitHubProfile(context: Context, username: String): Boolean {
        val clean = username.trim().removePrefix("@").ifBlank { return false }
        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://github.com/$clean")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
