package com.example

import com.example.data.export.ActivityCsvExporter
import com.example.data.model.MusicTrack
import com.example.data.model.ProjectActivity
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class ActivityCsvExporterTest {

    @Test
    fun `buildCsv escapes commas quotes and newlines cleanly`() {
        val now = 1_764_400_000_000L
        val activities = listOf(
            ProjectActivity(
                id = "act-1",
                userId = "u1",
                actionType = "FILE_EDIT",
                title = "Updated \"auth\", middleware",
                detail = "Line 1\nLine 2",
                topic = "JWT, Auth",
                createdAt = Timestamp(Date(now))
            )
        )
        val tracks = listOf(
            MusicTrack(
                id = "trk-1",
                userId = "u1",
                title = "Neon, Drift",
                category = "SOUNDTRACK",
                mood = "Cyberpunk",
                prompt = "Rainy \"skyline\"",
                bpm = 124L,
                keySignature = "A Minor",
                instrumentPreset = "SYNTH_WAVE",
                createdAt = Timestamp(Date(now))
            )
        )

        val result = ActivityCsvExporter.buildCsv(
            activities = activities,
            tracks = tracks,
            windowDays = 7,
            nowEpochMs = now
        )

        assertEquals(1, result.activityRowCount)
        assertEquals(1, result.trackRowCount)
        assertEquals(2, result.totalRows)
        assertTrue(result.csvContent.contains("\"Updated \"\"auth\"\", middleware\""))
        assertTrue(result.csvContent.contains("\"Line 1\nLine 2\""))
        assertTrue(result.csvContent.contains("\"Neon, Drift\""))
        assertTrue(result.csvContent.contains(",124,A Minor,SYNTH_WAVE"))
    }

    @Test
    fun `buildCsv respects time window filter and includes all when null`() {
        val now = 1_764_400_000_000L
        val tenDaysAgo = now - 10L * 24L * 60L * 60L * 1000L
        val activities = listOf(
            ProjectActivity(
                id = "recent",
                userId = "u1",
                actionType = "DOC_FETCH",
                title = "Recent Doc",
                createdAt = Timestamp(Date(now))
            ),
            ProjectActivity(
                id = "old",
                userId = "u1",
                actionType = "FILE_EDIT",
                title = "Old Edit",
                createdAt = Timestamp(Date(tenDaysAgo))
            )
        )

        val sevenDayResult = ActivityCsvExporter.buildCsv(activities, emptyList(), windowDays = 7, nowEpochMs = now)
        assertEquals(1, sevenDayResult.activityRowCount)
        assertTrue(sevenDayResult.csvContent.contains("Recent Doc"))
        assertFalse(sevenDayResult.csvContent.contains("Old Edit"))

        val allResult = ActivityCsvExporter.buildCsv(activities, emptyList(), windowDays = null, nowEpochMs = now)
        assertEquals(2, allResult.activityRowCount)
        assertTrue(allResult.csvContent.contains("Old Edit"))
    }
}
