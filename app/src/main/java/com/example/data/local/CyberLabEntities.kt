package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.data.model.AiContentType
import com.example.data.model.CachedAiContentItem
import com.example.data.model.ContextualDocBundle
import com.example.data.model.DocSearchHistoryItem
import com.example.data.model.MusicTrack
import com.example.data.model.ProjectActivity
import com.example.data.model.RegisteredDevice
import com.google.firebase.Timestamp
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date

@Entity(tableName = "cached_activities")
data class CachedActivityEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val actionType: String,
    val title: String,
    val detail: String,
    val topic: String,
    val createdAtEpochMs: Long,
    val pendingSync: Boolean = false
) {
    fun toDomain(): ProjectActivity = ProjectActivity(
        id = id,
        userId = userId,
        actionType = actionType,
        title = title,
        detail = detail,
        topic = topic,
        createdAt = Timestamp(Date(createdAtEpochMs))
    )

    companion object {
        fun fromDomain(
            activity: ProjectActivity,
            pendingSync: Boolean = false
        ): CachedActivityEntity {
            val epochMs = activity.createdAt?.toDate()?.time ?: System.currentTimeMillis()
            return CachedActivityEntity(
                id = activity.id,
                userId = activity.userId,
                actionType = activity.actionType,
                title = activity.title,
                detail = activity.detail,
                topic = activity.topic,
                createdAtEpochMs = epochMs,
                pendingSync = pendingSync
            )
        }
    }
}

@Entity(tableName = "cached_tracks")
data class CachedMusicTrackEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val title: String,
    val category: String,
    val mood: String,
    val prompt: String,
    val bpm: Long,
    val keySignature: String,
    val instrumentPreset: String,
    val melodyNotesCsv: String,
    val bassNotesCsv: String,
    val linerNotes: String,
    val createdAtEpochMs: Long,
    val pendingSync: Boolean = false
) {
    fun toDomain(): MusicTrack = MusicTrack(
        id = id,
        userId = userId,
        title = title,
        category = category,
        mood = mood,
        prompt = prompt,
        bpm = bpm,
        keySignature = keySignature,
        instrumentPreset = instrumentPreset,
        melodyNotes = melodyNotesCsv.split(",")
            .mapNotNull { it.trim().toLongOrNull() }
            .ifEmpty { listOf(69L, 72L, 76L) },
        bassNotes = bassNotesCsv.split(",")
            .mapNotNull { it.trim().toLongOrNull() }
            .ifEmpty { listOf(45L, 45L, 48L) },
        linerNotes = linerNotes,
        createdAt = Timestamp(Date(createdAtEpochMs))
    )

    companion object {
        fun fromDomain(
            track: MusicTrack,
            pendingSync: Boolean = false
        ): CachedMusicTrackEntity {
            val epochMs = track.createdAt?.toDate()?.time ?: System.currentTimeMillis()
            return CachedMusicTrackEntity(
                id = track.id,
                userId = track.userId,
                title = track.title,
                category = track.category,
                mood = track.mood,
                prompt = track.prompt,
                bpm = track.bpm,
                keySignature = track.keySignature,
                instrumentPreset = track.instrumentPreset,
                melodyNotesCsv = track.melodyNotes.joinToString(","),
                bassNotesCsv = track.bassNotes.joinToString(","),
                linerNotes = track.linerNotes,
                createdAtEpochMs = epochMs,
                pendingSync = pendingSync
            )
        }
    }
}

