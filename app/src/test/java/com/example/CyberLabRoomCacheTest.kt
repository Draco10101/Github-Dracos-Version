package com.example

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CachedActivityEntity
import com.example.data.local.CachedAiContentEntity
import com.example.data.local.CachedMusicTrackEntity
import com.example.data.local.CyberLabDao
import com.example.data.local.CyberLabDatabase
import com.example.data.local.DocSearchHistoryEntity
import com.example.data.model.AiContentType
import com.example.data.model.ContextualDocBundle
import com.example.data.model.MusicTrack
import com.example.ui.music.ActiveSynthPlayerCard
import com.example.ui.music.CachedAiMusicCard
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CyberLabRoomCacheTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: CyberLabDatabase
    private lateinit var dao: CyberLabDao

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CyberLabDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.cyberLabDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `offline pending activities survive cloud snapshot sync until confirmed`() = runTest {
        val userId = "user-123"
        val pendingLocal = CachedActivityEntity(
            id = "local-act-1",
            userId = userId,
            actionType = "FILE_EDIT",
            title = "Edited auth_jwt_middleware.kt",
            detail = "Offline edit",
            topic = "JWT Auth",
            createdAtEpochMs = 2000L,
            pendingSync = true
        )
        dao.upsertActivity(pendingLocal)

        val cloudItem = CachedActivityEntity(
            id = "cloud-act-1",
            userId = userId,
            actionType = "MUSIC_GEN",
            title = "Composed Neon Drift",
            detail = "SOUNDTRACK • 120 BPM",
            topic = "AI Music Studio",
            createdAtEpochMs = 1000L,
            pendingSync = false
        )
        dao.syncCloudActivities(userId, listOf(cloudItem))

        val cached = dao.observeActivities(userId).first()
        assertEquals(2, cached.size)
        assertEquals("local-act-1", cached.first().id)
        assertTrue(cached.first().pendingSync)
        assertEquals(1, dao.getPendingActivities(userId).size)

        // Once server confirms local-act-1, pending flag clears cleanly
        dao.markActivitySynced(userId, "local-act-1")
        assertEquals(0, dao.getPendingActivities(userId).size)
    }

    @Test
    fun `offline music tracks cache and map melody and bass notes accurately`() = runTest {
        val userId = "user-123"
        val track = CachedMusicTrackEntity(
            id = "track-offline-1",
            userId = userId,
            title = "Offline Synth Loop",
            category = "BACKGROUND",
            mood = "Cyberpunk Focus",
            prompt = "Neon rooftop rain",
            bpm = 118L,
            keySignature = "A Minor",
            instrumentPreset = "SYNTH_WAVE",
            melodyNotesCsv = "69,72,76,79",
            bassNotesCsv = "45,45,48,48",
            linerNotes = "Generated offline",
            createdAtEpochMs = 5000L,
            pendingSync = true
        )

        dao.upsertTrack(track)

        val loaded = dao.observeTracks(userId).first()
        assertEquals(1, loaded.size)
        val domain = loaded.first().toDomain()
        assertEquals("Offline Synth Loop", domain.title)
        assertEquals(listOf(69L, 72L, 76L, 79L), domain.melodyNotes)
        assertEquals(listOf(45L, 45L, 48L, 48L), domain.bassNotes)

        dao.deleteTrackById(userId, "track-offline-1")
        assertTrue(dao.observeTracks(userId).first().isEmpty())
    }

    @Test
    fun `doc search history persists, touches to top, and clears cleanly`() = runTest {
        val userId = "user-123"
        val bundle = ContextualDocBundle(
            topic = "JWT HS256",
            language = "Kotlin",
            summary = "Verifies HMAC-SHA256 signatures.",
            keyConcepts = listOf("Mac", "Base64"),
            snippetTitle = "Verify JWT",
            codeExample = "fun verify() = true",
            securityTip = "Use constant-time equality."
        )
        val topicEntry = DocSearchHistoryEntity.fromTopicDocs(
            userId = userId,
            fileName = "auth_jwt_middleware.kt",
            topic = "JWT HS256",
            language = "Kotlin",
            bundle = bundle,
            searchedAtEpochMs = 1000L
        )
        val qaEntry = DocSearchHistoryEntity.fromFollowUp(
            userId = userId,
            fileName = "auth_jwt_middleware.kt",
            language = "Kotlin",
            question = "Why constant time comparison?",
            answer = "It prevents timing side-channel attacks.",
            searchedAtEpochMs = 2000L
        )

        dao.upsertDocSearchHistory(topicEntry)
        dao.upsertDocSearchHistory(qaEntry)

        var history = dao.observeDocSearchHistory(userId).first()
        assertEquals(2, history.size)
        assertEquals("Why constant time comparison?", history.first().queryText)

        // Revisiting the older topic bumps it to the top
        dao.touchDocSearchHistory(userId, topicEntry.queryKey, 3000L)
        history = dao.observeDocSearchHistory(userId).first()
        assertEquals("JWT HS256", history.first().queryText)
        assertNotNull(history.first().toDomain().docBundle)

        dao.deleteDocSearchHistoryItem(userId, qaEntry.queryKey)
        assertEquals(1, dao.observeDocSearchHistory(userId).first().size)

        dao.clearDocSearchHistory(userId)
        assertTrue(dao.observeDocSearchHistory(userId).first().isEmpty())
    }

    @Test
    fun `cached AI docs resolve offline by exact key, topic, or filename`() = runTest {
        val userId = "user-offline"
        val bundle = ContextualDocBundle(
            topic = "Room Offline Cache",
            language = "Kotlin",
            summary = "Room caches AI docs locally for offline reading.",
            keyConcepts = listOf("DAO", "Entity"),
            snippetTitle = "Query Cache",
            codeExample = "dao.getLatestDocsByFile(userId, fileName)",
            securityTip = "Scope cache lookups by userId."
        )
        val entry = DocSearchHistoryEntity.fromTopicDocs(
            userId = userId,
            fileName = "offline_docs.kt",
            topic = "Room Offline Cache",
            language = "Kotlin",
            bundle = bundle,
            searchedAtEpochMs = 4200L
        )
        dao.upsertDocSearchHistory(entry)

        val byKey = dao.getDocSearchByKey(userId, entry.queryKey)?.toDomain()?.docBundle
        assertNotNull(byKey)
        assertTrue(byKey!!.isFromCache)
        assertEquals(4200L, byKey.cachedAtEpochMs)

        val byTopic = dao.getLatestDocsByTopic(userId, "room offline cache")?.toDomain()?.docBundle
        assertEquals("Room caches AI docs locally for offline reading.", byTopic?.summary)

        val byFile = dao.getLatestDocsByFile(userId, "OFFLINE_DOCS.KT")?.toDomain()?.docBundle
        assertEquals("Query Cache", byFile?.snippetTitle)
    }

    @Test
    fun `user avatar URI persists, updates, and deletes in Room per user`() = runTest {
        val userA = "user-avatar-a"
        val userB = "user-avatar-b"

        assertEquals(null, dao.observeUserAvatarUri(userA).first())

        dao.upsertUserAvatar(
            com.example.data.local.UserAvatarEntity(
                userId = userA,
                avatarUri = "content://com.aistudio.cyberlab.drxkpq.fileprovider/profile_avatars/avatar_1.jpg",
                updatedAtEpochMs = 1000L
            )
        )
        dao.upsertUserAvatar(
            com.example.data.local.UserAvatarEntity(
                userId = userB,
                avatarUri = "content://com.aistudio.cyberlab.drxkpq.fileprovider/profile_avatars/avatar_2.jpg",
                updatedAtEpochMs = 2000L
            )
        )

        assertEquals(
            "content://com.aistudio.cyberlab.drxkpq.fileprovider/profile_avatars/avatar_1.jpg",
            dao.observeUserAvatarUri(userA).first()
        )
        assertEquals(
            "content://com.aistudio.cyberlab.drxkpq.fileprovider/profile_avatars/avatar_2.jpg",
            dao.observeUserAvatarUri(userB).first()
        )

        dao.deleteUserAvatar(userA)
        assertEquals(null, dao.observeUserAvatarUri(userA).first())
        assertNotNull(dao.getUserAvatar(userB))
    }

    @Test
    fun `cached_ai_content Room layer persists docs, Q&A, and music tracks per user offline`() = runTest {
        val userId = "user-ai-cache"
        val otherUser = "user-other"

        val docEntity = CachedAiContentEntity.fromDocBundle(
            userId = userId,
            fileName = "auth_jwt_middleware.kt",
            topic = "JWT HS256",
            language = "Kotlin",
            bundle = ContextualDocBundle(
                topic = "JWT HS256",
                language = "Kotlin",
                summary = "Verifies HMAC-SHA256 signatures cleanly.",
                keyConcepts = listOf("HMAC", "ConstantTime"),
                snippetTitle = "Verify Bearer",
                codeExample = "fun verify() = true",
                securityTip = "Reject unsigned tokens."
            ),
            nowEpochMs = 1000L
        )
        val qaEntity = CachedAiContentEntity.fromFollowUp(
            userId = userId,
            fileName = "auth_jwt_middleware.kt",
            language = "Kotlin",
            question = "Why check exp claim?",
            answer = "To prevent replay of expired tokens.",
            nowEpochMs = 2000L
        )
        val musicTrack = MusicTrack(
            id = "ai-track-1",
            userId = userId,
            title = "Midnight Matrix",
            category = "SOUNDTRACK",
            mood = "Cyberpunk Synthwave",
            prompt = "Neon rain synth loop",
            bpm = 124L,
            keySignature = "D Minor",
            instrumentPreset = "SYNTH_WAVE",
            melodyNotes = listOf(62L, 65L, 69L, 74L),
            bassNotes = listOf(38L, 38L, 41L, 41L),
            linerNotes = "Cached for offline studio playback"
        )
        val musicEntity = CachedAiContentEntity.fromMusicTrack(
            userId = userId,
            track = musicTrack,
            nowEpochMs = 3000L
        )
        val otherUserEntity = CachedAiContentEntity.fromFollowUp(
            userId = otherUser,
            fileName = "other.kt",
            language = "Kotlin",
            question = "Isolated?",
            answer = "Yes",
            nowEpochMs = 4000L
        )

        dao.upsertCachedAiContent(docEntity)
        dao.upsertCachedAiContent(qaEntity)
        dao.upsertCachedAiContent(musicEntity)
        dao.upsertCachedAiContent(otherUserEntity)

        val allForUser = dao.observeCachedAiContent(userId).first()
        assertEquals(3, allForUser.size)
        assertEquals(AiContentType.MUSIC_TRACK.name, allForUser.first().contentType)

        val musicOnly = dao.observeCachedAiContentByType(userId, AiContentType.MUSIC_TRACK.name).first()
        assertEquals(1, musicOnly.size)
        val parsedTrack = musicOnly.first().toDomain().musicTrack
        assertNotNull(parsedTrack)
        assertEquals("Midnight Matrix", parsedTrack!!.title)
        assertEquals(124L, parsedTrack.bpm)
        assertEquals(listOf(62L, 65L, 69L, 74L), parsedTrack.melodyNotes)
        assertEquals(listOf(38L, 38L, 41L, 41L), parsedTrack.bassNotes)

        val lookedUpDoc = dao.getLatestAiContentByTypeAndContext(
            userId,
            AiContentType.DOC_BUNDLE.name,
            "AUTH_JWT_MIDDLEWARE.KT"
        )?.toDomain()?.docBundle
        assertNotNull(lookedUpDoc)
        assertTrue(lookedUpDoc!!.isFromCache)
        assertEquals("Verify Bearer", lookedUpDoc.snippetTitle)

        val lookedUpQa = dao.getLatestAiContentByTypeAndQuery(
            userId,
            AiContentType.FOLLOW_UP_QA.name,
            "why check exp claim?"
        )?.toDomain()?.followUpAnswer
        assertEquals("To prevent replay of expired tokens.", lookedUpQa)

        // Touch doc entry to promote it to most recently accessed
        dao.touchCachedAiContent(userId, docEntity.contentKey, 5000L)
        assertEquals(docEntity.contentKey, dao.observeCachedAiContent(userId).first().first().contentKey)

        dao.deleteCachedAiContent(userId, qaEntity.contentKey)
        assertNull(dao.getCachedAiContentByKey(userId, qaEntity.contentKey))

        dao.clearCachedAiContent(userId)
        assertTrue(dao.observeCachedAiContent(userId).first().isEmpty())
        assertEquals(1, dao.observeCachedAiContent(otherUser).first().size)
    }

    @Test
    fun `ActiveSynthPlayerCard and CachedAiMusicCard expose Room offline cache badges and actions`() {
        val sampleTrack = MusicTrack(
            id = "cached-synth-1",
            userId = "user-ui",
            title = "Offline Orbital Arp",
            category = "SOUNDTRACK",
            mood = "Cyberpunk",
            prompt = "Orbital arpeggio",
            bpm = 128L,
            keySignature = "C Minor",
            instrumentPreset = "SYNTH_WAVE",
            melodyNotes = listOf(60L, 63L, 67L, 72L),
            bassNotes = listOf(36L, 36L, 39L, 39L),
            linerNotes = "Loaded offline"
        )
        val cachedItem = CachedAiContentEntity.fromMusicTrack(
            userId = "user-ui",
            track = sampleTrack,
            nowEpochMs = 1_700_000_000_000L
        ).toDomain()

        var loadClicked = false
        var deleteClicked = false

        composeRule.setContent {
            MaterialTheme {
                androidx.compose.foundation.layout.Column {
                    ActiveSynthPlayerCard(
                        track = sampleTrack,
                        isPlaying = false,
                        waveformBars = listOf(0.2f, 0.6f, 0.8f, 0.4f),
                        bpmValue = 128f,
                        cachedAtEpochMs = cachedItem.cachedAtEpochMs,
                        onBpmChange = {},
                        onPlay = {},
                        onStop = {},
                        onSave = {},
                        onExportWav = {}
                    )
                    CachedAiMusicCard(
                        item = cachedItem,
                        isPlaying = false,
                        onLoadAndPlay = { loadClicked = true },
                        onDelete = { deleteClicked = true }
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("active_synth_room_cache_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("cached_ai_music_card").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("delete_cached_ai_music_button").assertIsDisplayed().performClick()

        assertTrue(loadClicked)
        assertTrue(deleteClicked)
    }

    @Test
    fun `registered_devices Room table persists firmware telemetry, sync flags, and isolates per user`() = runTest {
        val userA = "user-devices-a"
        val userB = "user-devices-b"

        val primaryDevice = com.example.data.local.CachedRegisteredDeviceEntity.fromDomain(
            device = com.example.data.model.RegisteredDevice(
                id = "dev_pixel_8_pro",
                userId = userA,
                deviceName = "Google Pixel 8 Pro",
                manufacturer = "Google",
                model = "Pixel 8 Pro",
                osVersion = "Android 15",
                sdkInt = 35L,
                securityPatch = "2026-11-05",
                firmwareBuild = "AP4A.250205.002",
                appVersion = "1.0",
                syncStatus = "FIRMWARE_PENDING",
                alwaysOnlineEnabled = true,
                biometricProtected = true,
                passkeysReady = true
            ),
            pendingSync = true
        )
        val otherUserDevice = com.example.data.local.CachedRegisteredDeviceEntity.fromDomain(
            device = com.example.data.model.RegisteredDevice(
                id = "dev_pixel_8_pro",
                userId = userB,
                deviceName = "Other Account Phone",
                manufacturer = "Google",
                model = "Pixel 8 Pro",
                osVersion = "Android 15",
                sdkInt = 35L,
                securityPatch = "2026-11-05",
                firmwareBuild = "AP4A.250205.002",
                appVersion = "1.0",
                syncStatus = "ONLINE_SYNCED",
                alwaysOnlineEnabled = true,
                biometricProtected = false,
                passkeysReady = false
            ),
            pendingSync = false
        )

        dao.upsertRegisteredDevice(primaryDevice)
        dao.upsertRegisteredDevice(otherUserDevice)

        assertEquals(1, dao.getPendingRegisteredDevices(userA).size)
        assertEquals(0, dao.getPendingRegisteredDevices(userB).size)

        dao.markRegisteredDeviceSynced(userA, "dev_pixel_8_pro", "ONLINE_SYNCED", 9000L)
        assertEquals(0, dao.getPendingRegisteredDevices(userA).size)
        val synced = dao.getRegisteredDevice(userA, "dev_pixel_8_pro")
        assertNotNull(synced)
        assertEquals("ONLINE_SYNCED", synced!!.syncStatus)

        dao.deleteRegisteredDevice(userA, "dev_pixel_8_pro")
        assertTrue(dao.observeRegisteredDevices(userA).first().isEmpty())
        assertEquals(1, dao.observeRegisteredDevices(userB).first().size)
    }
}


