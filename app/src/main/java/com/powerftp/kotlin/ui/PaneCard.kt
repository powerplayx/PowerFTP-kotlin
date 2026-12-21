package com.powerftp.kotlin.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import com.powerftp.kotlin.R
import com.powerftp.kotlin.app.AppViewModel
import com.powerftp.kotlin.app.PaneSide
import com.powerftp.kotlin.core.ColumnWidths
import com.powerftp.kotlin.core.FileEntry
import com.powerftp.kotlin.core.FileLocalFs
import com.powerftp.kotlin.core.SortField
import com.powerftp.kotlin.core.SortOrder
import com.powerftp.kotlin.core.activeTransferRowNames
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

private val PaneCheckboxArea = 40.dp
private val RowEndPadding = 4.dp
private val ColumnResizeHitWidth = 20.dp
private val ColumnHeaderHandleInset = 14.dp
private val DefaultColumnWidths = ColumnWidths()
private val MinimumColumnWidths = ColumnWidths(
    name = 80f,
    extension = 48f,
    permission = 56f,
    owner = 40f,
    size = 42f,
    modified = 54f
)

private enum class PaneColumn { NAME, EXTENSION, PERMISSION, OWNER, SIZE, MODIFIED }

private fun PaneColumn.label(): String = when (this) {
    PaneColumn.NAME -> "Name"
    PaneColumn.EXTENSION -> "File Extension"
    PaneColumn.PERMISSION -> "Permission"
    PaneColumn.OWNER -> "Owner"
    PaneColumn.SIZE -> "Size"
    PaneColumn.MODIFIED -> "Modified"
}

private fun ColumnWidths.sanitized(): ColumnWidths = ColumnWidths(
    name = name.coerceAtLeast(MinimumColumnWidths.name),
    extension = extension.coerceAtLeast(MinimumColumnWidths.extension),
    permission = permission.coerceAtLeast(MinimumColumnWidths.permission),
    owner = owner.coerceAtLeast(MinimumColumnWidths.owner),
    size = size.coerceAtLeast(MinimumColumnWidths.size),
    modified = modified.coerceAtLeast(MinimumColumnWidths.modified)
)

private fun ColumnWidths.widthOf(column: PaneColumn): Float = when (column) {
    PaneColumn.NAME -> name
    PaneColumn.EXTENSION -> extension
    PaneColumn.PERMISSION -> permission
    PaneColumn.OWNER -> owner
    PaneColumn.SIZE -> size
    PaneColumn.MODIFIED -> modified
}

private fun ColumnWidths.withWidth(column: PaneColumn, value: Float): ColumnWidths = when (column) {
    PaneColumn.NAME -> copy(name = value)
    PaneColumn.EXTENSION -> copy(extension = value)
    PaneColumn.PERMISSION -> copy(permission = value)
    PaneColumn.OWNER -> copy(owner = value)
    PaneColumn.SIZE -> copy(size = value)
    PaneColumn.MODIFIED -> copy(modified = value)
}

private fun PaneColumn.minimumWidth(): Float = when (this) {
    PaneColumn.NAME -> MinimumColumnWidths.name
    PaneColumn.EXTENSION -> MinimumColumnWidths.extension
    PaneColumn.PERMISSION -> MinimumColumnWidths.permission
    PaneColumn.OWNER -> MinimumColumnWidths.owner
    PaneColumn.SIZE -> MinimumColumnWidths.size
    PaneColumn.MODIFIED -> MinimumColumnWidths.modified
}

