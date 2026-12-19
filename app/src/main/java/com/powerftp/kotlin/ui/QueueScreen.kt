package com.powerftp.kotlin.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerftp.kotlin.R
import com.powerftp.kotlin.app.AppScreen
import com.powerftp.kotlin.app.AppViewModel
import com.powerftp.kotlin.core.TransferBatchProgress
import com.powerftp.kotlin.core.TransferJob
import com.powerftp.kotlin.core.TransferKind
import com.powerftp.kotlin.core.TransferStatus
import com.powerftp.kotlin.core.transferBatchProgress
import kotlinx.coroutines.delay

@Composable
fun QueueScreen(vm: AppViewModel) {
    val colors = PfTheme.colors
    val tv = LocalTvMode.current
    val jobs by vm.queueJobs.collectAsState()
    val batch = transferBatchProgress(jobs)
    var selectedId by remember { mutableStateOf<Int?>(null) }
    val initialFocus = remember { FocusRequester() }
    val running = jobs.firstOrNull { it.status == TransferStatus.RUNNING }
    val hasFailed = jobs.any { it.status == TransferStatus.FAILED }
    val hasFinished = jobs.any {
        it.status == TransferStatus.COMPLETED || it.status == TransferStatus.FAILED || it.status == TransferStatus.CANCELED
    }
    val selectedJob = jobs.firstOrNull { it.id == selectedId }

    BackHandler { vm.go(AppScreen.Main) }
    LaunchedEffect(jobs) {
        if (jobs.isEmpty()) {
            selectedId = null
        } else if (jobs.none { it.id == selectedId }) {
            selectedId = (jobs.firstOrNull { it.status == TransferStatus.RUNNING } ?: jobs.first()).id
        }
    }
    LaunchedEffect(Unit) {
        if (tv) {
            delay(150)
            runCatching { initialFocus.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding()
            .padding(horizontal = if (tv) 22.dp else 12.dp, vertical = 8.dp)
    ) {
        Column(Modifier.fillMaxSize()) {
            PfScreenHeader(
                title = "Transfers",
        subtitle = "Up to two files transfer at once. Select a transfer to inspect its paths and any error.",
                onBack = { vm.go(AppScreen.Main) },
                trailing = {
                    PfButton(
                        text = "Close",
                        onClick = { vm.go(AppScreen.Main) },
                        icon = R.drawable.ic_check,
                        style = PfButtonStyle.PRIMARY,
                        compact = true,
                        modifier = if (jobs.isEmpty()) Modifier.focusRequester(initialFocus) else Modifier
                    )
                }
            )
            Spacer(Modifier.height(8.dp))
            if (batch != null) {
                QueueBatchSummary(batch)
                Spacer(Modifier.height(8.dp))
            }
            if (jobs.isEmpty()) {
                PfCard(Modifier.weight(1f).fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            Modifier.size(56.dp).clip(CircleShape).background(colors.accentSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            PfIcon(R.drawable.ic_queue, null, Modifier.size(28.dp), colors.accent)
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("No transfers yet", color = colors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Connect to a site, choose files or folders in either pane, and use Upload or Download. Transfers stay queued while you keep browsing.",
                            color = colors.textSecondary,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(jobs, key = { _, job -> job.id }) { index, job ->
                        QueueJobRow(
                            job = job,
                            selected = job.id == selectedId,
                            onClick = { selectedId = job.id },
                            onFocus = { selectedId = job.id },
                            modifier = if (index == 0) Modifier.focusRequester(initialFocus) else Modifier
                        )
                    }
                }
                if (selectedJob != null) {
                    Spacer(Modifier.height(6.dp))
                    TransferDetails(selectedJob)
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PfButton(
                    text = "Cancel current",
                    onClick = { vm.queue.cancelCurrent() },
                    icon = R.drawable.ic_close,
                    style = PfButtonStyle.SECONDARY,
                    compact = true,
                    dense = true,
                    enabled = running != null
                )
                PfButton(
                    text = "Retry failed",
                    onClick = {
                        val count = vm.queue.retryFailed()
                        if (count > 0) vm.setStatus("Retried $count transfer(s).")
                    },
                    icon = R.drawable.ic_refresh,
                    style = PfButtonStyle.SECONDARY,
                    compact = true,
                    dense = true,
                    enabled = hasFailed
                )
                PfButton(
                    text = "Clear finished",
                    onClick = { vm.queue.clearFinished() },
                    icon = R.drawable.ic_delete,
                    style = PfButtonStyle.GHOST,
                    compact = true,
                    dense = true,
                    enabled = hasFinished
                )
            }
            PfStatusLine(vm)
        }
    }
}

@Composable
private fun QueueBatchSummary(batch: TransferBatchProgress) {
    val colors = PfTheme.colors
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surfaceAlt)
            .border(1.dp, colors.border, shape)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PfIcon(
                icon = R.drawable.ic_file,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = colors.accent
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = when {
                    batch.filesKnown -> "Files ${batch.filesDone}/${batch.totalFiles}"
                    batch.filesDone > 0 -> "Files ${batch.filesDone} done"
                    else -> "Files"
                },
                color = colors.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = when {
                    !batch.filesKnown -> "counting…"
                    batch.remainingFiles == 0 -> "all done"
                    else -> "${batch.remainingFiles} left"
                },
                color = colors.accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(6.dp))
        PfProgressBar(
            progress = batch.fileProgress,
            modifier = Modifier.fillMaxWidth(),
            height = 4.dp
        )
    }
}

@Composable
private fun QueueJobRow(
    job: TransferJob,
    selected: Boolean,
    onClick: () -> Unit,
    onFocus: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = PfTheme.colors
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val statusColor = when (job.status) {
        TransferStatus.QUEUED -> colors.warning
        TransferStatus.RUNNING -> colors.accent
        TransferStatus.COMPLETED -> colors.success
        TransferStatus.FAILED -> colors.danger
        TransferStatus.CANCELED -> colors.textMuted
    }
    val statusLabel = when (job.status) {
        TransferStatus.QUEUED -> "Queued"
        TransferStatus.RUNNING -> "Running"
        TransferStatus.COMPLETED -> "Completed"
        TransferStatus.FAILED -> "Failed"
        TransferStatus.CANCELED -> "Canceled"
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) colors.accent.copy(alpha = 0.08f) else colors.surface)
            .border(
                if (focused) 2.dp else 1.dp,
                if (focused) colors.focus else if (selected) colors.accent.copy(alpha = 0.45f) else colors.border,
                shape
            )
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocus()
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(colors.accentSoft),
                contentAlignment = Alignment.Center
            ) {
                PfIcon(
                    icon = if (job.isUpload) R.drawable.ic_upload else R.drawable.ic_download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = colors.accent
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = job.displayName,
                    color = colors.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = queueSubtitle(job),
                    color = if (job.status == TransferStatus.FAILED) colors.danger else colors.textSecondary,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            PfPill(statusLabel, statusColor, statusColor.copy(alpha = 0.14f))
        }
        if (job.status == TransferStatus.RUNNING) {
            Spacer(Modifier.height(8.dp))
            PfProgressBar(
                progress = when {
                    job.totalBytes > 0 -> job.progress
                    job.isDirectory -> job.fileProgress
                    else -> null
                },
                modifier = Modifier.fillMaxWidth().padding(start = 44.dp),
                height = 6.dp
            )
            if (job.totalBytes > 0) {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 44.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    job.percent?.let { percent ->
                        Text(
                            text = "$percent%",
                            color = colors.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        text = "${formatSize(job.bytesDone)} of ${formatSize(job.totalBytes)}",
                        color = colors.textMuted,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            } else if (job.isDirectory) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (job.fileCountKnown) {
                        "Files ${job.filesDone}/${job.totalFiles} · ${job.remainingFiles ?: 0} left"
                    } else {
                        "Counting files…"
                    },
                    color = if (job.fileCountKnown) colors.accent else colors.textMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 44.dp)
                )
            }
        }
    }
}

