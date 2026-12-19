package com.powerftp.kotlin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerftp.kotlin.app.AppViewModel
import com.powerftp.kotlin.app.PaneSide
import com.powerftp.kotlin.core.FileEntry
import com.powerftp.kotlin.core.PropertyScanResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PropertiesRequest(
    val side: PaneSide,
    val entries: List<FileEntry>,
    val basePath: String
)

@Composable
fun PropertiesDialog(
    vm: AppViewModel,
    request: PropertiesRequest,
    onDismiss: () -> Unit
) {
    val colors = PfTheme.colors
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(true) }
    var cancelled by remember { mutableStateOf(false) }
    var progressPath by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<PropertyScanResult>?>(null) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var scanJob by remember { mutableStateOf<Job?>(null) }

    fun startScan() {
        scanJob?.cancel()
        scanning = true
        cancelled = false
        results = null
        scanError = null
        progressPath = ""
        scanJob = scope.launch {
            try {
                val found = withContext(Dispatchers.IO) {
                    vm.scanProperties(request.side, request.entries) { path ->
                        withContext(Dispatchers.Main) { progressPath = path }
                    }
                }
                results = found
                scanning = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                scanError = e.message?.takeIf { it.isNotBlank() } ?: "Could not scan the selected items."
                scanning = false
            }
        }
    }

    LaunchedEffect(Unit) { startScan() }
    DisposableEffect(Unit) {
        onDispose { scanJob?.cancel() }
    }

    val local = request.side == PaneSide.LOCAL
    PfDialogCard(onDismiss = onDismiss, maxWidth = 620.dp) {
        Text(
            text = "Properties",
            color = colors.textPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "${request.entries.size} selected ${if (request.entries.size == 1) "item" else "items"} on the " +
                (if (local) "local" else "remote") + " side",
            color = colors.textSecondary,
            fontSize = 12.sp
        )
        if (scanning) {
            Spacer(Modifier.height(12.dp))
            PfProgressBar(progress = null, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (progressPath.isBlank()) "Scanning folder totals…" else "Scanning $progressPath",
                color = colors.textSecondary,
                fontSize = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (cancelled) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Folder totals were cancelled.",
                color = colors.textMuted,
                fontSize = 12.sp
            )
        }
        scanError?.let { message ->
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Scan error: $message",
                color = colors.danger,
                fontSize = 12.sp
            )
        }
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = colors.border)
        Spacer(Modifier.height(4.dp))
        Column(
            modifier = Modifier
                .heightIn(max = 390.dp)
                .verticalScroll(rememberScrollState())
        ) {
            request.entries.forEachIndexed { index, entry ->
                val result = results?.getOrNull(index)
                PropertyRow(
                    side = request.side,
                    entry = entry,
                    basePath = request.basePath,
                    result = result,
                    scanning = scanning,
                    cancelled = cancelled
                )
                if (index != request.entries.lastIndex) {
                    HorizontalDivider(color = colors.border)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (scanning) {
                PfButton(
                    text = "Cancel scan",
                    onClick = {
                        scanJob?.cancel()
                        scanning = false
                        cancelled = true
                    },
                    style = PfButtonStyle.SECONDARY
                )
                Spacer(Modifier.width(8.dp))
            }
            PfButton(
                text = "Close",
                onClick = onDismiss,
                style = PfButtonStyle.PRIMARY
            )
        }
    }
}

@Composable
private fun PropertyRow(
    side: PaneSide,
    entry: FileEntry,
    basePath: String,
    result: PropertyScanResult?,
    scanning: Boolean,
    cancelled: Boolean
) {
    val colors = PfTheme.colors
    val local = side == PaneSide.LOCAL
    val fullPath = if (basePath.isBlank()) {
        entry.name
    } else {
        basePath.trimEnd('/') + "/" + entry.name
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = entry.name,
                color = colors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (entry.isDirectory) "Folder" else "File",
                color = colors.textMuted,
                fontSize = 11.sp
            )
        }
        Spacer(Modifier.height(3.dp))
        PropertyLine(if (local) "Location: Local · $basePath" else "Location: Remote · $basePath")
        PropertyLine("Full path: $fullPath")
        PropertyLine("Modified: ${formatDate(entry.modified)}")
        if (!local) {
            PropertyLine(
                "Permissions: ${entry.permission.ifBlank { "—" }}  ·  Owner: ${entry.owner.ifBlank { "—" }}"
            )
        }
        PropertyTotals(entry, result, scanning, cancelled)
    }
}

@Composable
private fun PropertyTotals(
    entry: FileEntry,
    result: PropertyScanResult?,
    scanning: Boolean,
    cancelled: Boolean
) {
    val colors = PfTheme.colors
    val text = when {
        !entry.isDirectory -> {
            val bytes = result?.bytes ?: entry.size
            "Total size: ${formatSize(bytes)}  ·  1 file, 0 folders"
        }
        result?.error != null -> "Could not calculate totals: ${result?.error}"
        result != null -> "Total size: ${formatSize(result.bytes)}  ·  " +
            "${result.files} ${if (result.files == 1L) "file" else "files"}, " +
            "${result.folders} ${if (result.folders == 1L) "folder" else "folders"}"
        cancelled -> "Folder totals cancelled"
        scanning -> "Scanning totals…"
        else -> "Folder totals unavailable"
    }
    val color = when {
        result?.error != null -> colors.danger
        scanning || cancelled -> colors.textMuted
        else -> colors.textSecondary
    }
    Text(
        text = text,
        color = color,
        fontSize = 12.sp,
        lineHeight = 17.sp
    )
}

@Composable
private fun PropertyLine(text: String) {
    val colors = PfTheme.colors
    Text(
        text = text,
        color = colors.textSecondary,
        fontSize = 12.sp,
        lineHeight = 17.sp
    )
}
