package com.powerftp.kotlin.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerftp.kotlin.R
import com.powerftp.kotlin.app.AppViewModel
import com.powerftp.kotlin.core.CompareStatus
import com.powerftp.kotlin.core.CompareSyncDirection
import com.powerftp.kotlin.core.FolderCompareEntry
import com.powerftp.kotlin.core.FolderCompareResult

@Composable
fun CompareScreen(vm: AppViewModel) {
    val colors = PfTheme.colors
    val tv = LocalTvMode.current
    val result = vm.compareResult
    val localLabel = result?.localRootLabel ?: vm.currentLocal?.displayPath.orEmpty()
    val remoteLabel = result?.remoteRoot ?: vm.remotePath

    BackHandler {
        if (!vm.compareApplying) vm.closeCompare()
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
                title = "Compare folders",
                subtitle = "Recursive comparison of the current local and remote folders.",
                onBack = { vm.closeCompare() },
                trailing = {
                    if (vm.compareScanning) {
                        PfButton(
                            text = "Cancel",
                            onClick = { vm.cancelCompareScan() },
                            icon = R.drawable.ic_close,
                            style = PfButtonStyle.SECONDARY,
                            compact = true,
                            dense = true
                        )
                    } else {
                        PfButton(
                            text = "Refresh",
                            onClick = { vm.startCompare() },
                            icon = R.drawable.ic_refresh,
                            style = PfButtonStyle.SECONDARY,
                            compact = true,
                            dense = true,
                            enabled = !vm.compareApplying
                        )
                    }
                }
            )
            Spacer(Modifier.height(8.dp))
            when {
                vm.compareScanning -> CompareScanningCard(vm, localLabel, remoteLabel)
                result == null -> CompareMessageCard(
                    title = if (vm.compareError.isNotBlank()) "Comparison did not finish" else "No comparison",
                    message = vm.compareError.ifBlank {
                        "The local and remote folders have not been scanned yet."
                    },
                    actionLabel = "Try again",
                    onAction = { vm.startCompare() }
                )
                else -> {
                    CompareSummaryCard(result)
                    Spacer(Modifier.height(8.dp))
                    if (result.entries.isEmpty()) {
                        PfCard(Modifier.weight(1f).fillMaxWidth()) {
                            Column(
                                modifier = Modifier.fillMaxSize().padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = "The folders match",
                                    color = colors.textPrimary,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "No differences were found in ${result.totalCompared} compared item(s).",
                                    color = colors.textSecondary,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            items(result.entries, key = { it.relativePath }) { entry ->
                                CompareEntryCard(entry)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    CompareActionsCard(vm, result)
                }
            }
            Spacer(Modifier.height(6.dp))
            PfStatusLine(vm)
        }
    }
}

@Composable
private fun ColumnScope.CompareScanningCard(vm: AppViewModel, localLabel: String, remoteLabel: String) {
    val colors = PfTheme.colors
    PfCard(Modifier.fillMaxWidth().weight(1f, fill = true)) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            PfIcon(R.drawable.ic_compare, null, Modifier.width(42.dp).height(42.dp), colors.accent)
            Spacer(Modifier.height(14.dp))
            Text(
                text = "Scanning folders…",
                color = colors.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Local: $localLabel\nRemote: $remoteLabel",
                color = colors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
            Spacer(Modifier.height(10.dp))
            PfProgressBar(null, Modifier.fillMaxWidth(0.7f))
            Spacer(Modifier.height(10.dp))
            Text(
                text = "${vm.compareProgress} item(s) examined. Remote folders are listed recursively.",
                color = colors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
        }
    }
}

@Composable
private fun ColumnScope.CompareMessageCard(
    title: String,
    message: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    val colors = PfTheme.colors
    PfCard(Modifier.fillMaxWidth().weight(1f, fill = true)) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(title, color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(
                text = message,
                color = colors.textSecondary,
                fontSize = 13.sp,
                lineHeight = 19.sp
            )
            Spacer(Modifier.height(16.dp))
            PfButton(text = actionLabel, onClick = onAction, icon = R.drawable.ic_refresh, compact = true)
        }
    }
}

@Composable
private fun CompareSummaryCard(result: FolderCompareResult) {
    val colors = PfTheme.colors
    PfCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(10.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PfPill("${result.differenceCount} differences", colors.textPrimary, colors.surfaceAlt)
                PfPill("${result.sameCount} same", colors.success, colors.success.copy(alpha = 0.14f))
                PfPill("${result.totalCompared} compared", colors.textSecondary, colors.surfaceAlt)
            }
            val localOnly = result.count(CompareStatus.LOCAL_ONLY)
            val remoteOnly = result.count(CompareStatus.REMOTE_ONLY)
            val conflicts = result.count(CompareStatus.TYPE_MISMATCH)
            if (localOnly > 0 || remoteOnly > 0 || conflicts > 0) {
                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (localOnly > 0) PfPill("$localOnly local only", colors.accent, colors.accentSoft)
                    if (remoteOnly > 0) PfPill("$remoteOnly remote only", colors.warning, colors.warning.copy(alpha = 0.14f))
                    if (conflicts > 0) PfPill("$conflicts type conflict(s)", colors.danger, colors.dangerSoft)
                }
            }
            Spacer(Modifier.height(7.dp))
            Text("Local: ${result.localRootLabel}", color = colors.textSecondary, fontSize = 11.sp)
            Spacer(Modifier.height(2.dp))
            Text("Remote: ${result.remoteRoot}", color = colors.textSecondary, fontSize = 11.sp)
        }
    }
}

