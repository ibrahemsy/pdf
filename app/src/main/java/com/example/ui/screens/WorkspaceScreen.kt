package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.automirrored.filled.FormatTextdirectionRToL
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Spellcheck
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.compose.rememberAsyncImagePainter
import com.example.model.BlockAlignment
import com.example.model.BlockType
import com.example.model.ConversionJob
import com.example.model.JobStatus
import com.example.model.PageBlock
import com.example.model.PageStatus
import com.example.model.ReconstructedPage
import com.example.model.UiState
import com.example.ui.theme.AmberConfidence
import com.example.ui.theme.CoralError
import com.example.ui.theme.EmeraldVerified
import com.example.ui.theme.SapphirePrimary
import com.example.viewmodel.ConversionViewModel
import com.example.viewmodel.ExportUiState
import kotlin.math.roundToInt

@Composable
fun WorkspaceScreen(
    job: ConversionJob?,
    pagesState: UiState<List<ReconstructedPage>>,
    isProofreading: Boolean,
    exportState: ExportUiState,
    viewModel: ConversionViewModel,
    onBack: () -> Unit
) {
    if (job == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("اختر مستنداً من لوحة التحكم لفتحه في مساحة العمل", style = MaterialTheme.typography.titleMedium)
                Button(onClick = onBack) { Text("العودة للوحة التحكم") }
            }
        }
        return
    }

    val pages = (pagesState as? UiState.Success)?.data.orEmpty()
    var selectedPageIndex by remember(job.id) { mutableIntStateOf(0) }
    val currentPage = pages.firstOrNull { it.pageIndex.toInt() == selectedPageIndex } ?: pages.firstOrNull()
    var showExportSheet by remember { mutableStateOf(false) }
    var activeTab by remember { mutableIntStateOf(0) } // 0=Compare, 1=Editor, 2=QA
    var showEnhancedImage by remember { mutableStateOf(true) }

    Column(modifier = Modifier.fillMaxSize()) {
        // Workspace Toolbar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("workspace_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = job.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${job.processedPages}/${job.totalPages} صفحة • ${job.resolvedStatus().arabicLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (job.resolvedStatus() == JobStatus.PROCESSING) {
                        IconButton(onClick = { viewModel.pauseJob(job, pages) }) {
                            Icon(Icons.Filled.Pause, contentDescription = "إيقاف مؤقت")
                        }
                    } else if (job.resolvedStatus() == JobStatus.PAUSED || job.processedPages < job.totalPages) {
                        IconButton(onClick = { viewModel.resumeJob(job, pages) }) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = "استكمال")
                        }
                    }

                    if (job.failedPages > 0) {
                        IconButton(onClick = { viewModel.retryFailedPages(job, pages) }) {
                            Icon(Icons.Filled.Refresh, contentDescription = "إعادة الصفحات الفاشلة", tint = CoralError)
                        }
                    }

                    Button(
                        onClick = { showExportSheet = true },
                        enabled = pages.isNotEmpty(),
                        modifier = Modifier.testTag("open_export_sheet_button"),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("تصدير")
                    }
                }

                if (job.resolvedStatus() == JobStatus.PROCESSING && job.totalPages > 0) {
                    val prog = (job.processedPages.toFloat() / job.totalPages.toFloat()).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { prog },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                }

                // Page Thumbnail Strip
                if (pages.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("page_thumbnails_strip")
                    ) {
                        items(pages, key = { it.pageIndex }) { page ->
                            val isSelected = (currentPage?.pageIndex == page.pageIndex)
                            val pageStatus = page.resolvedStatus()
                            val badgeColor = when (pageStatus) {
                                PageStatus.COMPLETED -> EmeraldVerified
                                PageStatus.NEEDS_REVIEW -> AmberConfidence
                                PageStatus.FAILED -> CoralError
                                else -> SapphirePrimary
                            }
                            val thumbFile = viewModel.resolvePageImageFile(
                                job.localFolderId,
                                page.enhancedImageFile ?: page.originalImageFile
                            )

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                ),
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                modifier = Modifier
                                    .width(72.dp)
                                    .clickable { selectedPageIndex = page.pageIndex.toInt() }
                                    .testTag("thumb_page_${page.pageIndex}")
                            ) {
                                Column(
                                    modifier = Modifier.padding(6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(54.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color.White),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (thumbFile != null) {
                                            Image(
                                                painter = rememberAsyncImagePainter(thumbFile),
                                                contentDescription = "مصغر صفحة ${page.pageIndex + 1}",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else if (pageStatus == PageStatus.PROCESSING) {
                                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                        } else {
                                            Text("${page.pageIndex + 1}", color = Color.DarkGray, style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .background(badgeColor, RoundedCornerShape(50))
                                        )
                                        Text(
                                            text = "ص${page.pageIndex + 1}",
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Per-Page Action Chips
                if (currentPage != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AssistChip(
                            onClick = { viewModel.proofreadCurrentPage(job, currentPage) },
                            enabled = !isProofreading && currentPage.blocks.isNotEmpty(),
                            label = { Text(if (isProofreading) "جارٍ التدقيق..." else "تصحيح الأخطاء") },
                            leadingIcon = { Icon(Icons.Filled.Spellcheck, contentDescription = null, Modifier.size(16.dp)) },
                            modifier = Modifier.testTag("proofread_page_button")
                        )
                        AssistChip(
                            onClick = { viewModel.reprocessSinglePage(job, currentPage.pageIndex.toInt()) },
                            label = { Text("إعادة معالجة الصفحة") },
                            leadingIcon = { Icon(Icons.Filled.Refresh, contentDescription = null, Modifier.size(16.dp)) },
                            modifier = Modifier.testTag("reprocess_page_button")
                        )
                        AssistChip(
                            onClick = { viewModel.togglePageRtl(job, currentPage) },
                            label = { Text(if (currentPage.rtlLayout) "اتجاه: عربي RTL" else "اتجاه: LTR") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.FormatTextdirectionRToL, contentDescription = null, Modifier.size(16.dp)) }
                        )
                        if (currentPage.confidencePercent > 0) {
                            Surface(
                                color = confidenceColor(currentPage.confidencePercent).copy(alpha = 0.14f),
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(
                                    text = "ثقة OCR: ${currentPage.confidencePercent.roundToInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = confidenceColor(currentPage.confidencePercent),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (pagesState is UiState.Loading || currentPage == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (currentPage.resolvedStatus() == PageStatus.FAILED) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = CoralError, modifier = Modifier.size(40.dp))
                        Text("تعذرت معالجة الصفحة ${currentPage.pageIndex + 1}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(currentPage.errorMessage ?: "خطأ غير معروف", style = MaterialTheme.typography.bodySmall)
                        Button(onClick = { viewModel.reprocessSinglePage(job, currentPage.pageIndex.toInt()) }) {
                            Icon(Icons.Filled.Refresh, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("إعادة المعالجة الآن")
                        }
                    }
                }
            }
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isWide = maxWidth >= 720.dp
                if (isWide) {
                    // Side-by-Side Split Studio on Tablets / Foldables
                    Row(modifier = Modifier.fillMaxSize()) {
                        OriginalImagePane(
                            job = job,
                            page = currentPage,
                            showEnhanced = showEnhancedImage,
                            onToggleEnhanced = { showEnhancedImage = it },
                            viewModel = viewModel,
                            modifier = Modifier
                                .weight(0.45f)
                                .fillMaxHeight()
                                .padding(12.dp)
                        )
                        Column(
                            modifier = Modifier
                                .weight(0.55f)
                                .fillMaxHeight()
                        ) {
                            TabRow(selectedTabIndex = activeTab.coerceAtMost(2)) {
                                Tab(selected = activeTab == 0, onClick = { activeTab = 0 }, text = { Text("المعاينة المعاد بناؤها") })
                                Tab(selected = activeTab == 1, onClick = { activeTab = 1 }, text = { Text("المحرر الداخلي") })
                                Tab(selected = activeTab == 2, onClick = { activeTab = 2 }, text = { Text("مراقبة الجودة") })
                            }
                            when (activeTab) {
                                0 -> ReconstructedPreviewPane(job, currentPage, viewModel)
                                1 -> InternalEditorPane(job, currentPage, viewModel)
                                else -> QualityReviewPane(job, currentPage, viewModel)
                            }
                        }
                    }
                } else {
                    // Mobile Compact Tabs: Side-by-Side Compare / Internal Editor / QA Review
                    Column(modifier = Modifier.fillMaxSize()) {
                        TabRow(selectedTabIndex = activeTab) {
                            Tab(
                                selected = activeTab == 0,
                                onClick = { activeTab = 0 },
                                icon = { Icon(Icons.Filled.Compare, contentDescription = null, Modifier.size(18.dp)) },
                                text = { Text("المقارنة", maxLines = 1) },
                                modifier = Modifier.testTag("tab_compare")
                            )
                            Tab(
                                selected = activeTab == 1,
                                onClick = { activeTab = 1 },
                                icon = { Icon(Icons.Filled.Edit, contentDescription = null, Modifier.size(18.dp)) },
                                text = { Text("المحرر", maxLines = 1) },
                                modifier = Modifier.testTag("tab_editor")
                            )
                            Tab(
                                selected = activeTab == 2,
                                onClick = { activeTab = 2 },
                                icon = { Icon(Icons.Filled.VerifiedUser, contentDescription = null, Modifier.size(18.dp)) },
                                text = {
                                    val count = currentPage.uncertainTokens.count { !it.resolved } + currentPage.lostElements.size
                                    Text(if (count > 0) "الجودة ($count)" else "الجودة", maxLines = 1)
                                },
                                modifier = Modifier.testTag("tab_qa")
                            )
                        }

                        when (activeTab) {
                            0 -> Column(modifier = Modifier.fillMaxSize()) {
                                OriginalImagePane(
                                    job = job,
                                    page = currentPage,
                                    showEnhanced = showEnhancedImage,
                                    onToggleEnhanced = { showEnhancedImage = it },
                                    viewModel = viewModel,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(0.45f)
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                                HorizontalDivider()
                                Box(modifier = Modifier.fillMaxWidth().weight(0.55f)) {
                                    ReconstructedPreviewPane(job, currentPage, viewModel)
                                }
                            }
                            1 -> InternalEditorPane(job, currentPage, viewModel)
                            else -> QualityReviewPane(job, currentPage, viewModel)
                        }
                    }
                }
            }
        }
    }

    if (showExportSheet) {
        ExportSheet(
            job = job,
            pages = pages,
            exportState = exportState,
            viewModel = viewModel,
            onDismiss = { showExportSheet = false }
        )
    }
}

@Composable
private fun OriginalImagePane(
    job: ConversionJob,
    page: ReconstructedPage,
    showEnhanced: Boolean,
    onToggleEnhanced: (Boolean) -> Unit,
    viewModel: ConversionViewModel,
    modifier: Modifier = Modifier
) {
    val file = viewModel.resolvePageImageFile(
        job.localFolderId,
        if (showEnhanced) page.enhancedImageFile ?: page.originalImageFile else page.originalImageFile
    )
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("الصفحة الأصلية", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = !showEnhanced,
                        onClick = { onToggleEnhanced(false) },
                        label = { Text("الأصل", style = MaterialTheme.typography.labelSmall) }
                    )
                    FilterChip(
                        selected = showEnhanced,
                        onClick = { onToggleEnhanced(true) },
                        label = { Text("مُحسّنة", style = MaterialTheme.typography.labelSmall) },
                        leadingIcon = { Icon(Icons.Filled.AutoFixHigh, contentDescription = null, Modifier.size(14.dp)) }
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                if (file != null) {
                    Image(
                        painter = rememberAsyncImagePainter(file),
                        contentDescription = "صورة الصفحة ${page.pageIndex + 1}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text("جارٍ تجهيز صورة الصفحة...", color = Color.Gray)
                }
            }
        }
    }
}

@Composable
private fun ReconstructedPreviewPane(
    job: ConversionJob,
    page: ReconstructedPage,
    viewModel: ConversionViewModel
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("reconstructed_preview_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (page.resolvedStatus() == PageStatus.PROCESSING || page.resolvedStatus() == PageStatus.PENDING) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp))
                        Text("جارٍ تحليل عناصر الصفحة وإعادة بنائها عبر Gemini Vision...")
                    }
                }
            }
        }

        if (!page.headerText.isNullOrBlank()) {
            item {
                Text(
                    text = page.headerText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        items(page.blocks, key = { it.blockId }) { block ->
            val dir = if (block.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
            CompositionLocalProvider(LocalLayoutDirection provides dir) {
                when (block.resolvedType()) {
                    BlockType.HEADING_1 -> Text(
                        text = block.text,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.fillMaxWidth()
                    )
                    BlockType.HEADING_2 -> Text(
                        text = block.text,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.fillMaxWidth()
                    )
                    BlockType.HEADING_3 -> Text(
                        text = block.text,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.fillMaxWidth()
                    )
                    BlockType.LIST_ITEM -> Text(
                        text = "• ${block.text}",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().padding(start = 8.dp)
                    )
                    BlockType.TABLE, BlockType.CHART_DATA -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (block.chartSeriesTitle.isNotBlank()) {
                                Text(
                                    text = block.chartSeriesTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (block.tableRows.isNotEmpty()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                                ) {
                                    block.tableRows.forEachIndexed { rIdx, row ->
                                        Row(
                                            modifier = Modifier.background(
                                                if (rIdx == 0) MaterialTheme.colorScheme.surfaceVariant
                                                else MaterialTheme.colorScheme.surface
                                            )
                                        ) {
                                            row.cells.forEach { cell ->
                                                Box(
                                                    modifier = Modifier
                                                        .width(120.dp)
                                                        .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                                                        .padding(8.dp)
                                                ) {
                                                    Text(
                                                        text = cell,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        fontWeight = if (rIdx == 0) FontWeight.Bold else FontWeight.Normal
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    BlockType.IMAGE_REGION -> {
                        val cropFile = viewModel.resolvePageImageFile(job.localFolderId, block.imageCropFile)
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (cropFile != null) {
                                    Image(
                                        painter = rememberAsyncImagePainter(cropFile),
                                        contentDescription = block.text.ifBlank { "صورة مستخرجة" },
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(170.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                    )
                                }
                                if (block.text.isNotBlank()) {
                                    Text(block.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    BlockType.UNRECOGNIZED_ELEMENT -> {
                        Surface(
                            color = AmberConfidence.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, AmberConfidence.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "عنصر يحتاج مراجعة: ${block.reviewReason}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AmberConfidence,
                                    fontWeight = FontWeight.Bold
                                )
                                if (block.text.isNotBlank()) {
                                    Text(block.text, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                    else -> {
                        val align = when (block.resolvedAlignment()) {
                            BlockAlignment.CENTER -> TextAlign.Center
                            BlockAlignment.END -> TextAlign.End
                            BlockAlignment.JUSTIFY -> TextAlign.Justify
                            BlockAlignment.START -> TextAlign.Start
                        }
                        Text(
                            text = block.text,
                            style = MaterialTheme.typography.bodyLarge,
                            textAlign = align,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        if (!page.footerText.isNullOrBlank() || !page.pageNumberText.isNullOrBlank()) {
            item {
                HorizontalDivider()
                Text(
                    text = listOfNotNull(page.footerText, page.pageNumberText).joinToString(" • "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun InternalEditorPane(
    job: ConversionJob,
    page: ReconstructedPage,
    viewModel: ConversionViewModel
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("internal_editor_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            var headerEdit by remember(page.pageIndex, page.headerText) { mutableStateOf(page.headerText.orEmpty()) }
            var footerEdit by remember(page.pageIndex, page.footerText) { mutableStateOf(page.footerText.orEmpty()) }
            var pageNumEdit by remember(page.pageIndex, page.pageNumberText) { mutableStateOf(page.pageNumberText.orEmpty()) }

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("رأس وتذييل الصفحة ورقمها", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = headerEdit,
                        onValueChange = { headerEdit = it },
                        label = { Text("رأس الصفحة") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = footerEdit,
                            onValueChange = { footerEdit = it },
                            label = { Text("التذييل") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = pageNumEdit,
                            onValueChange = { pageNumEdit = it },
                            label = { Text("رقم الصفحة") },
                            singleLine = true,
                            modifier = Modifier.width(110.dp)
                        )
                    }
                    Button(
                        onClick = { viewModel.updateHeaderFooter(job, page, headerEdit, footerEdit, pageNumEdit) },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("حفظ الرأس والتذييل")
                    }
                }
            }
        }

        items(page.blocks, key = { "edit_${it.blockId}" }) { block ->
            EditableBlockCard(job = job, page = page, block = block, viewModel = viewModel)
        }
    }
}

@Composable
private fun EditableBlockCard(
    job: ConversionJob,
    page: ReconstructedPage,
    block: PageBlock,
    viewModel: ConversionViewModel
) {
    var textValue by remember(block.blockId, block.text) { mutableStateOf(block.text) }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = block.resolvedType().arabicLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Text(
                        text = "${block.confidence.roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = confidenceColor(block.confidence)
                    )
                }
                TextButton(onClick = { viewModel.toggleBlockRtl(job, page, block.blockId) }) {
                    Text(if (block.rtl) "RTL" else "LTR")
                }
            }

            if (block.tableRows.isNotEmpty()) {
                Text("تحرير خلايا الجدول مباشرة:", style = MaterialTheme.typography.labelMedium)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    block.tableRows.forEachIndexed { rIdx, row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            row.cells.forEachIndexed { cIdx, cellVal ->
                                var cellText by remember(block.blockId, rIdx, cIdx, cellVal) { mutableStateOf(cellVal) }
                                OutlinedTextField(
                                    value = cellText,
                                    onValueChange = { cellText = it },
                                    singleLine = true,
                                    modifier = Modifier.width(135.dp),
                                    trailingIcon = {
                                        if (cellText != cellVal) {
                                            IconButton(
                                                onClick = {
                                                    viewModel.updateTableCell(job, page, block.blockId, rIdx, cIdx, cellText)
                                                }
                                            ) {
                                                Icon(Icons.Filled.Check, contentDescription = "حفظ الخلية")
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            } else {
                OutlinedTextField(
                    value = textValue,
                    onValueChange = { textValue = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_block_${block.blockId}"),
                    minLines = 2
                )
                if (textValue != block.text) {
                    Button(
                        onClick = { viewModel.updateBlockText(job, page, block.blockId, textValue) },
                        modifier = Modifier
                            .align(Alignment.End)
                            .testTag("save_block_${block.blockId}")
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("حفظ التعديل")
                    }
                }
            }
        }
    }
}

@Composable
private fun QualityReviewPane(
    job: ConversionJob,
    page: ReconstructedPage,
    viewModel: ConversionViewModel
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("qa_review_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("تقرير الثقة ومراقبة الجودة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("نسبة الثقة في OCR:", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${page.confidencePercent.roundToInt()}%",
                            fontWeight = FontWeight.Bold,
                            color = confidenceColor(page.confidencePercent)
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("اللغات المكتشفة:", style = MaterialTheme.typography.bodyMedium)
                        Text(page.detectedLanguage.ifBlank { "—" }, style = MaterialTheme.typography.labelMedium)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("زاوية الميل المصححة:", style = MaterialTheme.typography.bodyMedium)
                        Text("${page.skewAngleDegrees}°", style = MaterialTheme.typography.labelSmall)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("خط يد:", style = MaterialTheme.typography.bodyMedium)
                        Text(if (page.hasHandwriting) "نعم (يُنصح بالمراجعة)" else "لا")
                    }
                }
            }
        }

        // Uncertain Tokens
        item {
            Text(
                text = "الكلمات غير المؤكدة والتصحيحات المقترحة (${page.uncertainTokens.count { !it.resolved }})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
        }

        val unresolved = page.uncertainTokens.filter { !it.resolved }
        if (unresolved.isEmpty()) {
            item {
                Surface(
                    color = EmeraldVerified.copy(alpha = 0.1f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = EmeraldVerified)
                        Text("لا توجد كلمات غير مؤكدة في هذه الصفحة.")
                    }
                }
            }
        } else {
            items(unresolved) { token ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = AmberConfidence.copy(alpha = 0.08f)),
                    border = BorderStroke(1.dp, AmberConfidence.copy(alpha = 0.35f))
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("الكلمة: \"${token.word}\"", fontWeight = FontWeight.Bold, color = CoralError)
                            Text("ثقة ${token.confidence.roundToInt()}%", style = MaterialTheme.typography.labelSmall)
                        }
                        if (token.contextSnippet.isNotBlank()) {
                            Text("السياق: ${token.contextSnippet}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (token.suggestedCorrection.isNotBlank()) {
                            Text("التصحيح المقترح: \"${token.suggestedCorrection}\"", fontWeight = FontWeight.SemiBold, color = EmeraldVerified)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (token.suggestedCorrection.isNotBlank()) {
                                Button(
                                    onClick = { viewModel.acceptUncertainSuggestion(job, page, token) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Filled.Check, contentDescription = null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("اعتماد المقترح")
                                }
                            }
                            OutlinedButton(
                                onClick = { viewModel.dismissUncertainToken(job, page, token) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("إبقاء الأصل")
                            }
                        }
                    }
                }
            }
        }

        // Lost / Unreconstructed Elements
        if (page.lostElements.isNotEmpty() || page.blocks.any { it.needsReview }) {
            item {
                Text(
                    text = "عناصر تحتاج مراجعة بشرية / لم تُعد بالكامل",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = AmberConfidence
                )
            }
            items(page.lostElements) { lost ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = AmberConfidence)
                        Text(lost, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            items(page.blocks.filter { it.needsReview }) { blk ->
                Surface(
                    color = AmberConfidence.copy(alpha = 0.1f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(blk.resolvedType().arabicLabel, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        Text(blk.reviewReason.ifBlank { "يُرجى التحقق من مطابقة العنصر في المحرر الداخلي" }, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

private fun confidenceColor(conf: Double): Color = when {
    conf >= 85.0 -> EmeraldVerified
    conf >= 65.0 -> AmberConfidence
    else -> CoralError
}
