package com.powerftp.kotlin.ui

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerftp.kotlin.R
import com.powerftp.kotlin.app.AppScreen
import com.powerftp.kotlin.app.AppViewModel
import com.powerftp.kotlin.app.LocalTransferAction
import com.powerftp.kotlin.app.PaneSide
import com.powerftp.kotlin.core.FileEntry
import com.powerftp.kotlin.core.MountedPlace
import com.powerftp.kotlin.core.PANE_MODE_LOCAL
import com.powerftp.kotlin.core.PANE_MODE_OPTIONS
import com.powerftp.kotlin.core.PANE_MODE_REMOTE
import com.powerftp.kotlin.core.TransferStatus
import com.powerftp.kotlin.core.normalizeUnixMode
import com.powerftp.kotlin.core.paneModeDisplayName
import com.powerftp.kotlin.core.transferBatchProgress
import kotlinx.coroutines.delay

private data class TextPrompt(
    val title: String,
    val message: String?,
    val label: String,
    val initial: String = "",
    val confirmLabel: String,
    val onConfirm: (String) -> Unit
)

@Composable
fun MainScreen(vm: AppViewModel, onAddFolder: () -> Unit) {
    val colors = PfTheme.colors
    val tv = LocalTvMode.current
    val initialFocus = remember { FocusRequester() }
    var showPlaces by remember { mutableStateOf(false) }
    var paneMenuSide by remember { mutableStateOf<PaneSide?>(null) }
    var activePane by remember { mutableStateOf(PaneSide.LOCAL) }
    var textPrompt by remember { mutableStateOf<TextPrompt?>(null) }
    var permissionTargets by remember { mutableStateOf<List<FileEntry>?>(null) }
    var propertiesRequest by remember { mutableStateOf<PropertiesRequest?>(null) }

    LaunchedEffect(Unit) {
        if (tv) {
            delay(160)
            runCatching { initialFocus.requestFocus() }
        }
    }
    LaunchedEffect(vm.paneMode) {
        when (vm.paneMode) {
            PANE_MODE_LOCAL -> activePane = PaneSide.LOCAL
            PANE_MODE_REMOTE -> activePane = PaneSide.REMOTE
            else -> Unit
        }
    }

    fun newFolderPrompt(side: PaneSide) {
        val local = side == PaneSide.LOCAL
        textPrompt = TextPrompt(
            title = if (local) "New local folder" else "New remote folder",
            message = null,
            label = "Folder name",
            confirmLabel = "Create",
            onConfirm = { name ->
                textPrompt = null
                if (local) vm.localNewFolder(name) else vm.remoteNewFolder(name)
            }
        )
    }

    fun renamePrompt(side: PaneSide) {
        val local = side == PaneSide.LOCAL
        val target = if (local) vm.localRenameTarget() else vm.remoteRenameTarget()
        if (target == null) {
            val multiple = if (local) vm.localChecked.size > 1 else vm.remoteChecked.size > 1
            vm.setStatus(
                if (multiple) "Select a single item to rename."
                else "Highlight or check one item to rename.",
                true
            )
            return
        }
        textPrompt = TextPrompt(
            title = if (local) "Rename local item" else "Rename remote item",
            message = "Current name: ${target.name}",
            label = "New name",
            initial = target.name,
            confirmLabel = "Rename",
            onConfirm = { newName ->
                textPrompt = null
                if (local) vm.localRename(target.name, newName) else vm.remoteRename(target.name, newName)
            }
        )
    }

    fun deletePrompt(side: PaneSide) {
        if (side == PaneSide.LOCAL) vm.requestDeleteLocal() else vm.requestDeleteRemote()
    }

    fun permissionsPrompt() {
        val targets = vm.remoteSelectionEntries()
        if (targets.isEmpty()) {
            vm.setStatus("Highlight or check one or more remote items to change permissions.", true)
            return
        }
        permissionTargets = targets
    }

    fun propertiesPrompt(side: PaneSide) {
        val local = side == PaneSide.LOCAL
        val targets = if (local) vm.localSelectionEntries() else vm.remoteSelectionEntries()
        if (targets.isEmpty()) {
            vm.setStatus(
                "Highlight or check one or more ${if (local) "local" else "remote"} items to view properties.",
                true
            )
            return
        }
        val basePath = if (local) vm.currentLocal?.displayPath.orEmpty() else vm.remotePath
        propertiesRequest = PropertiesRequest(side, targets, basePath)
    }

    fun localTransferPrompt(move: Boolean) {
        val entries = vm.localSelectionEntries()
        if (entries.isEmpty()) {
            vm.setStatus("Highlight or check one or more local items to copy or move.", true)
            return
        }
        vm.go(
            AppScreen.FolderChooser(
                PaneSide.LOCAL,
                LocalTransferAction(entries.map { it.name }, move)
            )
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyUp && event.key == Key.Menu) {
                    paneMenuSide = activePane
                    true
                } else {
                    false
                }
            }
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding()
                .padding(horizontal = if (tv) 22.dp else 12.dp, vertical = 8.dp)
        ) {
            val wideHeader = maxWidth >= 900.dp
            val portrait = LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT
            val wideBody = !portrait && maxWidth >= 840.dp
            val localVisible = vm.paneMode != PANE_MODE_REMOTE
            val remoteVisible = vm.paneMode != PANE_MODE_LOCAL
            Column(Modifier.fillMaxSize()) {
                MainHeader(vm, wideHeader, initialFocus)
                Spacer(Modifier.height(8.dp))
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (wideBody) {
                        Row(Modifier.fillMaxSize()) {
                            if (localVisible) {
                                FilePaneCard(
                                    vm = vm,
                                    side = PaneSide.LOCAL,
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                    onActivate = { activePane = PaneSide.LOCAL },
                                    onMenu = { activePane = PaneSide.LOCAL; paneMenuSide = PaneSide.LOCAL },
                                    onNewFolder = { newFolderPrompt(PaneSide.LOCAL) },
                                    onRename = { renamePrompt(PaneSide.LOCAL) },
                                    onDelete = { deletePrompt(PaneSide.LOCAL) },
                                    onChooseFolder = { showPlaces = true }
                                )
                            }
                            if (localVisible && remoteVisible) {
                                Spacer(Modifier.width(8.dp))
                            }
                            if (remoteVisible) {
                                FilePaneCard(
                                    vm = vm,
                                    side = PaneSide.REMOTE,
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                    onActivate = { activePane = PaneSide.REMOTE },
                                    onMenu = { activePane = PaneSide.REMOTE; paneMenuSide = PaneSide.REMOTE },
                                    onNewFolder = { newFolderPrompt(PaneSide.REMOTE) },
                                    onRename = { renamePrompt(PaneSide.REMOTE) },
                                    onDelete = { deletePrompt(PaneSide.REMOTE) },
                                    onChooseFolder = {}
                                )
                            }
                        }
                    } else {
                        when {
                            localVisible && remoteVisible -> {
                                Column(Modifier.fillMaxSize()) {
                                    FilePaneCard(
                                        vm = vm,
                                        side = PaneSide.REMOTE,
                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                        onActivate = { activePane = PaneSide.REMOTE },
                                        onMenu = { activePane = PaneSide.REMOTE; paneMenuSide = PaneSide.REMOTE },
                                        onNewFolder = { newFolderPrompt(PaneSide.REMOTE) },
                                        onRename = { renamePrompt(PaneSide.REMOTE) },
                                        onDelete = { deletePrompt(PaneSide.REMOTE) },
                                        onChooseFolder = {}
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    FilePaneCard(
                                        vm = vm,
                                        side = PaneSide.LOCAL,
                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                        onActivate = { activePane = PaneSide.LOCAL },
                                        onMenu = { activePane = PaneSide.LOCAL; paneMenuSide = PaneSide.LOCAL },
                                        onNewFolder = { newFolderPrompt(PaneSide.LOCAL) },
                                        onRename = { renamePrompt(PaneSide.LOCAL) },
                                        onDelete = { deletePrompt(PaneSide.LOCAL) },
                                        onChooseFolder = { showPlaces = true }
                                    )
                                }
                            }
                            remoteVisible -> FilePaneCard(
                                vm = vm,
                                side = PaneSide.REMOTE,
                                modifier = Modifier.fillMaxSize(),
                                onActivate = { activePane = PaneSide.REMOTE },
                                onMenu = { activePane = PaneSide.REMOTE; paneMenuSide = PaneSide.REMOTE },
                                onNewFolder = { newFolderPrompt(PaneSide.REMOTE) },
                                onRename = { renamePrompt(PaneSide.REMOTE) },
                                onDelete = { deletePrompt(PaneSide.REMOTE) },
                                onChooseFolder = {}
                            )
                            else -> FilePaneCard(
                                vm = vm,
                                side = PaneSide.LOCAL,
                                modifier = Modifier.fillMaxSize(),
                                onActivate = { activePane = PaneSide.LOCAL },
                                onMenu = { activePane = PaneSide.LOCAL; paneMenuSide = PaneSide.LOCAL },
                                onNewFolder = { newFolderPrompt(PaneSide.LOCAL) },
                                onRename = { renamePrompt(PaneSide.LOCAL) },
                                onDelete = { deletePrompt(PaneSide.LOCAL) },
                                onChooseFolder = { showPlaces = true }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                StatusBar(vm)
            }
        }

        if (showPlaces) {
            PlacesDialog(
                vm = vm,
                onDismiss = { showPlaces = false },
                onAddFolder = {
                    showPlaces = false
                    onAddFolder()
                }
            )
        }

        paneMenuSide?.let { side ->
            val local = side == PaneSide.LOCAL
            val options = mutableListOf(
                PfOption("Select all", R.drawable.ic_check) {
                    if (local) vm.toggleLocalAll() else vm.toggleRemoteAll()
                },
                PfOption("Unselect", R.drawable.ic_close) {
                    if (local) vm.clearLocalSelection() else vm.clearRemoteSelection()
                },
                PfOption("Reverse selection", R.drawable.ic_sort) {
                    if (local) vm.reverseLocalSelection() else vm.reverseRemoteSelection()
                },
                PfOption("Folder tree", R.drawable.ic_folder) {
                    vm.go(AppScreen.FolderChooser(side))
                },
                PfOption("Properties", R.drawable.ic_info) { propertiesPrompt(side) },
                PfOption("Reset columns", R.drawable.ic_sort) {
                    vm.resetColumnWidths(side)
                },
                PfOption("New folder", R.drawable.ic_plus) { newFolderPrompt(side) },
                PfOption("Rename", R.drawable.ic_edit) { renamePrompt(side) }
            )
            if (local) {
                options.add(PfOption("Copy to…", R.drawable.ic_file) { localTransferPrompt(move = false) })
                options.add(PfOption("Move to…", R.drawable.ic_arrow_forward) { localTransferPrompt(move = true) })
            }
            if (!local) {
                options.add(
                    PfOption("Set permissions", R.drawable.ic_edit) {
                        activePane = PaneSide.REMOTE
                        permissionsPrompt()
                    }
                )
            }
            options.add(PfOption("Delete", R.drawable.ic_delete, destructive = true) { deletePrompt(side) })
            options.add(
                PfOption("Refresh", R.drawable.ic_refresh) {
                    if (local) vm.localRefresh() else vm.remoteRefresh()
                }
            )
            PfOptionDialog(
                title = if (local) "Local pane" else "Remote pane",
                options = options,
                onDismiss = { paneMenuSide = null }
            )
        }

        textPrompt?.let { prompt ->
            PfTextPromptDialog(
                title = prompt.title,
                message = prompt.message,
                label = prompt.label,
                initial = prompt.initial,
                confirmLabel = prompt.confirmLabel,
                onConfirm = prompt.onConfirm,
                onDismiss = { textPrompt = null }
            )
        }

        permissionTargets?.let { targets ->
            RemotePermissionsDialog(
                targets = targets,
                onDismiss = { permissionTargets = null },
                onApply = { mode, recursive ->
                    permissionTargets = null
                    vm.remoteSetPermissions(targets, mode, recursive)
                }
            )
        }

        propertiesRequest?.let { request ->
            PropertiesDialog(
                vm = vm,
                request = request,
                onDismiss = { propertiesRequest = null }
            )
        }
    }
}

@Composable
private fun RemotePermissionsDialog(
    targets: List<FileEntry>,
    onDismiss: () -> Unit,
    onApply: (String, Boolean) -> Unit
) {
    val colors = PfTheme.colors
    var mode by remember { mutableStateOf("755") }
    var recursive by remember { mutableStateOf(false) }
    val normalized = normalizeUnixMode(mode)
    val names = targets.take(4).joinToString(", ") { it.name } +
        if (targets.size > 4) " and ${targets.size - 4} more" else ""
    PfDialogCard(onDismiss = onDismiss) {
        Text(
            text = "Set remote permissions",
            color = colors.textPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Target: $names",
            color = colors.textSecondary,
            fontSize = 13.sp,
            lineHeight = 19.sp
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = "Unix mode (octal)",
            color = colors.textSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(6.dp))
        PfTextField(
            value = mode,
            onValueChange = { value -> mode = value.filter { it in '0'..'7' }.take(4) },
            modifier = Modifier.fillMaxWidth(),
            placeholder = "755",
            fontSize = 16.sp,
            keyboardType = KeyboardType.Number
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (normalized != null) {
                "Sends SITE CHMOD $normalized. 755 = owner read/write/execute, group and others read/execute."
            } else {
                "Enter three or four octal digits, for example 755 or 0755."
            },
            color = if (normalized != null) colors.textMuted else colors.danger,
            fontSize = 11.sp,
            lineHeight = 16.sp
        )
        Spacer(Modifier.height(12.dp))
        PfToggle(
            label = "Also apply to every item inside folders",
            checked = recursive,
            onChange = { recursive = it },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            PfButton(text = "Cancel", onClick = onDismiss, style = PfButtonStyle.SECONDARY)
            Spacer(Modifier.width(10.dp))
            PfButton(
                text = "Apply",
                onClick = { normalized?.let { onApply(it, recursive) } },
                style = PfButtonStyle.PRIMARY,
                enabled = normalized != null
            )
        }
    }
}

@Composable
private fun PaneModeSelector(vm: AppViewModel, compact: Boolean) {
    val colors = PfTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp)
    ) {
        if (!compact) {
            Text(
                text = "Panes",
                color = colors.textMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        PfComboBox(
            options = PANE_MODE_OPTIONS.map { paneModeDisplayName(it) },
            selectedIndex = PANE_MODE_OPTIONS.indexOf(vm.paneMode).coerceAtLeast(0),
            onSelected = { index -> vm.setPaneModeChoice(PANE_MODE_OPTIONS[index]) },
            compact = compact,
            contentDescription = "Pane layout"
        )
    }
}

@Composable
private fun MainHeader(
    vm: AppViewModel,
    wide: Boolean,
    initialFocus: FocusRequester
) {
    val colors = PfTheme.colors
    if (wide) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Brand(compact = false)
            Spacer(Modifier.width(4.dp))
            SiteSelectorButton(
                vm = vm,
                modifier = Modifier.weight(1f),
                focusRequester = initialFocus,
                wide = true
            )
            PfButton(
                text = if (vm.isConnected) "Disconnect" else if (vm.connecting) "Connecting…" else "Connect",
                onClick = { if (vm.isConnected) vm.disconnect() else vm.connect() },
                icon = if (vm.isConnected) R.drawable.ic_close else null,
                style = if (vm.isConnected) PfButtonStyle.SECONDARY else PfButtonStyle.PRIMARY,
                enabled = !vm.connecting
            )
            PfButton(
                text = "Sites",
                onClick = { vm.go(AppScreen.Sites) },
                icon = R.drawable.ic_sites,
                style = PfButtonStyle.SECONDARY
            )
            PfButton(
                text = "Serve",
                onClick = { vm.go(AppScreen.Serve) },
                icon = R.drawable.ic_sites,
                style = PfButtonStyle.SECONDARY
            )
            PfButton(
                text = "Compare",
                onClick = { vm.startCompare() },
                icon = R.drawable.ic_compare,
                style = PfButtonStyle.SECONDARY,
                enabled = vm.isConnected && vm.currentLocal != null
            )
            PaneModeSelector(vm, compact = false)
            PfIconButton(
                icon = R.drawable.ic_settings,
                contentDescription = "Settings",
                onClick = { vm.go(AppScreen.Settings) }
            )
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Brand(compact = true)
                Spacer(Modifier.width(2.dp))
                Spacer(Modifier.weight(1f))
                PfIconButton(
                    icon = R.drawable.ic_sites,
                    contentDescription = "Serve",
                    onClick = { vm.go(AppScreen.Serve) }
                )
                PfIconButton(
                    icon = R.drawable.ic_compare,
                    contentDescription = "Compare",
                    onClick = { vm.startCompare() },
                    enabled = vm.isConnected && vm.currentLocal != null
                )
                PaneModeSelector(vm, compact = true)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                SiteSelectorButton(
                    vm = vm,
                    modifier = Modifier.weight(1f),
                    focusRequester = initialFocus,
                    wide = false
                )
                PfButton(
                    text = if (vm.isConnected) "Disconnect" else if (vm.connecting) "Connecting…" else "Connect",
                    onClick = { if (vm.isConnected) vm.disconnect() else vm.connect() },
                    style = if (vm.isConnected) PfButtonStyle.SECONDARY else PfButtonStyle.PRIMARY,
                    compact = true,
                    enabled = !vm.connecting
                )
                PfIconButton(
                    icon = R.drawable.ic_sites,
                    contentDescription = "Saved sites",
                    onClick = { vm.go(AppScreen.Sites) }
                )
                PfIconButton(
                    icon = R.drawable.ic_settings,
                    contentDescription = "Settings",
                    onClick = { vm.go(AppScreen.Settings) }
                )
            }
        }

    }
}