@Composable
fun FilePaneCard(
    vm: AppViewModel,
    side: PaneSide,
    modifier: Modifier = Modifier,
    onActivate: () -> Unit,
    onMenu: () -> Unit,
    onNewFolder: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onChooseFolder: () -> Unit
) {
    val colors = PfTheme.colors
    val tv = LocalTvMode.current
    val local = side == PaneSide.LOCAL
    val entries = if (local) vm.localSorted else vm.remoteSorted
    val filterQuery = if (local) vm.localFilter else vm.remoteFilter
    val totalEntries = if (local) vm.localEntries.size else vm.remoteEntries.size
    val isFiltering = filterQuery.trim().isNotEmpty()
    val totalWord = if (totalEntries == 1) "item" else "items"
    val countText = if (isFiltering) {
        "${entries.size} of $totalEntries $totalWord"
    } else {
        "${entries.size} item${if (entries.size == 1) "" else "s"}"
    }
    val checked = if (local) vm.localChecked else vm.remoteChecked
    val highlighted = if (local) vm.localHighlight else vm.remoteHighlight
    val sort = if (local) vm.localSort else vm.remoteSort
    val loading = if (local) vm.localLoading else vm.remoteLoading
    val connected = if (local) true else vm.isConnected
    val connecting = if (local) false else vm.connecting
    val queueJobs by vm.queueJobs.collectAsState()
    val transferPanePath = if (local) vm.currentLocal?.displayPath.orEmpty() else vm.remotePath
    val transferActiveNames = remember(entries, transferPanePath, local, queueJobs) {
        activeTransferRowNames(entries, transferPanePath, local, queueJobs)
    }
    val pathValue = if (local) vm.currentLocal?.displayPath.orEmpty() else if (connected) vm.remotePath else "Not connected"
    val pathEditable = if (local) vm.currentLocal is FileLocalFs else connected
    val allChecked = entries.isNotEmpty() && entries.all { it.name in checked }
    val targetItems = if (local) vm.localSelectionEntries() else vm.remoteSelectionEntries()
    val hasRenameTarget = if (local) vm.localRenameTarget() != null else vm.remoteRenameTarget() != null
    val clearFilter: () -> Unit = {
        onActivate()
        if (local) vm.setLocalFilterQuery("") else vm.setRemoteFilterQuery("")
    }
    val shape = RoundedCornerShape(16.dp)
    val firstRowFocus = remember(local) { FocusRequester() }
    var focusFirstRow by remember(local) { mutableStateOf(false) }
    var firstRowFocused by remember(local) { mutableStateOf(false) }
    val localParentExists = remember(vm.currentLocal) {
        try { vm.currentLocal?.parentDirectory() != null } catch (_: Exception) { false }
    }
    LaunchedEffect(focusFirstRow, loading, entries) {
        if (focusFirstRow && !loading) {
            if (entries.isNotEmpty()) {
                // The new LazyColumn rows may need a frame or two to be attached and
                // measured, especially on slower TV boxes, before focus can move.
                var attempts = 0
                while (!firstRowFocused && attempts < 24) {
                    delay(150)
                    runCatching { firstRowFocus.requestFocus() }
                    attempts++
                }
            }
            // Clear the flag only after the attempt so changing it cannot cancel this
            // effect before the focus request runs.
            focusFirstRow = false
        }
    }
    val checkAll: (Boolean) -> Unit = { onActivate(); if (local) vm.toggleLocalAll() else vm.toggleRemoteAll() }
    val toggleOne: (FileEntry) -> Unit = { entry ->
        onActivate()
        if (local) vm.toggleLocalChecked(entry.name) else vm.toggleRemoteChecked(entry.name)
    }
    val shiftClick: (FileEntry) -> Unit = { entry ->
        onActivate()
        if (local) vm.selectLocalRangeTo(entry.name) else vm.selectRemoteRangeTo(entry.name)
    }
    val ctrlClick: (FileEntry) -> Unit = { entry ->
        onActivate()
        if (local) vm.toggleLocalCheckedWithAnchor(entry.name) else vm.toggleRemoteCheckedWithAnchor(entry.name)
    }
    val highlight: (FileEntry) -> Unit = { entry ->
        onActivate()
        if (local) vm.highlightLocal(entry.name) else vm.highlightRemote(entry.name)
    }
    val primary: (FileEntry) -> Unit = { entry ->
        onActivate()
        if (tv && entry.isDirectory) {
            firstRowFocused = false
            focusFirstRow = true
        }
        if (local) vm.primaryLocalAction(entry) else vm.primaryRemoteAction(entry)
    }
    val longPress: (FileEntry) -> Unit = { entry ->
        onActivate()
        if (local) vm.highlightLocal(entry.name) else vm.highlightRemote(entry.name)
        onMenu()
    }

    Column(
        modifier = modifier
            .clip(shape)
            .background(colors.surface)
            .border(1.dp, colors.border, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (local) "LOCAL" else "REMOTE",
                    color = colors.accent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.1.sp
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (local) "Local files" else "Remote files",
                        color = colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    if (!local) {
                        Spacer(Modifier.width(8.dp))
                        if (connecting) {
                            PfPill("Connecting", colors.warning, colors.warning.copy(alpha = 0.14f))
                        } else if (connected) {
                            PfPill("Connected", colors.success, colors.success.copy(alpha = 0.14f))
                        } else {
                            PfPill("Offline", colors.textSecondary, colors.surfaceAlt)
                        }
                    }
                }
            }
            Text(
                text = countText,
                color = colors.textMuted,
                fontSize = 11.sp,
                maxLines = 1
            )
        }

        Spacer(Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            PfIconButton(
                icon = R.drawable.ic_arrow_up,
                contentDescription = if (local) "Local folder up" else "Remote folder up",
                onClick = {
                    onActivate()
                    if (local) {
                        if (localParentExists) {
                            if (tv) {
                                firstRowFocused = false
                                focusFirstRow = true
                            }
                            vm.localUp()
                        }
                    } else if (connected && vm.remotePath != "/") {
                        if (tv) {
                            firstRowFocused = false
                            focusFirstRow = true
                        }
                        vm.remoteUp()
                    }
                },
                enabled = if (local) vm.currentLocal != null && localParentExists else connected && vm.remotePath != "/",
                size = 38.dp
            )
            PfButton(
                text = if (local) "Places" else "Root",
                onClick = {
                    onActivate()
                    if (local) {
                        onChooseFolder()
                    } else {
                        if (tv) {
                            firstRowFocused = false
                            focusFirstRow = true
                        }
                        vm.remoteRoot()
                    }
                },
                icon = if (local) R.drawable.ic_folder else R.drawable.ic_sites,
                style = PfButtonStyle.SECONDARY,
                compact = true,
                enabled = if (local) true else connected
            )
            PathField(
                value = pathValue,
                editable = pathEditable,
                placeholder = if (local) "Local folder" else "/",
                onNavigate = { newPath ->
                    onActivate()
                    if (local) vm.navigateLocalToPath(newPath) else vm.navigateRemote(newPath)
                },
                modifier = Modifier.weight(1f)
            )
            PfIconButton(
                icon = R.drawable.ic_refresh,
                contentDescription = if (local) "Refresh local folder" else "Refresh remote folder",
                onClick = {
                    onActivate()
                    if (local) vm.localRefresh() else vm.remoteRefresh()
                },
                enabled = if (local) vm.currentLocal != null else connected,
                size = 38.dp
            )
        }

        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            PfTextField(
                value = filterQuery,
                onValueChange = { text ->
                    onActivate()
                    if (local) vm.setLocalFilterQuery(text) else vm.setRemoteFilterQuery(text)
                },
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { if (it.isFocused) onActivate() },
                placeholder = "Filter by name — * and ? wildcards",
                enabled = if (local) vm.currentLocal != null else connected,
                minHeight = 36.dp,
                fontSize = 12.sp
            )
            if (filterQuery.isNotEmpty()) {
                PfIconButton(
                    icon = R.drawable.ic_close,
                    contentDescription = if (local) "Clear local name filter" else "Clear remote name filter",
                    onClick = clearFilter,
                    size = 38.dp
                )
            }
        }

        Spacer(Modifier.height(4.dp))

        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val availableWidth = maxWidth
            val customWidths = (if (local) vm.localColumnWidths else vm.remoteColumnWidths)?.sanitized()
            val defaultOtherWidth = if (local) {
                DefaultColumnWidths.extension.dp + DefaultColumnWidths.size.dp + DefaultColumnWidths.modified.dp
            } else {
                DefaultColumnWidths.extension.dp + DefaultColumnWidths.permission.dp +
                    DefaultColumnWidths.owner.dp + DefaultColumnWidths.size.dp +
                    DefaultColumnWidths.modified.dp
            }
            val autoNameWidth = maxOf(
                MinimumColumnWidths.name.dp,
                availableWidth - PaneCheckboxArea - defaultOtherWidth - RowEndPadding
            )
            val widths = customWidths ?: DefaultColumnWidths.copy(name = autoNameWidth.value)
            val visibleOtherWidth = if (local) {
                widths.extension.dp + widths.size.dp + widths.modified.dp
            } else {
                widths.extension.dp + widths.permission.dp + widths.owner.dp +
                    widths.size.dp + widths.modified.dp
            }
            val tableWidth = PaneCheckboxArea + widths.name.dp + visibleOtherWidth + RowEndPadding
            val horizontalScroll = rememberScrollState()
            val startResize: () -> Unit = {
                onActivate()
                if ((if (local) vm.localColumnWidths else vm.remoteColumnWidths) == null) {
                    vm.setColumnWidths(side, widths)
                }
            }
            val resizeColumn: (PaneColumn, Float) -> Unit = { column, deltaDp ->
                val current = ((if (local) vm.localColumnWidths else vm.remoteColumnWidths) ?: widths).sanitized()
                val value = (current.widthOf(column) + deltaDp).coerceAtLeast(column.minimumWidth())
                vm.setColumnWidths(side, current.withWidth(column, value))
            }
            val endResize: () -> Unit = { vm.persistSettings() }
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().horizontalScroll(horizontalScroll)) {
                    Column(Modifier.width(tableWidth).fillMaxHeight()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().height(38.dp).padding(end = RowEndPadding),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier.width(PaneCheckboxArea).fillMaxHeight(),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                PfCheckbox(
                                    checked = allChecked,
                                    onCheckedChange = checkAll,
                                    contentDescription = if (local) "Select all local items" else "Select all remote items"
                                )
                            }
                            ResizableHeaderCell(
                                column = PaneColumn.NAME,
                                label = "Name",
                                field = SortField.NAME,
                                sort = sort,
                                width = widths.name.dp,
                                onSort = { onActivate(); if (local) vm.sortLocal(SortField.NAME) else vm.sortRemote(SortField.NAME) },
                                onResizeStart = startResize,
                                onResize = resizeColumn,
                                onResizeEnd = endResize
                            )
                            ResizableHeaderCell(
                                column = PaneColumn.EXTENSION,
                                label = "File Extension",
                                field = SortField.EXTENSION,
                                sort = sort,
                                width = widths.extension.dp,
                                onSort = { onActivate(); if (local) vm.sortLocal(SortField.EXTENSION) else vm.sortRemote(SortField.EXTENSION) },
                                onResizeStart = startResize,
                                onResize = resizeColumn,
                                onResizeEnd = endResize
                            )
                            ResizableHeaderCell(
                                column = PaneColumn.SIZE,
                                label = "Size",
                                field = SortField.SIZE,
                                sort = sort,
                                width = widths.size.dp,
                                onSort = { onActivate(); if (local) vm.sortLocal(SortField.SIZE) else vm.sortRemote(SortField.SIZE) },
                                onResizeStart = startResize,
                                onResize = resizeColumn,
                                onResizeEnd = endResize,
                                alignEnd = true
                            )
                            if (!local) {
                                ResizableHeaderCell(
                                    column = PaneColumn.PERMISSION,
                                    label = "Permission",
                                    field = SortField.PERMISSION,
                                    sort = sort,
                                    width = widths.permission.dp,
                                    onSort = { onActivate(); vm.sortRemote(SortField.PERMISSION) },
                                    onResizeStart = startResize,
                                    onResize = resizeColumn,
                                    onResizeEnd = endResize
                                )
                                ResizableHeaderCell(
                                    column = PaneColumn.OWNER,
                                    label = "Owner",
                                    field = SortField.OWNER,
                                    sort = sort,
                                    width = widths.owner.dp,
                                    onSort = { onActivate(); vm.sortRemote(SortField.OWNER) },
                                    onResizeStart = startResize,
                                    onResize = resizeColumn,
                                    onResizeEnd = endResize
                                )
                            }
                            ResizableHeaderCell(
                                column = PaneColumn.MODIFIED,
                                label = "Modified",
                                field = SortField.MODIFIED,
                                sort = sort,
                                width = widths.modified.dp,
                                onSort = { onActivate(); if (local) vm.sortLocal(SortField.MODIFIED) else vm.sortRemote(SortField.MODIFIED) },
                                onResizeStart = startResize,
                                onResize = resizeColumn,
                                onResizeEnd = endResize,
                                alignEnd = true
                            )
                        }
                        HorizontalDivider(color = colors.border, thickness = 1.dp)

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
                                entries.isEmpty() -> {
                                    EmptyPane(
                                        local = local,
                                        connected = connected,
                                        connecting = connecting,
                                        filterQuery = filterQuery,
                                        totalEntries = totalEntries,
                                        onClearFilter = clearFilter
                                    )
                                }
                                else -> {
                                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                                        itemsIndexed(entries, key = { _, entry -> entry.name }) { index, entry ->
                                            FileListRow(
                                                entry = entry,
                                                checked = entry.name in checked,
                                                highlighted = entry.name == highlighted,
                                                transferActive = entry.name in transferActiveNames,
                                                showPermission = !local,
                                                showOwner = !local,
                                                columnWidths = widths,
                                                onCheckedChange = { toggleOne(entry) },
                                                onHighlight = { highlight(entry) },
                                                onShiftClick = { shiftClick(entry) },
                                                onCtrlClick = { ctrlClick(entry) },
                                                onPrimary = { primary(entry) },
                                                onLongClick = { longPress(entry) },
                                                modifier = if (index == 0) {
                                                    Modifier
                                                        .focusRequester(firstRowFocus)
                                                        .onFocusChanged { firstRowFocused = it.isFocused }
                                                } else {
                                                    Modifier
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (loading && entries.isNotEmpty()) {
                    PfProgressBar(
                        progress = null,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(2.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            PfButton(
                text = "New folder",
                onClick = { onActivate(); onNewFolder() },
                icon = R.drawable.ic_plus,
                style = PfButtonStyle.GHOST,
                compact = true,
                enabled = if (local) vm.currentLocal != null else connected
            )
            PfButton(
                text = "Rename",
                onClick = { onActivate(); onRename() },
                icon = R.drawable.ic_edit,
                style = PfButtonStyle.GHOST,
                compact = true,
                enabled = (if (local) true else connected) && hasRenameTarget
            )
            PfButton(
                text = "Delete",
                onClick = { onActivate(); onDelete() },
                icon = R.drawable.ic_delete,
                style = PfButtonStyle.GHOST,
                compact = true,
                enabled = (if (local) true else connected) && targetItems.isNotEmpty()
            )
            Spacer(Modifier.weight(1f))
            PfIconButton(
                icon = R.drawable.ic_more_vert,
                contentDescription = if (local) "Local pane actions" else "Remote pane actions",
                onClick = { onActivate(); onMenu() },
                size = 36.dp
            )
        }
    }
}

@Composable
private fun EmptyPane(
    local: Boolean,
    connected: Boolean,
    connecting: Boolean,
    filterQuery: String,
    totalEntries: Int,
    onClearFilter: () -> Unit
) {
    val colors = PfTheme.colors
    val filterActive = filterQuery.trim().isNotEmpty() && totalEntries > 0
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (!local && connecting) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = colors.accent, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
                Spacer(Modifier.height(10.dp))
                Text("Connecting…", color = colors.textSecondary, fontSize = 12.sp)
            }
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 16.dp)
            ) {
                PfIcon(
                    icon = if (local) R.drawable.ic_folder else if (connected) R.drawable.ic_folder else R.drawable.ic_remote,
                    contentDescription = null,
                    modifier = Modifier.size(30.dp),
                    tint = colors.textMuted.copy(alpha = 0.6f)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = when {
                        filterActive -> "No items match \"${filterQuery.trim()}\"."
                        local -> "This folder is empty."
                        connected -> "This folder is empty."
                        else -> "Not connected"
                    },
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center
                )
                if (filterActive) {
                    Spacer(Modifier.height(8.dp))
                    PfButton(
                        text = "Clear filter",
                        onClick = onClearFilter,
                        style = PfButtonStyle.SECONDARY,
                        compact = true
                    )
                } else if (!local && !connected) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Choose a saved site and press Connect to browse the server.",
                        color = colors.textMuted,
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center,
                        lineHeight = 15.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun PathField(
    value: String,
    editable: Boolean,
    placeholder: String,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = PfTheme.colors
    if (!editable) {
        Box(
            modifier = modifier
                .heightIn(min = 38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.surfaceAlt)
                .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Text(
                text = value.ifBlank { placeholder },
                color = colors.textSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    } else {
        var text by remember(value) { mutableStateOf(value) }
        PfTextField(
            value = text,
            onValueChange = { text = it },
            modifier = modifier,
            placeholder = placeholder,
            minHeight = 38.dp,
            fontSize = 12.sp,
            onDone = { onNavigate(text.trim()) }
        )
    }
}

@Composable
private fun SortHeaderCell(
    label: String,
    field: SortField,
    sort: SortOrder,
    onSort: () -> Unit,
    modifier: Modifier = Modifier,
    alignEnd: Boolean = false
) {
    val colors = PfTheme.colors
    var focused by remember { mutableStateOf(false) }
    val active = sort.field == field
    val shape = RoundedCornerShape(8.dp)
    val displayLabel = if (field == SortField.EXTENSION) "File\nExtension" else label
    val displayFontSize = when (field) {
        SortField.EXTENSION -> 10.sp
        SortField.PERMISSION, SortField.OWNER -> 9.sp
        else -> 11.sp
    }
    val displayMaxLines = if (field == SortField.EXTENSION) 2 else 1
    Row(
        modifier = modifier
            .heightIn(min = 32.dp)
            .clip(shape)
            .background(if (focused) colors.surfaceAlt else Color.Transparent)
            .border(if (focused) 1.5.dp else 0.dp, if (focused) colors.focus else Color.Transparent, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onSort)
            .padding(horizontal = 3.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (alignEnd) Arrangement.End else Arrangement.Start
    ) {
        Text(
            text = displayLabel,
            color = if (active) colors.accent else colors.textSecondary,
            fontSize = displayFontSize,
            fontWeight = FontWeight.Bold,
            lineHeight = if (field == SortField.EXTENSION) 11.sp else TextUnit.Unspecified,
            maxLines = displayMaxLines,
            overflow = TextOverflow.Ellipsis
        )
        if (active) {
            Spacer(Modifier.width(1.dp))
            PfIcon(
                R.drawable.ic_sort,
                null,
                Modifier.size(14.dp).rotate(if (sort.ascending) 0f else 180f),
                colors.accent
            )
        }
    }
}

@Composable
private fun ResizableHeaderCell(
    column: PaneColumn,
    label: String,
    field: SortField,
    sort: SortOrder,
    width: Dp,
    onSort: () -> Unit,
    onResizeStart: () -> Unit,
    onResize: (PaneColumn, Float) -> Unit,
    onResizeEnd: () -> Unit,
    alignEnd: Boolean = false
) {
    Box(Modifier.width(width).fillMaxHeight()) {
        SortHeaderCell(
            label = label,
            field = field,
            sort = sort,
            onSort = onSort,
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(end = ColumnHeaderHandleInset),
            alignEnd = alignEnd
        )
        ColumnResizeHandle(
            columnLabel = column.label(),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(ColumnResizeHitWidth)
                .fillMaxHeight(),
            onDragStart = onResizeStart,
            onDrag = { deltaDp -> onResize(column, deltaDp) },
            onDragEnd = onResizeEnd
        )
    }
}

@Composable
private fun ColumnResizeHandle(
    columnLabel: String,
    modifier: Modifier = Modifier,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit
) {
    val colors = PfTheme.colors
    val density = LocalDensity.current
    val currentStart by rememberUpdatedState(onDragStart)
    val currentDrag by rememberUpdatedState(onDrag)
    val currentEnd by rememberUpdatedState(onDragEnd)
    var dragging by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = {
                        dragging = true
                        currentStart()
                    },
                    onDragEnd = {
                        dragging = false
                        currentEnd()
                    },
                    onDragCancel = {
                        dragging = false
                        currentEnd()
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        currentDrag(with(density) { dragAmount.x.toDp().value })
                    }
                )
            }
            .semantics { contentDescription = "Resize $columnLabel column" },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .width(2.dp)
                .height(if (dragging) 26.dp else 18.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(if (dragging) colors.accent else colors.borderStrong)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileListRow(
    entry: FileEntry,
    checked: Boolean,
    highlighted: Boolean,
    transferActive: Boolean,
    showPermission: Boolean,
    showOwner: Boolean,
    columnWidths: ColumnWidths,
    onCheckedChange: () -> Unit,
    onHighlight: () -> Unit,
    onShiftClick: () -> Unit,
    onCtrlClick: () -> Unit,
    onPrimary: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = PfTheme.colors
    var focused by remember { mutableStateOf(false) }
    val currentShiftClick = rememberUpdatedState(onShiftClick)
    val currentCtrlClick = rememberUpdatedState(onCtrlClick)
    val shape = RoundedCornerShape(9.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .padding(vertical = 1.dp)
            .clip(shape)
            .background(
                if (focused) colors.accent.copy(alpha = 0.13f)
                else if (highlighted) colors.surfaceAlt
                else Color.Transparent
            )
            .border(
                if (focused) 2.dp else 0.dp,
                if (focused) colors.focus else Color.Transparent,
                shape
            )
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onHighlight()
            }
            .onPreviewKeyEvent { event ->
                if (focused && event.type == KeyEventType.KeyUp &&
                    (event.key == Key.DirectionCenter || event.key == Key.Enter ||
                        event.key == Key.NumPadEnter || event.key == Key.Spacebar)
                ) {
                    onPrimary()
                    true
                } else {
                    false
                }
            }
            .pointerInput(entry.name) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val down = event.changes.firstOrNull { it.changedToDownIgnoreConsumed() } ?: continue
                        val shift = event.keyboardModifiers.isShiftPressed
                        val ctrl = event.keyboardModifiers.isCtrlPressed
                        if (!shift && !ctrl) continue
                        // Consume the whole press so combinedClickable does not also treat
                        // this as a normal row highlight or double-click.
                        down.consume()
                        var released = false
                        while (!released) {
                            val next = awaitPointerEvent(PointerEventPass.Initial)
                            next.changes.forEach { it.consume() }
                            released = next.changes.none { it.pressed }
                        }
                        if (shift) currentShiftClick.value() else currentCtrlClick.value()
                    }
                }
            }
            .combinedClickable(
                onClick = onHighlight,
                onDoubleClick = onPrimary,
                onLongClick = onLongClick
            )
            .padding(end = RowEndPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(PaneCheckboxArea), contentAlignment = Alignment.CenterStart) {
            PfCheckbox(
                checked = checked,
                onCheckedChange = { onCheckedChange() },
                contentDescription = "Select ${entry.name}"
            )
        }
        Row(
            modifier = Modifier.width(columnWidths.name.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FileRowIcon(
                entry = entry,
                transferring = transferActive,
                tint = if (entry.isHidden) colors.hidden else if (entry.isDirectory) colors.folder else colors.file,
                accent = colors.accent
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = entry.name,
                modifier = Modifier.weight(1f),
                color = if (entry.isHidden) colors.hidden else colors.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = entry.fileExtension.ifEmpty { "—" },
            modifier = Modifier
                .width(columnWidths.extension.dp)
                .padding(start = 3.dp),
            color = colors.textSecondary,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = if (entry.isDirectory) "—" else formatSize(entry.size),
            modifier = Modifier.width(columnWidths.size.dp),
            color = colors.textSecondary,
            fontSize = 10.sp,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (showPermission) {
            Text(
                text = entry.permission.ifEmpty { "—" },
                modifier = Modifier
                    .width(columnWidths.permission.dp)
                    .padding(start = 3.dp),
                color = colors.textSecondary,
                fontSize = 9.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (showOwner) {
            Text(
                text = entry.owner.ifEmpty { "—" },
                modifier = Modifier
                    .width(columnWidths.owner.dp)
                    .padding(start = 3.dp),
                color = colors.textSecondary,
                fontSize = 9.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = formatDate(entry.modified),
            modifier = Modifier.width(columnWidths.modified.dp),
            color = colors.textSecondary,
            fontSize = 10.sp,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FileRowIcon(
    entry: FileEntry,
    transferring: Boolean,
    tint: Color,
    accent: Color
) {
    val icon = if (entry.isDirectory) R.drawable.ic_folder else R.drawable.ic_file
    if (!transferring) {
        PfIcon(
            icon = icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = tint
        )
        return
    }
    val transition = rememberInfiniteTransition(label = "file transfer")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing)
        ),
        label = "transfer ring angle"
    )
    val pulse by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.78f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 420, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "transfer icon pulse"
    )
    Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
        PfIcon(
            icon = icon,
            contentDescription = "Transferring ${entry.name}",
            modifier = Modifier
                .size(16.dp)
                .scale(pulse),
            tint = tint
        )
        Canvas(
            modifier = Modifier
                .size(18.dp)
                .rotate(angle)
        ) {
            val stroke = 2.dp.toPx()
            drawArc(
                color = accent,
                startAngle = -90f,
                sweepAngle = 245f,
                useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(stroke / 2f, stroke / 2f),
                size = androidx.compose.ui.geometry.Size(
                    size.width - stroke,
                    size.height - stroke
                ),
                style = Stroke(width = stroke)
            )
        }
    }
}

@Composable
fun TransferBar(vm: AppViewModel, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PfButton(
            text = "Upload",
            onClick = { vm.uploadSelection() },
            icon = R.drawable.ic_arrow_up,
            style = PfButtonStyle.PRIMARY,
            enabled = vm.isConnected,
            compact = true,
            modifier = Modifier.weight(1f).height(46.dp)
        )
        PfButton(
            text = "Serve",
            onClick = { vm.go(com.powerftp.kotlin.app.AppScreen.Serve) },
            icon = R.drawable.ic_sites,
            style = PfButtonStyle.SECONDARY,
            compact = true,
            modifier = Modifier.weight(1f).height(46.dp)
        )
        PfButton(
            text = "Download",
            onClick = { vm.downloadSelection() },
            icon = R.drawable.ic_arrow_down,
            style = PfButtonStyle.SECONDARY,
            enabled = vm.isConnected,
            compact = true,
            modifier = Modifier.weight(1f).height(46.dp)
        )
    }
}

@Composable
fun TransferRail(vm: AppViewModel, modifier: Modifier = Modifier) {
    val colors = PfTheme.colors
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        PfButton(
            text = "Upload",
            onClick = { vm.uploadSelection() },
            icon = R.drawable.ic_arrow_forward,
            style = PfButtonStyle.PRIMARY,
            enabled = vm.isConnected,
            modifier = Modifier.fillMaxWidth().height(62.dp)
        )
        Spacer(Modifier.height(8.dp))
        PfButton(
            text = "Serve",
            onClick = { vm.go(com.powerftp.kotlin.app.AppScreen.Serve) },
            icon = R.drawable.ic_sites,
            style = PfButtonStyle.SECONDARY,
            modifier = Modifier.fillMaxWidth().height(62.dp)
        )
        Spacer(Modifier.height(8.dp))
        PfButton(
            text = "Download",
            onClick = { vm.downloadSelection() },
            icon = R.drawable.ic_arrow_back,
            style = PfButtonStyle.SECONDARY,
            enabled = vm.isConnected,
            modifier = Modifier.fillMaxWidth().height(62.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Moves checked items, or the highlighted row.",
            color = colors.textMuted,
            fontSize = 11.sp,
            lineHeight = 15.sp,
            textAlign = TextAlign.Center
        )
    }
}

fun formatSize(bytes: Long): String {
    if (bytes < 0) return "—"
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}

fun formatDate(millis: Long): String {
    if (millis <= 0) return "—"
    return try {
        val calendar = Calendar.getInstance().apply { timeInMillis = millis }
        val now = Calendar.getInstance()
        if (calendar.get(Calendar.YEAR) == now.get(Calendar.YEAR)) {
            SimpleDateFormat("MMM dd HH:mm", Locale.US).format(Date(millis))
        } else {
            SimpleDateFormat("MMM dd  yyyy", Locale.US).format(Date(millis))
        }
    } catch (_: Exception) {
        "—"
    }
}
