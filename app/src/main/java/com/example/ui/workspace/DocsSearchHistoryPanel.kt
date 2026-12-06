package com.example.ui.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.DocSearchHistoryEntity
import com.example.data.model.DocSearchHistoryItem
import com.example.ui.haptics.rememberCyberLabHaptics
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal enum class HistoryTypeFilter { ALL, DOCS, QA }

@Composable
internal fun DocsSearchHistoryPanel(
    history: List<DocSearchHistoryItem>,
    filterText: String,
    typeFilter: HistoryTypeFilter,
    onFilterTextChange: (String) -> Unit,
    onTypeFilterChange: (HistoryTypeFilter) -> Unit,
    onRevisit: (DocSearchHistoryItem) -> Unit,
    onDelete: (String) -> Unit,
    onClearAll: () -> Unit,
    onBackToDocs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberCyberLabHaptics()
    val filtered = remember(history, filterText, typeFilter) {
        val needle = filterText.trim().lowercase()
        history.filter { item ->
            val matchesType = when (typeFilter) {
                HistoryTypeFilter.ALL -> true
                HistoryTypeFilter.DOCS -> item.queryType == DocSearchHistoryEntity.QUERY_TYPE_TOPIC_DOCS
                HistoryTypeFilter.QA -> item.queryType == DocSearchHistoryEntity.QUERY_TYPE_FOLLOW_UP_QA
            }
            val matchesText = needle.isEmpty() ||
                item.queryText.lowercase().contains(needle) ||
                item.fileName.lowercase().contains(needle) ||
                item.docBundle?.summary?.lowercase()?.contains(needle) == true ||
                item.followUpAnswer?.lowercase()?.contains(needle) == true
            matchesType && matchesText
        }
    }

    val timeFormatter = remember { SimpleDateFormat("MMM d, h:mm a", Locale.US) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedTextField(
            value = filterText,
            onValueChange = onFilterTextChange,
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            placeholder = { Text("Filter past AI queries...", style = MaterialTheme.typography.bodySmall) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("sidebar_history_filter_input")
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            FilterChip(
                selected = typeFilter == HistoryTypeFilter.ALL,
                onClick = {
                    haptics.select()
                    onTypeFilterChange(HistoryTypeFilter.ALL)
                },
                label = { Text("All") }
            )
            FilterChip(
                selected = typeFilter == HistoryTypeFilter.DOCS,
                onClick = {
                    haptics.select()
                    onTypeFilterChange(HistoryTypeFilter.DOCS)
                },
                label = { Text("Docs") }
            )
            FilterChip(
                selected = typeFilter == HistoryTypeFilter.QA,
                onClick = {
                    haptics.select()
                    onTypeFilterChange(HistoryTypeFilter.QA)
                },
                label = { Text("Q&A") }
            )
            Spacer(Modifier.weight(1f))
            if (history.isNotEmpty()) {
                TextButton(
                    onClick = {
                        haptics.reject()
                        onClearAll()
                    },
                    modifier = Modifier.testTag("sidebar_clear_history_button")
                ) {
                    Text("Clear", color = MaterialTheme.colorScheme.error)
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (filtered.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (history.isEmpty()) {
                                "No saved documentation queries yet"
                            } else {
                                "No matching queries in Room history"
                            },
                            style = MaterialTheme.typography.labelLarge
                        )
                        Text(
                            text = "Every AI documentation lookup or follow-up question is cached locally so you can revisit it anytime, even offline.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(onClick = onBackToDocs) {
                            Text("Back to Docs")
                        }
                    }
                }
            } else {
                filtered.forEach { item ->
                    val isDocs = item.queryType == DocSearchHistoryEntity.QUERY_TYPE_TOPIC_DOCS
                    val badgeLabel = if (isDocs) "DOCS" else "Q&A"
                    val badgeColor = if (isDocs) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.secondary
                    }
                    val previewText = if (isDocs) {
                        item.docBundle?.summary.orEmpty()
                    } else {
                        item.followUpAnswer.orEmpty()
                    }

                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.background
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                                MaterialTheme.shapes.small
                            )
                            .clickable {
                                haptics.select()
                                onRevisit(item)
                            }
                            .testTag("history_item_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = badgeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = badgeColor,
                                    modifier = Modifier
                                        .background(
                                            badgeColor.copy(alpha = 0.14f),
                                            RoundedCornerShape(4.dp)
                                        )
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                                Text(
                                    text = "${item.fileName} • ${item.language}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = {
                                        haptics.reject()
                                        onDelete(item.queryKey)
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("delete_history_item_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = "Delete query from history",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Text(
                                text = item.queryText,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (previewText.isNotBlank()) {
                                Text(
                                    text = previewText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = timeFormatter.format(Date(item.searchedAtEpochMs)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}