@Entity(tableName = "doc_search_history")
data class DocSearchHistoryEntity(
    @PrimaryKey val queryKey: String,
    val userId: String,
    val queryType: String,
    val queryText: String,
    val fileName: String,
    val language: String,
    val summary: String,
    val keyConceptsJson: String,
    val snippetTitle: String,
    val codeExample: String,
    val securityTip: String,
    val followUpAnswer: String?,
    val searchedAtEpochMs: Long
) {
    fun toDomain(): DocSearchHistoryItem {
        val concepts = runCatching {
            val arr = JSONArray(keyConceptsJson)
            (0 until arr.length()).map { arr.getString(it) }
        }.getOrDefault(emptyList())

        val bundle = if (queryType == QUERY_TYPE_TOPIC_DOCS && summary.isNotBlank()) {
            ContextualDocBundle(
                topic = queryText,
                language = language,
                summary = summary,
                keyConcepts = concepts,
                snippetTitle = snippetTitle,
                codeExample = codeExample,
                securityTip = securityTip,
                isFromCache = true,
                cachedAtEpochMs = searchedAtEpochMs
            )
        } else {
            null
        }

        return DocSearchHistoryItem(
            queryKey = queryKey,
            userId = userId,
            queryType = queryType,
            queryText = queryText,
            fileName = fileName,
            language = language,
            docBundle = bundle,
            followUpAnswer = followUpAnswer,
            searchedAtEpochMs = searchedAtEpochMs
        )
    }

    companion object {
        const val QUERY_TYPE_TOPIC_DOCS = "TOPIC_DOCS"
        const val QUERY_TYPE_FOLLOW_UP_QA = "FOLLOW_UP_QA"

        fun buildQueryKey(
            userId: String,
            queryType: String,
            fileName: String,
            queryText: String
        ): String {
            return "$userId|$queryType|${fileName.trim().lowercase()}|${queryText.trim().lowercase()}"
        }

        fun fromTopicDocs(
            userId: String,
            fileName: String,
            topic: String,
            language: String,
            bundle: ContextualDocBundle,
            searchedAtEpochMs: Long = System.currentTimeMillis()
        ): DocSearchHistoryEntity {
            val conceptsJson = JSONArray(bundle.keyConcepts).toString()
            return DocSearchHistoryEntity(
                queryKey = buildQueryKey(userId, QUERY_TYPE_TOPIC_DOCS, fileName, topic),
                userId = userId,
                queryType = QUERY_TYPE_TOPIC_DOCS,
                queryText = topic.trim(),
                fileName = fileName.trim(),
                language = language.trim(),
                summary = bundle.summary,
                keyConceptsJson = conceptsJson,
                snippetTitle = bundle.snippetTitle,
                codeExample = bundle.codeExample,
                securityTip = bundle.securityTip,
                followUpAnswer = null,
                searchedAtEpochMs = searchedAtEpochMs
            )
        }

        fun fromFollowUp(
            userId: String,
            fileName: String,
            language: String,
            question: String,
            answer: String,
            searchedAtEpochMs: Long = System.currentTimeMillis()
        ): DocSearchHistoryEntity {
            return DocSearchHistoryEntity(
                queryKey = buildQueryKey(userId, QUERY_TYPE_FOLLOW_UP_QA, fileName, question),
                userId = userId,
                queryType = QUERY_TYPE_FOLLOW_UP_QA,
                queryText = question.trim(),
                fileName = fileName.trim(),
                language = language.trim(),
                summary = "",
                keyConceptsJson = "[]",
                snippetTitle = "",
                codeExample = "",
                securityTip = "",
                followUpAnswer = answer,
                searchedAtEpochMs = searchedAtEpochMs
            )
        }
    }
}

@Entity(tableName = "user_avatars")
data class UserAvatarEntity(
    @PrimaryKey val userId: String,
    val avatarUri: String,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "cached_ai_content")
