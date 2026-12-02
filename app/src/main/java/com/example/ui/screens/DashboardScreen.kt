package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ConversionJob
import com.example.model.JobStatus
import com.example.model.ReconstructedPage
import com.example.model.UiState
import com.example.ui.theme.AmberConfidence
import com.example.ui.theme.CoralError
import com.example.ui.theme.EmeraldVerified
import com.example.ui.theme.SapphirePrimary
import com.example.viewmodel.ConversionViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    viewModel: ConversionViewModel,
    jobsState: UiState<List<ConversionJob>>,
    selectedJobPages: List<ReconstructedPage>,
    languageHints: List<String>,
    onOpenWorkspace: (String) -> Unit
) {
    val docPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.enqueueDocuments(uris)
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.enqueueDocuments(uris)
        }
    }

    val jobs = (jobsState as? UiState.Success)?.data.orEmpty()
    val activeJobs = jobs.filter {
        it.resolvedStatus() == JobStatus.PROCESSING || it.resolvedStatus() == JobStatus.QUEUED || it.resolvedStatus() == JobStatus.PAUSED
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("dashboard_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // KPI Summary Row
        item {
            val totalDocs = jobs.size
            val totalPages = jobs.sumOf { it.processedPages }
            val avgConf = jobs.filter { it.averageConfidence > 0 }.map { it.averageConfidence }
                .average().takeIf { !it.isNaN() } ?: 0.0
            val reviewItems = jobs.sumOf { it.reviewItemCount }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricTile(
                    title = "المستندات",
                    value = "$totalDocs",
                    accent = SapphirePrimary,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = "الصفحات المعالجة",
                    value = "$totalPages",
                    accent = EmeraldVerified,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = "متوسط الثقة",
                    value = if (avgConf > 0) "${avgConf.roundToInt()}%" else "—",
                    accent = AmberConfidence,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    title = "للمراجعة",
                    value = "$reviewItems",
                    accent = if (reviewItems > 0) CoralError else EmeraldVerified,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Interactive Upload / Drop Zone Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(
                    width = 1.5.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)
                        )
                    )
                ),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.UploadFile,
                                contentDescription = "رفع مستندات",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .padding(12.dp)
                                    .size(28.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "منطقة رفع وإسقاط المستندات",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "PDF نصي أو ممسوح ضوئياً، كتب مصورة، JPG / PNG / TIFF، وخط اليد",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                docPickerLauncher.launch(
                                    arrayOf(
                                        "application/pdf",
                                        "image/*",
                                        "application/octet-stream",
                                        "binary/octet-stream"
                                    )
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("pick_documents_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("اختيار ملفات PDF / صور", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }

                        OutlinedButton(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("pick_gallery_images_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("صور من المعرض", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    // Preprocessing & Language Options
                    Text(
                        text = "خيارات الرؤية وتصحيح الصفحات قبل OCR",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = viewModel.effectiveAutoDeskew(),
                            onClick = { viewModel.toggleQuickDeskew() },
                            label = { Text("تصحيح الميل والدوران") },
                            leadingIcon = {
                                Icon(Icons.Filled.Rotate90DegreesCw, contentDescription = null, Modifier.size(16.dp))
                            },
                            modifier = Modifier.testTag("chip_auto_deskew")
                        )
                        FilterChip(
                            selected = viewModel.effectiveAutoEnhance(),
                            onClick = { viewModel.toggleQuickEnhance() },
                            label = { Text("تحسين التباين وإزالة الضوضاء") },
                            leadingIcon = {
                                Icon(Icons.Filled.AutoFixHigh, contentDescription = null, Modifier.size(16.dp))
                            },
                            modifier = Modifier.testTag("chip_auto_enhance")
                        )
                        FilterChip(
                            selected = viewModel.effectiveHandwritingMode(),
                            onClick = { viewModel.toggleQuickHandwriting() },
                            label = { Text("وضع خط اليد") },
                            leadingIcon = {
                                Icon(Icons.Filled.Draw, contentDescription = null, Modifier.size(16.dp))
                            },
                            modifier = Modifier.testTag("chip_handwriting")
                        )
                    }

                    // Language Hint Chips
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val langs = listOf(
                            "ar" to "العربية RTL",
                            "en" to "English",
                            "ru" to "Русский",
                            "de" to "Deutsch",
                            "tr" to "Türkçe",
                            "fr" to "Français",
                            "zh" to "中文",
                            "ja" to "日本語",
                            "fa" to "فارسی",
                            "hi" to "हिन्दी"
                        )
                        langs.forEach { (code, label) ->
                            FilterChip(
                                selected = languageHints.contains(code),
                                onClick = { viewModel.toggleLanguageHint(code) },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
            }
        }

        // Active Processing Queue Section
        if (activeJobs.isNotEmpty()) {
            item {
                Text(
                    text = "المعالجة الجارية والدفعات",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            items(activeJobs, key = { "active_${it.id}" }) { job ->
                val progress = if (job.totalPages > 0) {
                    (job.processedPages.toFloat() / job.totalPages.toFloat()).coerceIn(0f, 1f)
                } else 0f
                val isPaused = job.resolvedStatus() == JobStatus.PAUSED
                val pagesForJob = if (job.id == viewModel.selectedJobId.value) selectedJobPages else emptyList()

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenWorkspace(job.id) },
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = job.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${job.processedPages} / ${job.totalPages} صفحة • ${job.resolvedStatus().arabicLabel}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (isPaused || job.resolvedStatus() == JobStatus.QUEUED) {
                                    IconButton(
                                        onClick = { viewModel.resumeJob(job, pagesForJob) },
                                        modifier = Modifier.testTag("resume_job_${job.id}")
                                    ) {
                                        Icon(Icons.Filled.PlayArrow, contentDescription = "بدء / استكمال المعالجة")
                                    }
                                } else {
                                    IconButton(
                                        onClick = { viewModel.pauseJob(job, pagesForJob) },
                                        modifier = Modifier.testTag("pause_job_${job.id}")
                                    ) {
                                        Icon(Icons.Filled.Pause, contentDescription = "إيقاف مؤقت")
                                    }
                                }
                                if (job.failedPages > 0) {
                                    IconButton(
                                        onClick = { viewModel.retryFailedPages(job, pagesForJob) },
                                        modifier = Modifier.testTag("retry_failed_${job.id}")
                                    ) {
                                        Icon(Icons.Filled.Refresh, contentDescription = "إعادة الفاشلة")
                                    }
                                }
                            }
                        }
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                    }
                }
            }
        }

        // All Jobs List
        item {
            Text(
                text = "مشاريع المستندات",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        when (jobsState) {
            is UiState.Loading -> {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }
            is UiState.Error -> {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = jobsState.message,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }
            is UiState.Success -> {
                if (jobsState.data.isEmpty()) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Description,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(44.dp)
                                )
                                Text(
                                    text = "لا توجد مستندات محوّلة بعد",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "اختر ملف PDF أو صوراً ممسوحة ضوئياً أعلاه ليقوم محرك Gemini Vision بتحليلها وإعادة بنائها بعناصر قابلة للتحرير.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    items(jobsState.data, key = { it.id }) { job ->
                        JobCard(
                            job = job,
                            onClick = { onOpenWorkspace(job.id) },
                            onDelete = { viewModel.deleteJob(job) }
                        )
                    }
                }
            }
        }

        item {
            Text(
                text = "${stringResource(R.string.app_name)} • ${stringResource(R.string.developer_credit)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .testTag("dashboard_developer_footer")
            )
        }
    }
}