@Composable
private fun Brand(compact: Boolean) {
    val colors = PfTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        BrandMark(if (compact) 32.dp else 40.dp)
        Spacer(Modifier.width(if (compact) 8.dp else 10.dp))
        Column {
            Text(
                text = "PowerFTP",
                color = colors.textPrimary,
                fontSize = if (compact) 19.sp else 22.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            if (!compact) {
                Text(
                    text = "Kotlin · dual-pane FTP client",
                    color = colors.textSecondary,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun BrandMark(size: Dp) {
    val colors = PfTheme.colors
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(11.dp))
            .background(colors.accent),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PfIcon(R.drawable.ic_arrow_up, null, Modifier.size(size * 0.42f), colors.onAccent)
            PfIcon(R.drawable.ic_arrow_down, null, Modifier.size(size * 0.42f), colors.onAccent)
        }
    }
}

@Composable
private fun SiteSelectorButton(
    vm: AppViewModel,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester?,
    wide: Boolean
) {
    val colors = PfTheme.colors
    var focused by remember { mutableStateOf(false) }
    val site = vm.selectedSite
    val shape = RoundedCornerShape(11.dp)
    var base = modifier
    if (focusRequester != null) base = base.focusRequester(focusRequester)
    Row(
        modifier = base
            .heightIn(min = if (wide) 46.dp else 40.dp)
            .clip(shape)
            .background(if (focused) colors.surfaceRaised else colors.surfaceAlt)
            .border(
                if (focused) 2.dp else 1.dp,
                if (focused) colors.focus else colors.borderStrong,
                shape
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(role = Role.Button) { vm.go(AppScreen.Sites) }
            .semantics { contentDescription = "Saved sites" }
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PfIcon(R.drawable.ic_sites, null, Modifier.size(if (wide) 20.dp else 18.dp), colors.accent)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = site?.name?.ifBlank { site.host } ?: "Add a site",
                color = if (site == null) colors.textSecondary else colors.textPrimary,
                fontSize = if (wide) 13.sp else 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (wide) {
                Text(
                    text = if (site != null) "${site.protocolLabel} · ${site.endpointLabel}" else "Save a server to connect",
                    color = colors.textSecondary,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        PfIcon(R.drawable.ic_chevron_down, null, Modifier.size(16.dp), colors.textMuted)
    }
}

@Composable
private fun StatusBar(vm: AppViewModel) {
    val colors = PfTheme.colors
    val jobs by vm.queueJobs.collectAsState()
    val activeCount = jobs.count { it.status == TransferStatus.QUEUED || it.status == TransferStatus.RUNNING }
    val running = jobs.firstOrNull { it.status == TransferStatus.RUNNING }
    val batch = transferBatchProgress(jobs)
    val latestBatchJobs = if (batch == null) emptyList() else jobs.filter { it.batchId == batch.batchId }
    val showBatchFiles = batch != null &&
        (batch.totalFiles > 1 || latestBatchJobs.any { it.isDirectory } || !batch.filesKnown)
    val batchText = batch?.let { progress ->
        when {
            !progress.filesKnown ->
                if (progress.filesDone > 0) "Files ${progress.filesDone} done · counting…"
                else "Counting files…"
            else -> "Files ${progress.filesDone}/${progress.totalFiles} · ${progress.remainingFiles ?: 0} left"
        }
    }.orEmpty()
    val progressText = running?.let { job ->
        val action = if (job.isUpload) "Uploading" else "Downloading"
        val jobText = if (job.isDirectory || job.totalBytes <= 0) {
            val current = job.currentItem.takeIf { it.isNotBlank() }
            "$action ${job.displayName}" + if (current != null) " · $current" else ""
        } else {
            val percent = job.percent
            if (percent != null) "$percent% · $action ${job.displayName}"
            else "$action ${job.displayName}"
        }
        if (showBatchFiles) "$batchText · $jobText" else jobText
    }
    val runningProgress = running?.let { job ->
        if (job.isDirectory) job.fileProgress else job.progress
    }
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .clip(shape)
            .background(colors.surface)
            .border(1.dp, colors.border, shape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(
                    when {
                        vm.isConnected -> colors.success
                        vm.statusIsError -> colors.danger
                        else -> colors.textMuted
                    }
                )
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = progressText ?: vm.statusMessage.ifBlank { "Ready." },
            modifier = Modifier.weight(1f),
            color = when {
                vm.statusIsError -> colors.danger
                running != null -> colors.textPrimary
                else -> colors.textSecondary
            },
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (running != null) {
            Spacer(Modifier.width(8.dp))
            PfProgressBar(progress = runningProgress, modifier = Modifier.width(72.dp), height = 6.dp)
        }
        Spacer(Modifier.width(8.dp))
        PfButton(
            text = if (activeCount > 0) "Queue ($activeCount)" else "Queue",
            onClick = { vm.go(AppScreen.Queue) },
            icon = R.drawable.ic_queue,
            style = PfButtonStyle.SECONDARY,
            compact = true
        )
    }
}

@Composable
private fun PlacesDialog(
    vm: AppViewModel,
    onDismiss: () -> Unit,
    onAddFolder: () -> Unit
) {
    val colors = PfTheme.colors
    val tv = LocalTvMode.current
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (tv) {
            delay(90)
            runCatching { firstFocus.requestFocus() }
        }
    }
    PfDialogCard(onDismiss = onDismiss, maxWidth = 600.dp) {
        Text("Local places", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(
            "App storage is always available. Device storage opens internal shared storage and becomes the local start location when All files access is granted. You can also mount a device folder with the system picker.",
            color = colors.textSecondary,
            fontSize = 12.sp,
            lineHeight = 17.sp
        )
        Spacer(Modifier.height(10.dp))
        Column(
            modifier = Modifier
                .heightIn(max = 330.dp)
                .verticalScroll(rememberScrollState())
        ) {
            PfOptionRow(
                text = "App storage",
                icon = R.drawable.ic_folder,
                onClick = {
                    vm.navigateToDefaultLocal()
                    onDismiss()
                },
                modifier = Modifier.focusRequester(firstFocus)
            )
            Text(
                text = vm.appRootPath(),
                color = colors.textMuted,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 42.dp, end = 8.dp, bottom = 4.dp)
            )
            PfOptionRow(
                text = "Device storage",
                icon = R.drawable.ic_sites,
                onClick = {
                    vm.openDeviceStorage()
                    onDismiss()
                }
            )
            Text(
                text = vm.deviceStoragePath(),
                color = colors.textMuted,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 42.dp, end = 8.dp, bottom = 4.dp)
            )
            vm.mountedPlaces.forEach { place ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PfOptionRow(
                        text = place.name,
                        icon = R.drawable.ic_folder,
                        onClick = {
                            vm.navigateToMounted(place)
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f)
                    )
                    PfIconButton(
                        icon = R.drawable.ic_close,
                        contentDescription = "Unmount ${place.name}",
                        onClick = { vm.removeMounted(place) },
                        size = 36.dp
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PfButton(
                text = "Add device folder…",
                onClick = {
                    onDismiss()
                    onAddFolder()
                },
                icon = R.drawable.ic_plus,
                style = PfButtonStyle.SECONDARY,
                compact = true
            )
            Spacer(Modifier.weight(1f))
            PfButton(text = "Close", onClick = onDismiss, style = PfButtonStyle.GHOST, compact = true)
        }
    }
}
