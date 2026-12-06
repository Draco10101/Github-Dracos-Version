package com.example.data.export

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.data.model.MusicTrack
import com.example.data.model.ProjectActivity
import java.io.File
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class CsvExportResult(
    val csvContent: String,
    val activityRowCount: Int,
    val trackRowCount: Int
) {
    val totalRows: Int get() = activityRowCount + trackRowCount
}

object ActivityCsvExporter {

    private const val CSV_HEADER =
        "record_type,id,timestamp_utc,local_date,action_or_category,title,topic_or_mood,detail_or_prompt,bpm,key_signature,instrument_preset"

    fun buildCsv(
        activities: List<ProjectActivity>,
        tracks: List<MusicTrack>,
        windowDays: Int?,
        nowEpochMs: Long = System.currentTimeMillis()
    ): CsvExportResult {
        val cutoffEpochMs = windowDays?.let { days ->
            val cal = Calendar.getInstance().apply {
                timeInMillis = nowEpochMs
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                add(Calendar.DAY_OF_YEAR, -(days - 1))
            }
            cal.timeInMillis
        }

        val filteredActivities = activities
            .filter { act ->
                val ts = act.createdAt?.toDate()?.time ?: nowEpochMs
                cutoffEpochMs == null || ts >= cutoffEpochMs
            }
            .sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }

        val filteredTracks = tracks
            .filter { track ->
                val ts = track.createdAt?.toDate()?.time ?: nowEpochMs
                cutoffEpochMs == null || ts >= cutoffEpochMs
            }
            .sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }

        val utcFormatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val localDateFormatter = SimpleDateFormat("yyyy-MM-dd", Locale.US)

        val sb = StringBuilder()
        sb.appendLine(CSV_HEADER)

        filteredActivities.forEach { act ->
            val date = act.createdAt?.toDate() ?: Date(nowEpochMs)
            sb.appendLine(
                listOf(
                    "ACTIVITY_LOG",
                    act.id,
                    utcFormatter.format(date),
                    localDateFormatter.format(date),
                    act.actionType,
                    act.title,
                    act.topic,
                    act.detail,
                    "",
                    "",
                    ""
                ).joinToString(",") { escapeCsv(it) }
            )
        }

        filteredTracks.forEach { track ->
            val date = track.createdAt?.toDate() ?: Date(nowEpochMs)
            sb.appendLine(
                listOf(
                    "MUSIC_TRACK",
                    track.id,
                    utcFormatter.format(date),
                    localDateFormatter.format(date),
                    track.category,
                    track.title,
                    track.mood,
                    track.prompt,
                    track.bpm.toString(),
                    track.keySignature,
                    track.instrumentPreset
                ).joinToString(",") { escapeCsv(it) }
            )
        }

        return CsvExportResult(
            csvContent = sb.toString(),
            activityRowCount = filteredActivities.size,
            trackRowCount = filteredTracks.size
        )
    }

    fun writeCsvToStream(outputStream: OutputStream, csvContent: String) {
        outputStream.use { stream ->
            stream.write(csvContent.toByteArray(StandardCharsets.UTF_8))
            stream.flush()
        }
    }

    fun exportCsvToCacheFile(
        context: Context,
        csvContent: String,
        fileName: String
    ): Uri {
        val exportDir = File(context.cacheDir, "csv_exports").apply { mkdirs() }
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._\\-]"), "_")
            .ifBlank { "cyberlab_activity_logs.csv" }
        val outFile = File(exportDir, safeName)
        outFile.writeText(csvContent, StandardCharsets.UTF_8)
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            outFile
        )
    }

    fun suggestedFileName(windowDays: Int?): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val scope = windowDays?.let { "${it}d" } ?: "all"
        return "cyberlab_activity_${scope}_$stamp.csv"
    }

    internal fun escapeCsv(raw: String): String {
        val needsQuotes = raw.contains(',') ||
            raw.contains('"') ||
            raw.contains('\n') ||
            raw.contains('\r')
        if (!needsQuotes) return raw
        val escaped = raw.replace("\"", "\"\"")
        return "\"$escaped\""
    }
}