@Composable
private fun MetricTile(
    title: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(24.dp)
                    .height(3.dp)
                    .background(accent, RoundedCornerShape(2.dp))
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun JobCard(
    job: ConversionJob,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val status = job.resolvedStatus()
    val statusColor = when (status) {
        JobStatus.COMPLETED -> EmeraldVerified
        JobStatus.NEEDS_REVIEW -> AmberConfidence
        JobStatus.FAILED -> CoralError
        else -> SapphirePrimary
    }
    val statusIcon = when (status) {
        JobStatus.COMPLETED -> Icons.Filled.CheckCircle
        JobStatus.NEEDS_REVIEW -> Icons.Filled.WarningAmber
        JobStatus.FAILED -> Icons.Filled.ErrorOutline
        else -> Icons.Filled.Description
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("job_card_${job.id}")
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                color = statusColor.copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(
                    imageVector = statusIcon,
                    contentDescription = status.arabicLabel,
                    tint = statusColor,
                    modifier = Modifier
                        .padding(10.dp)
                        .size(24.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = job.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${job.totalPages} صفحات",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (job.averageConfidence > 0) {
                        Text(
                            text = "• ثقة ${job.averageConfidence.roundToInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor
                        )
                    }
                    if (job.detectedLanguages.isNotEmpty()) {
                        Text(
                            text = "• ${job.detectedLanguages.joinToString("/")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
                AnimatedVisibility(visible = job.reviewItemCount > 0 || job.failedPages > 0) {
                    Text(
                        text = buildString {
                            if (job.reviewItemCount > 0) append("${job.reviewItemCount} عنصر للمراجعة ")
                            if (job.failedPages > 0) append("• ${job.failedPages} صفحة فاشلة")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberConfidence
                    )
                }
            }

            Column(horizontalAlignment = Alignment.End) {
                Surface(
                    color = statusColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = status.arabicLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Row {
                    TextButton(onClick = onClick) {
                        Text("فتح")
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("delete_job_${job.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = "حذف المستند",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
