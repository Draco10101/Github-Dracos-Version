package com.example.ui.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.ContextualDocBundle
import com.example.data.model.DocSearchHistoryItem
import com.example.data.model.UiState
import com.example.ui.haptics.rememberCyberLabHaptics
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ContextualDocsSidebar(
    activeLabel: String,
    docsState: UiState<ContextualDocBundle>,
    followUpAnswer: UiState<String>?,
    searchHistory: List<DocSearchHistoryItem>,
    isOnline: Boolean = true,
    onRefreshDocs: () -> Unit,
    onSearchTopic: (String) -> Unit,
    onRevisitHistoryItem: (DocSearchHistoryItem) -> Unit,
    onDeleteHistoryItem: (String) -> Unit,
    onClearHistory: () -> Unit,
    onInsertSnippet: (String) -> Unit,
    onAskFollowUp: (String) -> Unit,
    onCloseDrawer: (() -> Unit)? = null,
    showHistoryExternal: Boolean? = null,
    onShowHistoryChange: ((Boolean) -> Unit)? = null,
    onVoiceMicClick: (() -> Unit)? = null,
    showCodeSnippetActions: Boolean = true,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    val haptics = rememberCyberLabHaptics()
    var copiedFeedback by remember { mutableStateOf(false) }
    var followUpInput by remember { mutableStateOf("") }
    var topicSearchInput by remember { mutableStateOf("") }
    var internalShowHistory by remember { mutableStateOf(false) }
    val showHistory = showHistoryExternal ?: internalShowHistory
    val setShowHistory: (Boolean) -> Unit = { visible ->
        internalShowHistory = visible
        onShowHistoryChange?.invoke(visible)
    }
    var historyFilterText by remember { mutableStateOf("") }
    var historyTypeFilter by remember { mutableStateOf(HistoryTypeFilter.ALL) }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
            .fillMaxHeight()
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (showHistory) "Query History" else "Contextual Docs AI",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (showHistory) "${searchHistory.size} saved in Room DB" else activeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (onVoiceMicClick != null) {
                    IconButton(
                        onClick = {
                            haptics.tap()
                            onVoiceMicClick()
                        },
                        modifier = Modifier.testTag("sidebar_voice_mic_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Mic,
                            contentDescription = "Navigate sidebar with voice command",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                IconButton(
                    onClick = {
                        haptics.select()
                        setShowHistory(!showHistory)
                    },
                    modifier = Modifier.testTag("sidebar_history_toggle_button")
                ) {
                    if (searchHistory.isNotEmpty() && !showHistory) {
                        BadgedBox(
                            badge = {
                                Badge {
                                    Text(searchHistory.size.coerceAtMost(99).toString())
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.History,
                                contentDescription = "Toggle AI docs search history",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    } else {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = "Toggle AI docs search history",
                            tint = if (showHistory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                IconButton(
                    onClick = {
                        haptics.tap()
                        setShowHistory(false)
                        onRefreshDocs()
                    },
                    modifier = Modifier.testTag("sidebar_refresh_docs_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh contextual docs"
                    )
                }
                if (onCloseDrawer != null) {
                    IconButton(
                        onClick = onCloseDrawer,
                        modifier = Modifier.testTag("sidebar_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close docs sidebar"
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            Spacer(Modifier.height(10.dp))

            if (showHistory) {
                DocsSearchHistoryPanel(
                    history = searchHistory,
                    filterText = historyFilterText,
                    typeFilter = historyTypeFilter,
                    onFilterTextChange = { historyFilterText = it },
                    onTypeFilterChange = { historyTypeFilter = it },
                    onRevisit = { item ->
                        onRevisitHistoryItem(item)
                        setShowHistory(false)
                    },
                    onDelete = onDeleteHistoryItem,
                    onClearAll = onClearHistory,
                    onBackToDocs = { setShowHistory(false) },
                    modifier = Modifier.weight(1f)
                )
            } else {
                // Quick topic search input so any AI docs query can be searched and saved to Room history
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = topicSearchInput,
                        onValueChange = { topicSearchInput = it },
                        placeholder = {
                            Text(
                                "Search docs or API topic...",
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                if (topicSearchInput.isNotBlank()) {
                                    haptics.confirm()
                                    onSearchTopic(topicSearchInput)
                                    topicSearchInput = ""
                                }
                            }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sidebar_topic_search_input")
                    )
                    IconButton(
                        onClick = {
                            if (topicSearchInput.isNotBlank()) {
                                haptics.confirm()
                                onSearchTopic(topicSearchInput)
                                topicSearchInput = ""
                            }
                        },
                        modifier = Modifier.testTag("sidebar_topic_search_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search AI documentation",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (searchHistory.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.History,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Recent Queries",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        haptics.select()
                                        setShowHistory(true)
                                    },
                                    modifier = Modifier.testTag("sidebar_view_all_history_button")
                                ) {
                                    Text("View all (${searchHistory.size})", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                searchHistory.take(6).forEach { item ->
                                    AssistChip(
                                        onClick = {
                                            haptics.select()
                                            onRevisitHistoryItem(item)
                                        },
                                        label = {
                                            Text(
                                                text = item.queryText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        },
                                        modifier = Modifier.testTag("recent_history_chip")
                                    )
                                }
                            }
                        }
                    }

                    when (docsState) {
                        is UiState.Loading -> {
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Text(
                                        text = "Fetching contextual docs & examples for $activeLabel...",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }

                        is UiState.Error -> {
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = docsState.message,
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Button(
                                        onClick = onRefreshDocs,
                                        modifier = Modifier.testTag("sidebar_retry_button")
                                    ) {
                                        Text("Retry Fetch")
                                    }
                                }
                            }
                        }

                        is UiState.Success -> {
                            val bundle = docsState.data
                            if (!isOnline || bundle.isFromCache) {
                                val badgeAccent = if (!isOnline) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.secondary
                                }
                                val cachedAtLabel = remember(bundle.cachedAtEpochMs) {
                                    bundle.cachedAtEpochMs?.let {
                                        SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(it))
                                    }
                                }
                                Surface(
                                    color = badgeAccent.copy(alpha = 0.12f),
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(
                                            1.dp,
                                            badgeAccent.copy(alpha = 0.4f),
                                            MaterialTheme.shapes.small
                                        )
                                        .testTag("sidebar_offline_cache_banner")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (!isOnline) Icons.Default.CloudOff else Icons.Default.Storage,
                                            contentDescription = null,
                                            tint = badgeAccent,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = if (!isOnline) {
                                                "Offline • Room cache${cachedAtLabel?.let { " ($it)" } ?: ""}"
                                            } else {
                                                "Room cache${cachedAtLabel?.let { " • $it" } ?: ""}"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = badgeAccent,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (isOnline) {
                                            TextButton(
                                                onClick = onRefreshDocs,
                                                modifier = Modifier.testTag("sidebar_fetch_fresh_button")
                                            ) {
                                                Text("Refresh", style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }
                            }
                            Text(
                                text = bundle.summary,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            if (bundle.keyConcepts.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    bundle.keyConcepts.forEach { concept ->
                                        AssistChip(
                                            onClick = {
                                                haptics.select()
                                                onAskFollowUp("Explain $concept in detail")
                                            },
                                            label = {
                                                Text(
                                                    text = concept,
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                            }
                                        )
                                    }
                                }
                            }

                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.background
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(
                                        1.dp,
                                        MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                                        MaterialTheme.shapes.small
                                    )
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = bundle.snippetTitle,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(
                                            onClick = {
                                                haptics.confirm()
                                                clipboard.setText(AnnotatedString(bundle.codeExample))
                                                copiedFeedback = true
                                            },
                                            modifier = Modifier.testTag("copy_doc_snippet_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.ContentCopy,
                                                contentDescription = "Copy code example",
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    if (copiedFeedback) {
                                        Text(
                                            text = "Copied to clipboard",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState())
                                            .background(
                                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                                MaterialTheme.shapes.small
                                            )
                                            .padding(10.dp)
                                    ) {
                                        Text(
                                            text = bundle.codeExample,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    if (showCodeSnippetActions) {
                                        Spacer(Modifier.height(8.dp))
                                        FilledTonalButton(
                                            onClick = {
                                                haptics.confirm()
                                                onInsertSnippet(bundle.codeExample)
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("insert_doc_snippet_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Add,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text("Insert into Active File")
                                        }
                                    }
                                }
                            }

                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Security,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = bundle.securityTip,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    }

                    // Follow-up streaming answer card
                    when (followUpAnswer) {
                        is UiState.Loading -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Text("Thinking...", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        is UiState.Success -> {
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = "AI Answer",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = followUpAnswer.data,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                        is UiState.Error -> {
                            Text(
                                text = followUpAnswer.message,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        null -> Unit
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = followUpInput,
                    onValueChange = { followUpInput = it },
                    placeholder = { Text("Ask about this file...", style = MaterialTheme.typography.bodySmall) },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sidebar_question_input")
                )
                IconButton(
                    onClick = {
                        if (followUpInput.isNotBlank()) {
                            haptics.confirm()
                            onAskFollowUp(followUpInput)
                            followUpInput = ""
                            setShowHistory(false)
                        }
                    },
                    modifier = Modifier.testTag("sidebar_send_question_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Ask contextual question",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}