data class CachedAiContentEntity(
    @PrimaryKey val contentKey: String,
    val userId: String,
    val contentType: String,
    val title: String,
    val promptOrQuery: String,
    val contextLabel: String,
    val payloadJson: String,
    val cachedAtEpochMs: Long,
    val lastAccessedEpochMs: Long
) {
    fun toDomain(): CachedAiContentItem {
        val type = runCatching { AiContentType.valueOf(contentType) }
            .getOrDefault(AiContentType.DOC_BUNDLE)

        return when (type) {
            AiContentType.DOC_BUNDLE -> {
                val bundle = runCatching {
                    val obj = JSONObject(payloadJson)
                    val conceptsJson = obj.optJSONArray("keyConcepts") ?: JSONArray()
                    val concepts = (0 until conceptsJson.length()).map { conceptsJson.optString(it) }
                        .filter { it.isNotBlank() }
                    ContextualDocBundle(
                        topic = obj.optString("topic").ifBlank { promptOrQuery },
                        language = obj.optString("language").ifBlank { "Kotlin" },
                        summary = obj.optString("summary"),
                        keyConcepts = concepts,
                        snippetTitle = obj.optString("snippetTitle"),
                        codeExample = obj.optString("codeExample"),
                        securityTip = obj.optString("securityTip"),
                        isFromCache = true,
                        cachedAtEpochMs = cachedAtEpochMs
                    )
                }.getOrNull()
                CachedAiContentItem(
                    contentKey = contentKey,
                    userId = userId,
                    contentType = type,
                    title = title,
                    promptOrQuery = promptOrQuery,
                    contextLabel = contextLabel,
                    docBundle = bundle,
                    cachedAtEpochMs = cachedAtEpochMs,
                    lastAccessedEpochMs = lastAccessedEpochMs
                )
            }

            AiContentType.FOLLOW_UP_QA -> {
                val answer = runCatching {
                    JSONObject(payloadJson).optString("answer")
                }.getOrNull()
                CachedAiContentItem(
                    contentKey = contentKey,
                    userId = userId,
                    contentType = type,
                    title = title,
                    promptOrQuery = promptOrQuery,
                    contextLabel = contextLabel,
                    followUpAnswer = answer,
                    cachedAtEpochMs = cachedAtEpochMs,
                    lastAccessedEpochMs = lastAccessedEpochMs
                )
            }

            AiContentType.MUSIC_TRACK -> {
                val track = runCatching {
                    val obj = JSONObject(payloadJson)
                    val melodyArr = obj.optJSONArray("melodyNotes") ?: JSONArray()
                    val bassArr = obj.optJSONArray("bassNotes") ?: JSONArray()
                    val melody = (0 until melodyArr.length()).map { melodyArr.optLong(it, 0L) }
                        .ifEmpty { listOf(69L, 72L, 76L, 79L) }
                    val bass = (0 until bassArr.length()).map { bassArr.optLong(it, 0L) }
                        .ifEmpty { listOf(45L, 45L, 48L, 48L) }
                    MusicTrack(
                        id = obj.optString("id").ifBlank { contentKey },
                        userId = userId,
                        title = obj.optString("title").ifBlank { title },
                        category = obj.optString("category").ifBlank { "SOUNDTRACK" },
                        mood = obj.optString("mood").ifBlank { "Cyberpunk Focus" },
                        prompt = obj.optString("prompt").ifBlank { promptOrQuery },
                        bpm = obj.optLong("bpm", 120L),
                        keySignature = obj.optString("keySignature").ifBlank { "A Minor" },
                        instrumentPreset = obj.optString("instrumentPreset").ifBlank { "SYNTH_WAVE" },
                        melodyNotes = melody,
                        bassNotes = bass,
                        linerNotes = obj.optString("linerNotes"),
                        createdAt = Timestamp(Date(cachedAtEpochMs))
                    )
                }.getOrNull()
                CachedAiContentItem(
                    contentKey = contentKey,
                    userId = userId,
                    contentType = type,
                    title = title,
                    promptOrQuery = promptOrQuery,
                    contextLabel = contextLabel,
                    musicTrack = track,
                    cachedAtEpochMs = cachedAtEpochMs,
                    lastAccessedEpochMs = lastAccessedEpochMs
                )
            }
        }
    }

    companion object {
        fun buildKey(
            userId: String,
            contentType: AiContentType,
            contextLabel: String,
            promptOrQuery: String
        ): String {
            return "$userId|${contentType.name}|${contextLabel.trim().lowercase()}|${promptOrQuery.trim().lowercase()}"
        }

        fun fromDocBundle(
            userId: String,
            fileName: String,
            topic: String,
            language: String,
            bundle: ContextualDocBundle,
            nowEpochMs: Long = System.currentTimeMillis()
        ): CachedAiContentEntity {
            val cleanTopic = topic.trim()
            val cleanFile = fileName.trim()
            val payload = JSONObject().apply {
                put("topic", cleanTopic)
                put("language", language.trim())
                put("summary", bundle.summary)
                put("keyConcepts", JSONArray(bundle.keyConcepts))
                put("snippetTitle", bundle.snippetTitle)
                put("codeExample", bundle.codeExample)
                put("securityTip", bundle.securityTip)
            }.toString()

            return CachedAiContentEntity(
                contentKey = buildKey(userId, AiContentType.DOC_BUNDLE, cleanFile, cleanTopic),
                userId = userId,
                contentType = AiContentType.DOC_BUNDLE.name,
                title = bundle.snippetTitle.ifBlank { cleanTopic },
                promptOrQuery = cleanTopic,
                contextLabel = cleanFile,
                payloadJson = payload,
                cachedAtEpochMs = nowEpochMs,
                lastAccessedEpochMs = nowEpochMs
            )
        }

        fun fromFollowUp(
            userId: String,
            fileName: String,
            language: String,
            question: String,
            answer: String,
            nowEpochMs: Long = System.currentTimeMillis()
        ): CachedAiContentEntity {
            val cleanQuestion = question.trim()
            val cleanFile = fileName.trim()
            val payload = JSONObject().apply {
                put("question", cleanQuestion)
                put("language", language.trim())
                put("answer", answer)
            }.toString()

            return CachedAiContentEntity(
                contentKey = buildKey(userId, AiContentType.FOLLOW_UP_QA, cleanFile, cleanQuestion),
                userId = userId,
                contentType = AiContentType.FOLLOW_UP_QA.name,
                title = cleanQuestion.take(80),
                promptOrQuery = cleanQuestion,
                contextLabel = cleanFile,
                payloadJson = payload,
                cachedAtEpochMs = nowEpochMs,
                lastAccessedEpochMs = nowEpochMs
            )
        }

        fun fromMusicTrack(
            userId: String,
            track: MusicTrack,
            nowEpochMs: Long = System.currentTimeMillis()
        ): CachedAiContentEntity {
            val cleanPrompt = track.prompt.trim().ifBlank { track.mood.trim().ifBlank { track.title } }
            val cleanCategory = track.category.trim().ifBlank { "SOUNDTRACK" }
            val contentKey = buildKey(userId, AiContentType.MUSIC_TRACK, cleanCategory, cleanPrompt)
            val payload = JSONObject().apply {
                put("id", track.id.ifBlank { "ai_music_${contentKey.hashCode().toUInt()}" })
                put("title", track.title)
                put("category", cleanCategory)
                put("mood", track.mood)
                put("prompt", cleanPrompt)
                put("bpm", track.bpm)
                put("keySignature", track.keySignature)
                put("instrumentPreset", track.instrumentPreset)
                put("melodyNotes", JSONArray(track.melodyNotes))
                put("bassNotes", JSONArray(track.bassNotes))
                put("linerNotes", track.linerNotes)
            }.toString()

            return CachedAiContentEntity(
                contentKey = contentKey,
                userId = userId,
                contentType = AiContentType.MUSIC_TRACK.name,
                title = track.title.ifBlank { "AI Composition" },
                promptOrQuery = cleanPrompt,
                contextLabel = cleanCategory,
                payloadJson = payload,
                cachedAtEpochMs = nowEpochMs,
                lastAccessedEpochMs = nowEpochMs
            )
        }
    }
}