private fun queueSubtitle(job: TransferJob): String {
    return when (job.status) {
        TransferStatus.QUEUED -> "Waiting in queue"
        TransferStatus.RUNNING -> {
            val item = job.currentItem.takeIf { it.isNotBlank() }
            when {
                item != null -> "Current: $item"
                job.totalBytes > 0 -> if (job.isUpload) "Uploading…" else "Downloading…"
                else -> "Working…"
            }
        }
        TransferStatus.COMPLETED -> when {
            job.isDirectory && job.fileCountKnown -> "Finished · ${job.filesDone}/${job.totalFiles} files"
            job.bytesDone > 0 -> "Finished · ${formatSize(job.bytesDone)}"
            else -> "Finished"
        }
        TransferStatus.FAILED -> job.error.ifBlank { "Transfer failed." }
        TransferStatus.CANCELED -> "Canceled"
    }
}

@Composable
private fun TransferDetails(job: TransferJob) {
    val colors = PfTheme.colors
    val local = job.localFs?.displayPath ?: ""
    val localPath = when (job.kind) {
        TransferKind.UPLOAD_FILE, TransferKind.UPLOAD_DIRECTORY -> "$local/${job.localName}"
        TransferKind.DOWNLOAD_FILE -> "$local/${job.localName}"
        TransferKind.DOWNLOAD_DIRECTORY -> "$local/${job.localName}/"
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surfaceAlt)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(
            text = "Local: $localPath",
            color = colors.textSecondary,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = "Remote: ${job.remotePath}",
            color = colors.textSecondary,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (job.error.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = "Error: ${job.error}",
                color = colors.danger,
                fontSize = 10.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
