package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.ConversionHistoryEntry
import com.example.model.HistoryAction
import com.example.model.UiState
import com.example.ui.theme.AmberConfidence
import com.example.ui.theme.EmeraldVerified
import com.example.ui.theme.SapphirePrimary
import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun HistoryScreen(
    historyState: UiState<List<ConversionHistoryEntry>>,
    onOpenJob: (String) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf<HistoryAction?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("ابحث باسم المستند أو صيغة التصدير...") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("history_search_input")
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = selectedFilter == null,
                onClick = { selectedFilter = null },
                label = { Text("الكل") }
            )
            FilterChip(
                selected = selectedFilter == HistoryAction.CONVERTED,
                onClick = { selectedFilter = HistoryAction.CONVERTED },
                label = { Text("تحويل") }
            )
            FilterChip(
                selected = selectedFilter == HistoryAction.EXPORTED,
                onClick = { selectedFilter = HistoryAction.EXPORTED },
                label = { Text("تصدير") }
            )
            FilterChip(
                selected = selectedFilter == HistoryAction.REPROCESSED,
                onClick = { selectedFilter = HistoryAction.REPROCESSED },
                label = { Text("إعادة معالجة") }
            )
        }

        when (historyState) {
            is UiState.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            is UiState.Error -> {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = historyState.message,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
            is UiState.Success -> {
                val filtered = historyState.data.filter { entry ->
                    val matchesFilter = selectedFilter == null || entry.resolvedAction() == selectedFilter
                    val q = searchQuery.trim()
                    val matchesQuery = q.isEmpty() ||
                        entry.jobTitle.contains(q, ignoreCase = true) ||
                        entry.exportFormat.orEmpty().contains(q, ignoreCase = true)
                    matchesFilter && matchesQuery
                }

                if (filtered.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.History, contentDescription = null, modifier = Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
                            Text("سجل التحويلات فارغ", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "ستظهر هنا كل عمليات التحويل وإعادة المعالجة والتصدير مع نسب الثقة.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.testTag("history_list")
                    ) {
                        items(filtered, key = { it.id }) { entry ->
                            HistoryCard(entry = entry, onClick = { onOpenJob(entry.jobId) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryCard(
    entry: ConversionHistoryEntry,
    onClick: () -> Unit
) {
    val action = entry.resolvedAction()
    val (icon, color) = when (action) {
        HistoryAction.EXPORTED -> Icons.Filled.DownloadDone to EmeraldVerified
        HistoryAction.REPROCESSED -> Icons.Filled.Refresh to AmberConfidence
        HistoryAction.EDITED -> Icons.Filled.EditNote to SapphirePrimary
        HistoryAction.CONVERTED -> Icons.Filled.TaskAlt to SapphirePrimary
    }
    val ts = entry.createdAt ?: Timestamp.now()
    val dateLabel = remember(ts.seconds) {
        SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(ts.toDate())
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(color = color.copy(alpha = 0.14f), shape = RoundedCornerShape(12.dp)) {
                Icon(icon, contentDescription = action.arabicLabel, tint = color, modifier = Modifier.padding(10.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = entry.jobTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        append(action.arabicLabel)
                        if (!entry.exportFormat.isNullOrBlank()) append(" (${entry.exportFormat})")
                        append(" • ${entry.pageCount} صفحات")
                        if (entry.averageConfidence > 0) append(" • ثقة ${entry.averageConfidence.roundToInt()}%")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(dateLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