@Entity(tableName = "registered_devices")
data class CachedRegisteredDeviceEntity(
    @PrimaryKey val recordKey: String,
    val deviceId: String,
    val userId: String,
    val deviceName: String,
    val manufacturer: String,
    val model: String,
    val osVersion: String,
    val sdkInt: Long,
    val securityPatch: String,
    val firmwareBuild: String,
    val appVersion: String,
    val syncStatus: String,
    val alwaysOnlineEnabled: Boolean,
    val biometricProtected: Boolean,
    val passkeysReady: Boolean,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val pendingSync: Boolean = false
) {
    fun toDomain(): RegisteredDevice = RegisteredDevice(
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
        passkeysReady = passkeysReady,
        createdAt = Timestamp(Date(createdAtEpochMs)),
        updatedAt = Timestamp(Date(updatedAtEpochMs))
    )

    companion object {
        fun buildRecordKey(userId: String, deviceId: String): String = "$userId|$deviceId"

        fun fromDomain(
            device: RegisteredDevice,
            pendingSync: Boolean = false
        ): CachedRegisteredDeviceEntity {
            val now = System.currentTimeMillis()
            val createdMs = device.createdAt?.toDate()?.time ?: now
            val updatedMs = device.updatedAt?.toDate()?.time ?: now
            return CachedRegisteredDeviceEntity(
                recordKey = buildRecordKey(device.userId, device.id),
                deviceId = device.id,
                userId = device.userId,
                deviceName = device.deviceName,
                manufacturer = device.manufacturer,
                model = device.model,
                osVersion = device.osVersion,
                sdkInt = device.sdkInt,
                securityPatch = device.securityPatch,
                firmwareBuild = device.firmwareBuild,
                appVersion = device.appVersion,
                syncStatus = device.syncStatus,
                alwaysOnlineEnabled = device.alwaysOnlineEnabled,
                biometricProtected = device.biometricProtected,
                passkeysReady = device.passkeysReady,
                createdAtEpochMs = createdMs,
                updatedAtEpochMs = updatedMs,
                pendingSync = pendingSync
            )
        }
    }
}

