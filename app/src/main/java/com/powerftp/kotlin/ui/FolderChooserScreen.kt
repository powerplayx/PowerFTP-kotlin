package com.powerftp.kotlin.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerftp.kotlin.R
import com.powerftp.kotlin.app.AppScreen
import com.powerftp.kotlin.app.AppViewModel
import com.powerftp.kotlin.app.PaneSide
import com.powerftp.kotlin.core.FileEntry
import com.powerftp.kotlin.core.FtpPaths
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun FolderChooserScreen(vm: AppViewModel, side: PaneSide) {
    val colors = PfTheme.colors
    val tv = LocalTvMode.current
    val local = side == PaneSide.LOCAL
    val scope = rememberCoroutineScope()
    val initialFocus = remember { FocusRequester() }
    var localCurrent by remember { mutableStateOf(if (local) vm.currentLocal else null) }
    var remoteCurrent by remember { mutableStateOf(if (local) "/" else vm.remotePath) }
    var entries by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reloadSerial by remember { mutableStateOf(0) }

    val localParent = remember(localCurrent) {
        try { localCurrent?.parentDirectory() } catch (_: Exception) { null }
    }
    val canSelect = !loading && loadError == null && (if (local) localCurrent != null else vm.isConnected)
    val canGoUp = if (local) localParent != null else remoteCurrent != "/"
    val currentPath = if (local) localCurrent?.displayPath ?: "Not available" else remoteCurrent

    BackHandler { vm.go(AppScreen.Main) }
    LaunchedEffect(local, localCurrent, remoteCurrent, reloadSerial, vm.showHiddenFiles) {
        loading = true
        loadError = null
        val result: Result<List<FileEntry>> = withContext(Dispatchers.IO) {
            if (local) {
                val fs = localCurrent
                if (fs == null) Result.failure(IOException("The local folder is not available."))
                else runCatching { fs.listEntries() }
            } else {
                vm.listRemoteForChooser(remoteCurrent)
            }
        }
        result.onSuccess { list ->
            entries = list
                .filter { it.isDirectory && (vm.showHiddenFiles || !it.isHidden) }
                .sortedBy { it.name.lowercase() }
        }.onFailure { error ->
            entries = emptyList()
            loadError = error.message?.takeIf { it.isNotBlank() } ?: "Could not read this folder."
        }
        loading = false
    }
    LaunchedEffect(canSelect) {
        if (tv) {
            delay(140)
            runCatching { initialFocus.requestFocus() }
        }
    }

    fun goUp() {
        if (local) {
            if (localParent != null) localCurrent = localParent
        } else {
            if (remoteCurrent != "/") remoteCurrent = FtpPaths.getParentRemoteDirectory(remoteCurrent)
        }
    }

    fun into(entry: FileEntry) {
        if (local) {
            val fs = localCurrent ?: return
            scope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { fs.childDirectory(entry.name) } }
                result.onSuccess { localCurrent = it }.onFailure { error ->
                    loadError = error.message?.takeIf { it.isNotBlank() } ?: "Could not open the folder."
                }
            }
        } else {
            remoteCurrent = FtpPaths.combineRemoteDirectory(remoteCurrent, entry.name)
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
                title = if (local) "Choose local folder" else "Choose remote folder",
                subtitle = if (local) "Pick a folder to open in the local pane." else "Pick a folder to open in the remote pane.",
                onBack = { vm.go(AppScreen.Main) }
            )
            Spacer(Modifier.height(6.dp))
            PfCard(Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.fillMaxSize().padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PfIconButton(
                            icon = R.drawable.ic_arrow_up,
                            contentDescription = "Parent folder",
                            onClick = { goUp() },
                            enabled = canGoUp
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.surfaceAlt)
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = currentPath,
                                color = colors.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    HorizontalDivider(color = colors.border)
                    Spacer(Modifier.height(2.dp))
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when {
                            loading && entries.isEmpty() -> {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(
                                        color = colors.accent,
                                        strokeWidth = 3.dp,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                            loadError != null -> {
                                Column(
                                    modifier = Modifier.fillMaxSize().padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    PfIcon(
                                        R.drawable.ic_folder,
                                        null,
                                        Modifier.size(30.dp),
                                        colors.textMuted.copy(alpha = 0.6f)
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        text = loadError ?: "Could not read this folder.",
                                        color = colors.danger,
                                        fontSize = 13.sp,
                                        textAlign = TextAlign.Center,
                                        lineHeight = 18.sp
                                    )
                                }
                            }
                            entries.isEmpty() -> {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        "No subfolders.",
                                        color = colors.textSecondary,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                            else -> {
                                LazyColumn(Modifier.fillMaxSize()) {
                                    itemsIndexed(entries, key = { _, entry -> entry.name }) { _, entry ->
                                        PfOptionRow(
                                            text = entry.name,
                                            icon = R.drawable.ic_folder,
                                            onClick = { into(entry) }
                                        )
                                    }
                                }
                            }
                        }
                        if (loading && entries.isNotEmpty()) {
                            PfProgressBar(
                                progress = null,
                                modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth()
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                PfButton(
                    text = "Cancel",
                    onClick = { vm.go(AppScreen.Main) },
                    style = PfButtonStyle.SECONDARY,
                    modifier = if (!canSelect) Modifier.focusRequester(initialFocus) else Modifier
                )
                Spacer(Modifier.width(8.dp))
                PfButton(
                    text = "Select folder",
                    onClick = {
                        if (local) {
                            localCurrent?.let { vm.chooseLocalFolder(it) }
                        } else {
                            vm.chooseRemoteFolder(remoteCurrent)
                        }
                    },
                    icon = R.drawable.ic_check,
                    style = PfButtonStyle.PRIMARY,
                    enabled = canSelect,
                    modifier = if (canSelect) Modifier.focusRequester(initialFocus) else Modifier
                )
            }
        }
    }
}
