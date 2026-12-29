package com.example.ui.profile

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.diagnostics.AppErrorRecorder
import com.example.data.diagnostics.CapturedErrorEvent
import com.example.data.diagnostics.ErrorSeverity
import com.example.data.model.OfflineCacheStatus
import com.example.ui.haptics.rememberCyberLabHaptics
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiagnosticsBugLabPanel(
    events: List<CapturedErrorEvent>,
    cacheStatus: OfflineCacheStatus,
    triagingEventIds: Set<String>,
    feedbackMessage: String?,
    onDismissFeedback: () -> Unit,
    onKillServer: () -> Unit,
    onStartServer: () -> Unit,
    onSyncNow: () -> Unit,
    onLogFinding: (
        title: String,
        severity: ErrorSeverity,
        category: String,
        targetPath: String,
        detail: String,
        reproSteps: String,
        runAiTriage: Boolean
    ) -> Unit,
    onRunAiTriage: (CapturedErrorEvent) -> Unit,
    onRemoveEvent: (String) -> Unit,
    onClearAll: () -> Unit,
    onSuppressNextLock: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = rememberCyberLabHaptics()

    var title by remember { mutableStateOf("") }
    var targetPath by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf("") }
    var reproSteps by remember { mutableStateOf("") }
    var selectedSeverity by remember { mutableStateOf(ErrorSeverity.MEDIUM) }
    var selectedCategory by remember { mutableStateOf("Auth/Security") }
    var showExportDialog by remember { mutableStateOf(false) }
    var exportAsJson by remember { mutableStateOf(false) }
    var exportStatus by remember { mutableStateOf<String?>(null) }

    val reportContent = remember(events, cacheStatus, exportAsJson, showExportDialog) {
        if (exportAsJson) {
            AppErrorRecorder.buildJsonReport(
                events = events,
                firmwareSummary = cacheStatus.currentDeviceFirmwareSummary,
                serverOnline = cacheStatus.isOnline,
                pendingSyncCount = cacheStatus.pendingSyncCount
            )
        } else {
            AppErrorRecorder.buildMarkdownReport(
                events = events,
                firmwareSummary = cacheStatus.currentDeviceFirmwareSummary,
                serverOnline = cacheStatus.isOnline,
                pendingSyncCount = cacheStatus.pendingSyncCount
            )
        }
    }

    val saveReportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val stream = context.contentResolver.openOutputStream(uri)
                    ?: error("Unable to open output destination.")
                AppErrorRecorder.writeReportToStream(stream, reportContent)
            }.onSuccess {
                exportStatus = "Saved ${events.size} diagnostic records."
            }.onFailure { err ->
                exportStatus = "Save failed: ${err.localizedMessage ?: "Unknown error"}"
            }
        }
    }

    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text("Export Diagnostic & Bug Report") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Sensitive tokens, API keys, and passwords are automatically redacted before export.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !exportAsJson,
                            onClick = {
                                haptics.select()
                                exportAsJson = false
                            },
                            label = { Text("Markdown (.md)") },
                            modifier = Modifier.testTag("bug_export_md_chip")
                        )
                        FilterChip(
                            selected = exportAsJson,
                            onClick = {
                                haptics.select()
                                exportAsJson = true
                            },
                            label = { Text("JSON (.json)") },
                            modifier = Modifier.testTag("bug_export_json_chip")
                        )
                    }
                    Text(
                        text = "Records included: ${events.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            haptics.confirm()
                            runCatching {
                                val fileName = AppErrorRecorder.suggestedFileName(exportAsJson)
                                val uri = AppErrorRecorder.exportReportToCacheFile(
                                    context = context,
                                    content = reportContent,
                                    fileName = fileName
                                )
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = if (exportAsJson) "application/json" else "text/markdown"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    putExtra(Intent.EXTRA_SUBJECT, "CyberLab Bug & Error Report")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                onSuppressNextLock()
                                context.startActivity(Intent.createChooser(shareIntent, "Share Bug Report"))
                            }.onSuccess {
                                exportStatus = "Report prepared for sharing."
                                showExportDialog = false
                            }.onFailure { err ->
                                exportStatus = "Share failed: ${err.localizedMessage ?: "Unknown error"}"
                                showExportDialog = false
                            }
                        },
                        modifier = Modifier.testTag("bug_report_share_button")
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Share")
                    }
                    Button(
                        onClick = {
                            haptics.confirm()
                            val fileName = AppErrorRecorder.suggestedFileName(exportAsJson)
                            showExportDialog = false
                            onSuppressNextLock()
                            saveReportLauncher.launch(fileName)
                        },
                        modifier = Modifier.testTag("bug_report_save_button")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Save")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showExportDialog = false }) { Text("Cancel") }
            }
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Server Runtime Control Strip (linked to "kill server" / "start server" voice commands)
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    1.dp,
                    if (cacheStatus.isOnline) MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
                    else MaterialTheme.colorScheme.error.copy(alpha = 0.6f),
                    MaterialTheme.shapes.medium
                )
                .testTag("server_runtime_control_card")
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (cacheStatus.isOnline) "Server Status: ONLINE" else "Server Status: STOPPED",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (cacheStatus.isOnline) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                        )
                        Text(
                            text = "Pending queue: ${cacheStatus.pendingSyncCount} • Captured events: ${events.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (cacheStatus.isOnline) {
                        Button(
                            onClick = {
                                haptics.reject()
                                onKillServer()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("kill_server_button")
                        ) {
                            Icon(Icons.Default.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Kill Server")
                        }
                    } else {
                        Button(
                            onClick = {
                                haptics.confirm()
                                onStartServer()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("start_server_button")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Start Server")
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            haptics.tap()
                            onSyncNow()
                        },
                        enabled = cacheStatus.isOnline,
                        modifier = Modifier.testTag("diagnostics_sync_now_button")
                    ) {
                        Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Sync")
                    }
                }
                Text(
                    text = "Voice tips: say \"Move right\", \"Move left\", \"Kill server\", \"Start server\", or \"Server status\".",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        val bannerText = feedbackMessage ?: exportStatus
        if (!bannerText.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = bannerText,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            onDismissFeedback()
                            exportStatus = null
                        }
                    ) { Text("Dismiss") }
                }
            }
        }

        // New Research / Bug Finding Composer
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), MaterialTheme.shapes.medium)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.BugReport,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Log Research Finding / Bug Report",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title / Issue summary") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("bug_finding_title_input")
                )
                OutlinedTextField(
                    value = targetPath,
                    onValueChange = { targetPath = it },
                    label = { Text("Component, endpoint, or file path") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("bug_finding_target_input")
                )

                Text(
                    text = "Severity",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    ErrorSeverity.entries.forEach { sev ->
                        FilterChip(
                            selected = selectedSeverity == sev,
                            onClick = {
                                haptics.select()
                                selectedSeverity = sev
                            },
                            label = { Text(sev.label) },
                            modifier = Modifier.testTag("bug_severity_${sev.name.lowercase(Locale.US)}")
                        )
                    }
                }

                Text(
                    text = "Category",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    listOf("Auth/Security", "Firestore/Sync", "UI/Logic", "Network/TLS", "Performance").forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = {
                                haptics.select()
                                selectedCategory = cat
                            },
                            label = { Text(cat) }
                        )
                    }
                }

                OutlinedTextField(
                    value = detail,
                    onValueChange = { detail = it },
                    label = { Text("Observed behavior / error output") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("bug_finding_detail_input")
                )
                OutlinedTextField(
                    value = reproSteps,
                    onValueChange = { reproSteps = it },
                    label = { Text("Reproduction steps (optional)") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = {
                            haptics.confirm()
                            onLogFinding(title, selectedSeverity, selectedCategory, targetPath, detail, reproSteps, false)
                            title = ""
                            targetPath = ""
                            detail = ""
                            reproSteps = ""
                        },
                        enabled = title.isNotBlank() || detail.isNotBlank(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("log_bug_finding_button")
                    ) {
                        Text("Log Finding")
                    }
                    Button(
                        onClick = {
                            haptics.confirm()
                            onLogFinding(title, selectedSeverity, selectedCategory, targetPath, detail, reproSteps, true)
                            title = ""
                            targetPath = ""
                            detail = ""
                            reproSteps = ""
                        },
                        enabled = title.isNotBlank() || detail.isNotBlank(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("log_and_triage_bug_button")
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Log + AI Triage")
                    }
                }
            }
        }

        // Captured Runtime Errors & Research Feed
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "Captured Errors & Findings (${events.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            FilledTonalButton(
                onClick = {
                    haptics.tap()
                    showExportDialog = true
                },
                modifier = Modifier.testTag("open_bug_export_button")
            ) {
                Icon(Icons.Default.Download, contentDescription = "Export bug report", modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Export")
            }
            if (events.isNotEmpty()) {
                IconButton(
                    onClick = {
                        haptics.reject()
                        onClearAll()
                    },
                    modifier = Modifier.testTag("clear_captured_errors_button")
                ) {
                    Icon(
                        Icons.Default.DeleteSweep,
                        contentDescription = "Clear all captured errors",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        if (events.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "No runtime errors captured yet. Firestore errors and AI issues will appear here automatically, or log a manual research finding above.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
            events.forEach { ev ->
                val isTriaging = ev.id in triagingEventIds
                val badgeColor = when (ev.severity) {
                    ErrorSeverity.CRITICAL, ErrorSeverity.HIGH -> MaterialTheme.colorScheme.error
                    ErrorSeverity.MEDIUM -> MaterialTheme.colorScheme.tertiary
                    ErrorSeverity.LOW, ErrorSeverity.INFO -> MaterialTheme.colorScheme.secondary
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), MaterialTheme.shapes.medium)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Surface(
                                color = badgeColor.copy(alpha = 0.16f),
                                shape = MaterialTheme.shapes.extraSmall
                            ) {
                                Text(
                                    text = ev.severity.label.uppercase(Locale.US),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = badgeColor,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Text(
                                text = "${ev.source.label} • ${timeFmt.format(Date(ev.timestampMs))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    haptics.tap()
                                    onRemoveEvent(ev.id)
                                }
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Remove finding",
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Text(
                            text = ev.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (ev.targetPath.isNotBlank()) {
                            Text(
                                text = ev.targetPath,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (ev.detail.isNotBlank()) {
                            Text(
                                text = ev.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        ev.aiTriage?.let { triage ->
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "AI Triage (${triage.severity})",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "Root Cause: ${triage.likelyRootCause}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Text(
                                        text = "Impact: ${triage.impactSummary}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (triage.remediationSteps.isNotEmpty()) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = "Fixes:",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        triage.remediationSteps.forEach { step ->
                                            Text(
                                                text = "• $step",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (ev.aiTriage == null) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        haptics.tap()
                                        onRunAiTriage(ev)
                                    },
                                    enabled = !isTriaging,
                                    modifier = Modifier.testTag("triage_event_${ev.id}")
                                ) {
                                    if (isTriaging) {
                                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Analyzing...")
                                    } else {
                                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("AI Triage")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
