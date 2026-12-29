package com.example.ui.profile

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.export.ActivityCsvExporter
import com.example.data.model.BackgroundSyncWorkState
import com.example.data.model.MusicTrack
import com.example.data.model.OfflineCacheStatus
import com.example.data.model.ProjectActivity
import com.example.data.model.UiState
import com.example.ui.CyberLabViewModel
import com.example.ui.haptics.rememberCyberLabHaptics
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private data class DailyBucket(
    val dayKey: String,
    val shortLabel: String,
    val projectEvents: Int,
    val musicEvents: Int,
    val otherEvents: Int
) {
    val total: Int get() = projectEvents + musicEvents + otherEvents
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ActivityAnalyticsScreen(
    viewModel: CyberLabViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = rememberCyberLabHaptics()
    val activitiesState by viewModel.activitiesState.collectAsStateWithLifecycle()
    val tracksState by viewModel.tracksState.collectAsStateWithLifecycle()
    val cacheStatus by viewModel.cacheStatus.collectAsStateWithLifecycle()
    val hasMoreActivities by viewModel.hasMoreActivities.collectAsStateWithLifecycle()
    val isLoadingMoreActivities by viewModel.isLoadingMoreActivities.collectAsStateWithLifecycle()
    val analyticsSubTab by viewModel.analyticsSubTab.collectAsStateWithLifecycle()
    val capturedErrors by viewModel.capturedErrors.collectAsStateWithLifecycle()
    val triagingEventIds by viewModel.triagingEventIds.collectAsStateWithLifecycle()
    val diagnosticsMessage by viewModel.diagnosticsMessage.collectAsStateWithLifecycle()

    var windowDays by remember { mutableIntStateOf(7) }
    var selectedDayIndex by remember { mutableIntStateOf(-1) }
    var showExportDialog by remember { mutableStateOf(false) }
    var exportAllHistory by remember { mutableStateOf(false) }
    var exportFeedback by remember { mutableStateOf<String?>(null) }

    val activities = (activitiesState as? UiState.Success)?.data ?: emptyList()
    val tracks = (tracksState as? UiState.Success)?.data ?: emptyList()

    val pendingExportResult = remember(activities, tracks, windowDays, exportAllHistory, showExportDialog) {
        val scopeDays = if (exportAllHistory) null else windowDays
        ActivityCsvExporter.buildCsv(
            activities = activities,
            tracks = tracks,
            windowDays = scopeDays
        )
    }

    val createCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val stream = context.contentResolver.openOutputStream(uri)
                    ?: error("Unable to open destination file.")
                ActivityCsvExporter.writeCsvToStream(stream, pendingExportResult.csvContent)
            }.onSuccess {
                exportFeedback = "Saved ${pendingExportResult.totalRows} rows to CSV file."
            }.onFailure { err ->
                exportFeedback = "CSV save failed: ${err.localizedMessage ?: "Unknown error"}"
            }
        }
    }

    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text("Export Activity Logs to CSV") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Choose which records from your Activity Telemetry dashboard to export for external spreadsheet or notebook analysis.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        FilterChip(
                            selected = !exportAllHistory,
                            onClick = {
                                haptics.select()
                                exportAllHistory = false
                            },
                            label = { Text("Last ${windowDays}d") },
                            modifier = Modifier.testTag("export_scope_window_chip")
                        )
                        FilterChip(
                            selected = exportAllHistory,
                            onClick = {
                                haptics.select()
                                exportAllHistory = true
                            },
                            label = { Text("All Cached Logs") },
                            modifier = Modifier.testTag("export_scope_all_chip")
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Ready to export ${pendingExportResult.totalRows} rows",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${pendingExportResult.activityRowCount} activity logs • ${pendingExportResult.trackRowCount} AI music track records",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            haptics.confirm()
                            runCatching {
                                val scopeDays = if (exportAllHistory) null else windowDays
                                val fileName = ActivityCsvExporter.suggestedFileName(scopeDays)
                                val uri = ActivityCsvExporter.exportCsvToCacheFile(
                                    context = context,
                                    csvContent = pendingExportResult.csvContent,
                                    fileName = fileName
                                )
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/csv"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    putExtra(Intent.EXTRA_SUBJECT, "CyberLab Activity Telemetry CSV")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                viewModel.suppressNextBackgroundLock()
                                context.startActivity(Intent.createChooser(shareIntent, "Share Activity CSV"))
                            }.onSuccess {
                                exportFeedback = "Prepared ${pendingExportResult.totalRows} CSV rows for sharing."
                                showExportDialog = false
                            }.onFailure { err ->
                                exportFeedback = "CSV share failed: ${err.localizedMessage ?: "Unknown error"}"
                                showExportDialog = false
                            }
                        },
                        enabled = pendingExportResult.totalRows > 0,
                        modifier = Modifier.testTag("share_csv_confirm_button")
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Share")
                    }
                    Button(
                        onClick = {
                            haptics.confirm()
                            val scopeDays = if (exportAllHistory) null else windowDays
                            val suggested = ActivityCsvExporter.suggestedFileName(scopeDays)
                            showExportDialog = false
                            viewModel.suppressNextBackgroundLock()
                            createCsvLauncher.launch(suggested)
                        },
                        enabled = pendingExportResult.totalRows > 0,
                        modifier = Modifier.testTag("save_csv_confirm_button")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Save CSV")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showExportDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    val buckets = remember(activities, tracks, windowDays) {
        buildDailyBuckets(activities, tracks, windowDays)
    }

    val totalEvents = activities.size + tracks.size
    val totalProjectTasks = activities.count {
        it.actionType == "FILE_EDIT" || it.actionType == "DOC_FETCH" || it.actionType == "WEB_VISIT"
    }
    val totalMusicTasks = maxOf(
        activities.count { it.actionType == "MUSIC_GEN" },
        tracks.size
    )
    val activeDaysCount = buckets.count { it.total > 0 }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 820.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header & Time Window Selector
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.BarChart,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Activity Telemetry",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Daily project creation & AI music generation trends",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalButton(
                    onClick = {
                        haptics.tap()
                        exportAllHistory = false
                        showExportDialog = true
                    },
                    enabled = activities.isNotEmpty() || tracks.isNotEmpty(),
                    modifier = Modifier.testTag("export_dashboard_csv_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = "Export activity logs to CSV",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Export CSV")
                }
            }

            if (exportFeedback != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("csv_export_feedback_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = exportFeedback.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { exportFeedback = null }) {
                            Text("Dismiss")
                        }
                    }
                }
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = analyticsSubTab == 0,
                    onClick = {
                        haptics.select()
                        viewModel.selectAnalyticsSubTab(0)
                    },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    modifier = Modifier.testTag("analytics_subtab_telemetry")
                ) {
                    Text("Telemetry")
                }
                SegmentedButton(
                    selected = analyticsSubTab == 1,
                    onClick = {
                        haptics.select()
                        viewModel.selectAnalyticsSubTab(1)
                    },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    modifier = Modifier.testTag("analytics_subtab_bug_lab")
                ) {
                    Text(
                        if (capturedErrors.isEmpty()) "Bug & Error Lab"
                        else "Bug Lab (${capturedErrors.size})"
                    )
                }
            }

            if (analyticsSubTab == 1) {
                DiagnosticsBugLabPanel(
                    events = capturedErrors,
                    cacheStatus = cacheStatus,
                    triagingEventIds = triagingEventIds,
                    feedbackMessage = diagnosticsMessage,
                    onDismissFeedback = { viewModel.clearDiagnosticsMessage() },
                    onKillServer = {
                        viewModel.stopPlayback()
                        viewModel.setManualOfflineMode(true)
                    },
                    onStartServer = { viewModel.setManualOfflineMode(false) },
                    onSyncNow = { viewModel.syncOfflineCacheNow() },
                    onLogFinding = { title, severity, category, targetPath, detail, reproSteps, runAiTriage ->
                        viewModel.recordManualBugFinding(
                            title = title,
                            severity = severity,
                            category = category,
                            targetPath = targetPath,
                            detail = detail,
                            reproSteps = reproSteps,
                            runAiTriage = runAiTriage
                        )
                    },
                    onRunAiTriage = { event -> viewModel.runAiTriageOnEvent(event) },
                    onRemoveEvent = { eventId -> viewModel.removeCapturedError(eventId) },
                    onClearAll = { viewModel.clearCapturedErrors() },
                    onSuppressNextLock = { viewModel.suppressNextBackgroundLock() }
                )
            } else {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                listOf(7 to "7 Days", 14 to "14 Days", 30 to "30 Days").forEachIndexed { idx, (days, label) ->
                    SegmentedButton(
                        selected = windowDays == days,
                        onClick = {
                            haptics.select()
                            windowDays = days
                            selectedDayIndex = -1
                        },
                        shape = SegmentedButtonDefaults.itemShape(idx, 3),
                        modifier = Modifier.testTag("analytics_window_${days}d")
                    ) {
                        Text(label)
                    }
                }
            }

            OfflineCacheStatusBanner(
                status = cacheStatus,
                onSyncNow = {
                    haptics.tap()
                    viewModel.syncOfflineCacheNow()
                },
                onToggleManualOffline = { enabled ->
                    haptics.tap()
                    viewModel.setManualOfflineMode(enabled)
                }
            )

            if (activitiesState is UiState.Loading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Loading local Room cache...", style = MaterialTheme.typography.bodySmall)
                }
            }

            // KPI Summary Grid
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                KpiTile(
                    label = "Total Activity",
                    value = totalEvents.toString(),
                    accent = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f, fill = true).widthIn(min = 140.dp)
                )
                KpiTile(
                    label = "Project & Docs",
                    value = totalProjectTasks.toString(),
                    accent = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f, fill = true).widthIn(min = 140.dp)
                )
                KpiTile(
                    label = "AI Music Tasks",
                    value = totalMusicTasks.toString(),
                    accent = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.weight(1f, fill = true).widthIn(min = 140.dp)
                )
                KpiTile(
                    label = "Active Days",
                    value = "$activeDaysCount/${windowDays}d",
                    accent = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f, fill = true).widthIn(min = 140.dp)
                )
            }

            // Selected Day Inspector Banner
            val activeBucket = buckets.getOrNull(selectedDayIndex) ?: buckets.lastOrNull()
            if (activeBucket != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), MaterialTheme.shapes.small)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (selectedDayIndex >= 0) "Selected: ${activeBucket.shortLabel}" else "Latest (${activeBucket.shortLabel})",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "${activeBucket.projectEvents} project • ${activeBucket.musicEvents} music • ${activeBucket.otherEvents} auth",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Chart 1: Daily Project Creation & Workspace Activity (Bar Chart)
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f), MaterialTheme.shapes.medium)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Code,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Daily Project & Docs Activity",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Tap any bar to inspect daily activity counts",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    DailyProjectBarChart(
                        buckets = buckets,
                        selectedIndex = selectedDayIndex,
                        onSelectIndex = { idx ->
                            haptics.select()
                            selectedDayIndex = idx
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(185.dp)
                            .testTag("daily_project_bar_chart")
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LegendDot(color = MaterialTheme.colorScheme.primary, label = "Project / Docs")
                        LegendDot(color = MaterialTheme.colorScheme.secondary, label = "Auth / System")
                    }
                }
            }

            // Chart 2: AI Music Generation Frequency (Smooth Area & Line Chart)
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f), MaterialTheme.shapes.medium)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "AI Music Generation Frequency",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Daily soundtracks, jingles & background loops composed",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    MusicFrequencyAreaChart(
                        buckets = buckets,
                        selectedIndex = selectedDayIndex,
                        onSelectIndex = { idx ->
                            haptics.select()
                            selectedDayIndex = idx
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(175.dp)
                            .testTag("music_frequency_area_chart")
                    )
                }
            }

            // Chart 3: Activity Category Distribution
            ActivityMixCard(
                activities = activities,
                tracksCount = tracks.size
            )

            if (hasMoreActivities) {
                OutlinedButton(
                    onClick = {
                        haptics.tap()
                        viewModel.loadMoreActivities()
                    },
                    enabled = !isLoadingMoreActivities,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("load_more_activities_button")
                ) {
                    if (isLoadingMoreActivities) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Loading older activity...")
                    } else {
                        Text("Load Older Activity")
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun DailyProjectBarChart(
    buckets: List<DailyBucket>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    val highlightColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)

    val animProgress by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(durationMillis = 550),
        label = "barChartAnim"
    )

    val maxVal = remember(buckets) {
        (buckets.maxOfOrNull { it.projectEvents + it.otherEvents } ?: 0).coerceAtLeast(4)
    }

    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(buckets) {
                        detectTapGestures { offset ->
                            if (buckets.isNotEmpty() && size.width > 0) {
                                val idx = ((offset.x / size.width) * buckets.size)
                                    .toInt()
                                    .coerceIn(0, buckets.lastIndex)
                                onSelectIndex(idx)
                            }
                        }
                    }
            ) {
                val chartHeight = size.height
                val chartWidth = size.width
                val gridLines = 4
                for (i in 0..gridLines) {
                    val y = chartHeight * (i.toFloat() / gridLines)
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, y),
                        end = Offset(chartWidth, y),
                        strokeWidth = 1.dp.toPx()
                    )
                }

                if (buckets.isEmpty()) return@Canvas
                val slotWidth = chartWidth / buckets.size
                val barWidth = (slotWidth * 0.56f).coerceIn(4.dp.toPx(), 28.dp.toPx())

                buckets.forEachIndexed { index, bucket ->
                    val left = index * slotWidth + (slotWidth - barWidth) / 2f
                    if (index == selectedIndex) {
                        drawRoundRect(
                            color = highlightColor,
                            topLeft = Offset(index * slotWidth, 0f),
                            size = Size(slotWidth, chartHeight),
                            cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                        )
                    }

                    val projectHeight = (bucket.projectEvents.toFloat() / maxVal) * chartHeight * animProgress
                    val otherHeight = (bucket.otherEvents.toFloat() / maxVal) * chartHeight * animProgress

                    if (otherHeight > 0f) {
                        drawRoundRect(
                            color = secondaryColor,
                            topLeft = Offset(left, chartHeight - otherHeight),
                            size = Size(barWidth, otherHeight),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                    }

                    if (projectHeight > 0f) {
                        val bottomY = chartHeight - otherHeight
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                listOf(primaryColor, primaryColor.copy(alpha = 0.65f))
                            ),
                            topLeft = Offset(left, (bottomY - projectHeight).coerceAtLeast(0f)),
                            size = Size(barWidth, projectHeight),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val step = when {
                buckets.size <= 7 -> 1
                buckets.size <= 14 -> 2
                else -> 5
            }
            buckets.forEachIndexed { idx, bucket ->
                if (idx % step == 0 || idx == buckets.lastIndex) {
                    Text(
                        text = bucket.shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (idx == selectedIndex) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun MusicFrequencyAreaChart(
    buckets: List<DailyBucket>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val lineColor = MaterialTheme.colorScheme.tertiary
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    val surfaceColor = MaterialTheme.colorScheme.surface

    val animProgress by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(durationMillis = 600),
        label = "areaChartAnim"
    )

    val maxMusic = remember(buckets) {
        (buckets.maxOfOrNull { it.musicEvents } ?: 0).coerceAtLeast(3)
    }

    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(buckets) {
                        detectTapGestures { offset ->
                            if (buckets.isNotEmpty() && size.width > 0) {
                                val idx = ((offset.x / size.width) * buckets.size)
                                    .toInt()
                                    .coerceIn(0, buckets.lastIndex)
                                onSelectIndex(idx)
                            }
                        }
                    }
            ) {
                val w = size.width
                val h = size.height
                val topPad = 12.dp.toPx()
                val usableH = (h - topPad).coerceAtLeast(1f)

                for (i in 0..3) {
                    val y = topPad + usableH * (i.toFloat() / 3f)
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1.dp.toPx()
                    )
                }

                if (buckets.isEmpty()) return@Canvas
                val stepX = if (buckets.size > 1) w / (buckets.size - 1) else w

                val points = buckets.mapIndexed { i, b ->
                    val x = if (buckets.size > 1) i * stepX else w / 2f
                    val ratio = (b.musicEvents.toFloat() / maxMusic) * animProgress
                    val y = h - (ratio * usableH)
                    Offset(x, y)
                }

                val linePath = Path().apply {
                    points.forEachIndexed { idx, pt ->
                        if (idx == 0) {
                            moveTo(pt.x, pt.y)
                        } else {
                            val prev = points[idx - 1]
                            val midX = (prev.x + pt.x) / 2f
                            cubicTo(midX, prev.y, midX, pt.y, pt.x, pt.y)
                        }
                    }
                }

                val areaPath = Path().apply {
                    addPath(linePath)
                    lineTo(points.last().x, h)
                    lineTo(points.first().x, h)
                    close()
                }

                drawPath(
                    path = areaPath,
                    brush = Brush.verticalGradient(
                        listOf(lineColor.copy(alpha = 0.35f), Color.Transparent)
                    )
                )

                drawPath(
                    path = linePath,
                    color = lineColor,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                )

                points.forEachIndexed { idx, pt ->
                    val radius = if (idx == selectedIndex) 6.dp.toPx() else 3.5.dp.toPx()
                    drawCircle(
                        color = lineColor,
                        radius = radius,
                        center = pt
                    )
                    drawCircle(
                        color = surfaceColor,
                        radius = radius * 0.45f,
                        center = pt
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val step = when {
                buckets.size <= 7 -> 1
                buckets.size <= 14 -> 2
                else -> 5
            }
            buckets.forEachIndexed { idx, bucket ->
                if (idx % step == 0 || idx == buckets.lastIndex) {
                    Text(
                        text = bucket.shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (idx == selectedIndex) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ActivityMixCard(
    activities: List<ProjectActivity>,
    tracksCount: Int
) {
    val fileEdits = activities.count { it.actionType == "FILE_EDIT" }
    val docFetches = activities.count { it.actionType == "DOC_FETCH" }
    val musicGens = maxOf(activities.count { it.actionType == "MUSIC_GEN" }, tracksCount)
    val authEvents = activities.count { it.actionType == "AUTH_EVENT" }
    val webVisits = activities.count { it.actionType == "WEB_VISIT" }

    val items = listOf(
        Triple("Docs AI Fetches", docFetches, MaterialTheme.colorScheme.primary),
        Triple("File & Studio Edits", fileEdits, MaterialTheme.colorScheme.secondary),
        Triple("AI Music Generations", musicGens, MaterialTheme.colorScheme.tertiary),
        Triple("JWT & Auth Events", authEvents, Color(0xFFA78BFA)),
        Triple("CyberLab Web Visits", webVisits, Color(0xFF38BDF8))
    )
    val total = items.sumOf { it.second }.coerceAtLeast(1)

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f), MaterialTheme.shapes.medium)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Timeline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Workspace Activity Mix",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            // Segmented distribution bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(12.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items.filter { it.second > 0 }.forEach { (_, count, color) ->
                    Box(
                        modifier = Modifier
                            .weight(count.toFloat())
                            .height(12.dp)
                            .background(color)
                    )
                }
            }

            items.forEach { (label, count, color) ->
                val pct = ((count.toFloat() / total.toFloat()) * 100f).roundToInt()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    LegendDot(color = color, label = label)
                    Text(
                        text = "$count (${if (items.sumOf { it.second } == 0) 0 else pct}%)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun KpiTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.border(
            1.dp,
            accent.copy(alpha = 0.35f),
            MaterialTheme.shapes.medium
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = accent
            )
        }
    }
}

@Composable
private fun OfflineCacheStatusBanner(
    status: OfflineCacheStatus,
    onSyncNow: () -> Unit,
    onToggleManualOffline: (Boolean) -> Unit
) {
    val accent = if (status.isOnline) {
        MaterialTheme.colorScheme.secondary
    } else {
        MaterialTheme.colorScheme.tertiary
    }
    val timeText = remember(status.lastCloudSyncEpochMs) {
        status.lastCloudSyncEpochMs?.let { epoch ->
            SimpleDateFormat("h:mm a", Locale.US).format(Date(epoch))
        }
    }

    Surface(
        color = accent.copy(alpha = 0.10f),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, accent.copy(alpha = 0.45f), MaterialTheme.shapes.small)
            .testTag("offline_cache_status_banner")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (status.isOnline) Icons.Default.CloudDone else Icons.Default.CloudOff,
                    contentDescription = if (status.isOnline) "Online and Room cached" else "Offline Room cache active",
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    val headline = when {
                        status.manualOfflineMode ->
                            "Manual Offline Mode • Cloud sync paused"
                        status.workState == BackgroundSyncWorkState.RUNNING || status.isSyncing ->
                            "WorkManager Syncing Room Logs..."
                        !status.isOnline && status.pendingSyncCount > 0 ->
                            "Offline • ${status.pendingSyncCount} pending (WorkManager queued)"
                        !status.isOnline ->
                            "Offline Mode • Serving from Room DB"
                        status.pendingSyncCount > 0 && status.workState == BackgroundSyncWorkState.RETRYING ->
                            "WorkManager Retrying • ${status.pendingSyncCount} pending sync"
                        status.pendingSyncCount > 0 ->
                            "Room Cache Active • ${status.pendingSyncCount} pending sync"
                        status.workState == BackgroundSyncWorkState.SUCCEEDED && status.lastBackgroundSyncCount > 0 ->
                            "WorkManager Synced ${status.lastBackgroundSyncCount} logs${timeText?.let { " • $it" } ?: ""}"
                        else ->
                            "Room Cache Synced${timeText?.let { " • $it" } ?: ""}"
                    }
                    val subline = buildString {
                        append("${status.cachedActivitiesCount} logs • ${status.cachedTracksCount} tracks • ${status.cachedAiContentCount} AI cached")
                        if (!status.manualOfflineMode) {
                            when (status.workState) {
                                BackgroundSyncWorkState.QUEUED_FOR_NETWORK ->
                                    append(" • Auto-syncs when online")
                                BackgroundSyncWorkState.RETRYING ->
                                    append(" • WorkManager backoff retry active")
                                BackgroundSyncWorkState.FAILED ->
                                    append(" • Tap sync to retry WorkManager")
                                else -> Unit
                            }
                        }
                    }
                    Text(
                        text = headline,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = accent
                    )
                    Text(
                        text = subline,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (status.isSyncing || status.workState == BackgroundSyncWorkState.RUNNING) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = accent
                    )
                } else {
                    IconButton(
                        onClick = onSyncNow,
                        enabled = !status.manualOfflineMode,
                        modifier = Modifier.testTag("sync_offline_cache_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Sync,
                            contentDescription = if (status.manualOfflineMode) {
                                "Sync paused in manual offline mode"
                            } else if (status.isOnline) {
                                "Sync Room cache with Firestore"
                            } else {
                                "Queue WorkManager background sync for when online"
                            },
                            tint = if (status.manualOfflineMode) MaterialTheme.colorScheme.onSurfaceVariant else accent
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Manual Offline Mode",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Switch(
                    checked = status.manualOfflineMode,
                    onCheckedChange = onToggleManualOffline,
                    modifier = Modifier.testTag("dashboard_offline_mode_toggle")
                )
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

private fun buildDailyBuckets(
    activities: List<ProjectActivity>,
    tracks: List<MusicTrack>,
    days: Int
): List<DailyBucket> {
    val keyFormatter = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    val labelFormatter = SimpleDateFormat("M/d", Locale.US)

    val cal = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_YEAR, -(days - 1))
    }

    val orderedDays = mutableListOf<Pair<String, String>>()
    repeat(days) {
        val date = cal.time
        orderedDays.add(keyFormatter.format(date) to labelFormatter.format(date))
        cal.add(Calendar.DAY_OF_YEAR, 1)
    }

    val projectCounts = mutableMapOf<String, Int>()
    val musicCounts = mutableMapOf<String, Int>()
    val otherCounts = mutableMapOf<String, Int>()

    activities.forEach { act ->
        val date = act.createdAt?.toDate() ?: Date()
        val key = keyFormatter.format(date)
        when (act.actionType) {
            "FILE_EDIT", "DOC_FETCH", "WEB_VISIT" -> {
                projectCounts[key] = (projectCounts[key] ?: 0) + 1
            }
            "MUSIC_GEN" -> {
                musicCounts[key] = (musicCounts[key] ?: 0) + 1
            }
            else -> {
                otherCounts[key] = (otherCounts[key] ?: 0) + 1
            }
        }
    }

    // Ensure saved tracks without matching MUSIC_GEN log still reflect in music frequency
    val tracksByDay = mutableMapOf<String, Int>()
    tracks.forEach { track ->
        val date = track.createdAt?.toDate() ?: Date()
        val key = keyFormatter.format(date)
        tracksByDay[key] = (tracksByDay[key] ?: 0) + 1
    }
    tracksByDay.forEach { (key, count) ->
        if ((musicCounts[key] ?: 0) < count) {
            musicCounts[key] = count
        }
    }

    return orderedDays.map { (key, label) ->
        DailyBucket(
            dayKey = key,
            shortLabel = label,
            projectEvents = projectCounts[key] ?: 0,
            musicEvents = musicCounts[key] ?: 0,
            otherEvents = otherCounts[key] ?: 0
        )
    }
}