@Composable
private fun CompareEntryCard(entry: FolderCompareEntry) {
    val colors = PfTheme.colors
    val statusColor = when (entry.status) {
        CompareStatus.LOCAL_ONLY, CompareStatus.LOCAL_NEWER -> colors.accent
        CompareStatus.REMOTE_ONLY, CompareStatus.REMOTE_NEWER -> colors.warning
        CompareStatus.TYPE_MISMATCH -> colors.danger
        CompareStatus.SAME -> colors.success
    }
    val localText = if (entry.localExists) {
        val kind = if (entry.localIsDirectory) "Folder" else formatSize(entry.localSize)
        "$kind · ${formatDate(entry.localModified)}"
    } else {
        "Not present"
    }
    val remoteText = if (entry.remoteExists) {
        val kind = if (entry.remoteIsDirectory) "Folder" else formatSize(entry.remoteSize)
        "$kind · ${formatDate(entry.remoteModified)}"
    } else {
        "Not present"
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
            .padding(horizontal = 11.dp, vertical = 9.dp)
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PfPill(
                    text = entry.status.label,
                    color = statusColor,
                    background = statusColor.copy(alpha = 0.14f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = entry.relativePath,
                    color = colors.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(6.dp))
            Text("Local: $localText", color = colors.textSecondary, fontSize = 11.sp)
            Spacer(Modifier.height(2.dp))
            Text("Remote: $remoteText", color = colors.textSecondary, fontSize = 11.sp)
        }
    }
}

@Composable
private fun CompareActionsCard(vm: AppViewModel, result: FolderCompareResult) {
    val colors = PfTheme.colors
    val disabled = vm.compareApplying || vm.compareScanning
    val conflicts = result.count(CompareStatus.TYPE_MISMATCH)
    PfCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(11.dp)) {
            PfToggle(
                label = "Delete extra items at destination",
                checked = vm.compareDeleteExtras,
                onChange = { vm.changeCompareDeleteExtras(it) },
                enabled = !disabled,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Off by default. Sync overwrites differing files in the chosen direction; " +
                    "extra items are removed only while this is on" +
                    (if (conflicts > 0) ". $conflicts type conflict(s) are skipped for manual resolution." else "."),
                color = colors.textMuted,
                fontSize = 11.sp,
                lineHeight = 16.sp
            )
            Spacer(Modifier.height(9.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PfButton(
                    text = "Upload local → remote",
                    onClick = { vm.requestCompareSync(CompareSyncDirection.UPLOAD) },
                    icon = R.drawable.ic_arrow_up,
                    style = PfButtonStyle.PRIMARY,
                    compact = true,
                    enabled = !disabled,
                    modifier = Modifier.fillMaxWidth()
                )
                PfButton(
                    text = "Download remote → local",
                    onClick = { vm.requestCompareSync(CompareSyncDirection.DOWNLOAD) },
                    icon = R.drawable.ic_arrow_down,
                    style = PfButtonStyle.SECONDARY,
                    compact = true,
                    enabled = !disabled,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
