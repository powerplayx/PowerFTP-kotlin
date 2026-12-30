package com.powerftp.kotlin.app

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import android.webkit.MimeTypeMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.powerftp.kotlin.BuildConfig
import com.powerftp.kotlin.core.AppSettings
import com.powerftp.kotlin.core.ColumnWidths
import com.powerftp.kotlin.core.CompareCancelledException
import com.powerftp.kotlin.core.ComparePlan
import com.powerftp.kotlin.core.ComparePlanKind
import com.powerftp.kotlin.core.CompareSyncDirection
import com.powerftp.kotlin.core.DEFAULT_MOBILE_THEME
import com.powerftp.kotlin.core.DEFAULT_UI_SCALE_PERCENT
import com.powerftp.kotlin.core.FileEntry
import com.powerftp.kotlin.core.FileLocalFs
import com.powerftp.kotlin.core.FolderCompareResult
import com.powerftp.kotlin.core.FolderCompareScanner
import com.powerftp.kotlin.core.FtpClient
import com.powerftp.kotlin.core.FtpPaths
import com.powerftp.kotlin.core.LocalFs
import com.powerftp.kotlin.core.LocalLocation
import com.powerftp.kotlin.core.LocalTransferEngine
import com.powerftp.kotlin.core.MountedPlace
import com.powerftp.kotlin.core.PANE_MODE_BOTH
import com.powerftp.kotlin.core.PANE_MODE_LOCAL
import com.powerftp.kotlin.core.PANE_MODE_OPTIONS
import com.powerftp.kotlin.core.ReceiverInvite
import com.powerftp.kotlin.core.PropertyScanResult
import com.powerftp.kotlin.core.SiteProfile
import com.powerftp.kotlin.core.SiteStorage
import com.powerftp.kotlin.core.SortField
import com.powerftp.kotlin.core.SortOrder
import com.powerftp.kotlin.core.TransferJob
import com.powerftp.kotlin.core.TransferQueue
import com.powerftp.kotlin.core.TransferStatus
import com.powerftp.kotlin.core.THEME_OPTIONS
import com.powerftp.kotlin.core.UI_SCALE_OPTIONS
import com.powerftp.kotlin.core.UpdateChecker
import com.powerftp.kotlin.core.UpdateRelease
import com.powerftp.kotlin.core.buildComparePlan
import com.powerftp.kotlin.core.filterEntriesByName
import com.powerftp.kotlin.core.checkedRange
import com.powerftp.kotlin.core.normalizeUnixMode
import com.powerftp.kotlin.core.parseColumnWidths
import com.powerftp.kotlin.core.receiverSiteName
import com.powerftp.kotlin.core.resolveInitialTheme
import com.powerftp.kotlin.core.toStorageString
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class ConfirmRequest(
    val title: String,
    val message: String,
    val confirmLabel: String,
    val destructive: Boolean = false,
    val onConfirm: () -> Unit
)

data class WaitRequest(
    val title: String,
    val message: String
)

private data class LocalTransferPlan(
    val sourceDirectory: LocalFs,
    val entries: List<FileEntry>,
    val destinationDirectory: LocalFs,
    val conflicts: List<String>,
    val move: Boolean
)

private data class DeletePathTarget(
    val relativePath: String,
    val isDirectory: Boolean
)

private data class DeleteWorkerResult(
    val completed: Int,
    val failures: List<String>
)

private data class CompareSyncResult(
    val queuedTransfers: Int,
    val createdDirectories: Int,
    val localDeletes: DeleteWorkerResult,
    val remoteDeletes: DeleteWorkerResult,
    val failures: List<String>
)

private class PropertyProgressReporter(
    private val report: suspend (String) -> Unit
) {
    private var lastReportAt = 0L

    suspend fun update(path: String, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastReportAt < 150) return
        lastReportAt = now
        report(path)
    }
}

/**
 * Owns the PowerFTP Kotlin UI state, the saved sites and settings, the browser FTP
 * connections and the transfer queue. UI screens are ordinary Compose functions that
 * read the observable properties below and call the command methods.
 */
class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.applicationContext
    private val provider = LocalFsProvider(app)
    private val storage = SiteStorage(File(app.filesDir, "data"), AndroidSecretCipher(app))
    private var appSettings = AppSettings()
    private val powerManager = app.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private var transferWakeLock: PowerManager.WakeLock? = null

    val queue = TransferQueue()
    val queueJobs: StateFlow<List<TransferJob>> get() = queue.jobs

    var screen by mutableStateOf<AppScreen>(AppScreen.Main)
        private set

    // Saved data ---------------------------------------------------------------
    var sites by mutableStateOf<List<SiteProfile>>(emptyList())
        private set
    var selectedSiteId by mutableStateOf("")
        private set
    var theme by mutableStateOf(DEFAULT_MOBILE_THEME)
        private set
    var uiScalePercent by mutableStateOf(DEFAULT_UI_SCALE_PERCENT)
        private set
    var paneMode by mutableStateOf(PANE_MODE_BOTH)
        private set
    var showHiddenFiles by mutableStateOf(false)
        private set
    var localColumnWidths by mutableStateOf<ColumnWidths?>(null)
        private set
    var remoteColumnWidths by mutableStateOf<ColumnWidths?>(null)
        private set
    var mountedPlaces by mutableStateOf<List<MountedPlace>>(emptyList())
        private set

    // Local pane ---------------------------------------------------------------
    var currentLocal by mutableStateOf<LocalFs?>(null)
        private set
    var localEntries by mutableStateOf<List<FileEntry>>(emptyList())
        private set
    var localFilter by mutableStateOf("")
        private set
    var localSort by mutableStateOf(SortOrder())
        private set
    var localChecked by mutableStateOf<Set<String>>(emptySet())
        private set
    var localHighlight by mutableStateOf<String?>(null)
        private set
    var localLoading by mutableStateOf(false)
        private set

    // Remote pane --------------------------------------------------------------
    var connectedSiteId by mutableStateOf<String?>(null)
        private set
    var connecting by mutableStateOf(false)
        private set
    var remoteEntries by mutableStateOf<List<FileEntry>>(emptyList())
        private set
    var remoteFilter by mutableStateOf("")
        private set
    var remotePath by mutableStateOf("/")
        private set
    var remoteSort by mutableStateOf(SortOrder())
        private set
    var remoteChecked by mutableStateOf<Set<String>>(emptySet())
        private set
    var remoteHighlight by mutableStateOf<String?>(null)
        private set
    var remoteLoading by mutableStateOf(false)
        private set

    // Messages and dialogs -----------------------------------------------------
    var statusMessage by mutableStateOf("")
        private set
    var statusIsError by mutableStateOf(false)
        private set
    var confirmRequest by mutableStateOf<ConfirmRequest?>(null)
        private set
    var waitRequest by mutableStateOf<WaitRequest?>(null)
        private set
    var storageAccessPromptRequest by mutableStateOf(0)
        private set

    // Folder compare and sync ------------------------------------------------
    var compareResult by mutableStateOf<FolderCompareResult?>(null)
        private set
    var compareScanning by mutableStateOf(false)
        private set
    var compareApplying by mutableStateOf(false)
        private set
    var compareProgress by mutableStateOf(0)
        private set
    var compareError by mutableStateOf("")
        private set
    var compareDeleteExtras by mutableStateOf(false)
        private set

    // App updates --------------------------------------------------------------
    var updateChecking by mutableStateOf(false)
        private set
    var updateDownloading by mutableStateOf(false)
        private set
    var updateProgress by mutableStateOf(0f)
        private set
    var updateRelease by mutableStateOf<UpdateRelease?>(null)
        private set
    var updateReadyFile by mutableStateOf<File?>(null)
        private set
    var updateChecked by mutableStateOf(false)
        private set
    var updateError by mutableStateOf("")
        private set

    @Volatile private var browseClient: FtpClient? = null
    private val browseMutex = Mutex()
    @Volatile private var remoteGeneration = 0
    private var remoteRequestSeq = 0
    private var localToken = 0
    private var localMutationSeq = 0
    private var lastQueuePaneRefreshAt = 0L
    private val queuePaneRefreshLock = Any()
    private var localCheckAnchor: String? = null
    private var remoteCheckAnchor: String? = null
    private var compareGeneration = 0
    @Volatile private var compareScanner: FolderCompareScanner? = null
    private var compareLocalRoot: LocalFs? = null
    private var compareRemoteRoot = "/"
    private var compareSiteId: String? = null

    val selectedSite: SiteProfile?
        get() = sites.firstOrNull { it.id == selectedSiteId }

    val connectedSite: SiteProfile?
        get() = sites.firstOrNull { it.id == connectedSiteId }

    val isConnected: Boolean get() = connectedSiteId != null

    private fun localVisibleEntries(): List<FileEntry> = filterEntriesByName(localEntries, localFilter)

    private fun remoteVisibleEntries(): List<FileEntry> = filterEntriesByName(remoteEntries, remoteFilter)

    val localSorted: List<FileEntry>
        get() = com.powerftp.kotlin.core.sortEntries(localVisibleEntries(), localSort)

    val remoteSorted: List<FileEntry>
        get() = com.powerftp.kotlin.core.sortEntries(remoteVisibleEntries(), remoteSort)

    init {
        appSettings = storage.loadSettings()
        sites = storage.loadSites().toList()
        theme = resolveInitialTheme(appSettings.theme, isTelevision = false)
        uiScalePercent = appSettings.uiScalePercent
        paneMode = appSettings.paneMode.takeIf { it in PANE_MODE_OPTIONS } ?: PANE_MODE_BOTH
        showHiddenFiles = appSettings.showHiddenFiles
        localColumnWidths = parseColumnWidths(appSettings.localColumnWidths)
        remoteColumnWidths = parseColumnWidths(appSettings.remoteColumnWidths)
        mountedPlaces = appSettings.mountedPlaces.toList()
        selectedSiteId = when {
            sites.any { it.id == appSettings.lastSiteId } -> appSettings.lastSiteId
            sites.isNotEmpty() -> sites.first().id
            else -> ""
        }
        if (storage.lastError.isNotBlank()) {
            statusMessage = storage.lastError
            statusIsError = true
        }
        // Shared storage is the natural home for the local pane once the user
        // grants All files access. Fall back to the remembered location when
        // broad access is unavailable.
        currentLocal = provider.openDeviceStorage()
            ?: provider.openOrNull(provider.decode(appSettings.localPath))
            ?: provider.open(provider.defaultLocation())
        reloadLocal(preserveSelection = false)
        if (statusMessage.isBlank()) {
            statusMessage = if (sites.isEmpty()) "Add a site to get started." else "Ready to connect."
        }
        queue.onJobFinished = {
            // While a batch is still draining, refreshing both panes after every file adds
            // listing traffic and UI work that slows the remaining transfers. The active
            // polling below refreshes the affected pane about once per second, and the idle
            // callback performs the final refresh.
            refreshQueuePanesIfDue()
        }
        queue.onIdle = {
            viewModelScope.launch {
                refreshAfterTransfer()
                val jobs = queue.jobs.value
                if (browseClient != null) {
                    if (jobs.any { it.status == com.powerftp.kotlin.core.TransferStatus.FAILED }) {
                        setStatus("Some transfers failed. Open Queue for details.", true)
                    } else {
                        setStatus("Transfers finished.")
                    }
                }
            }
        }
        observeTransferActivity()
    }

    // -------------------------------------------------------------------------
    // Status, navigation and theme
    // -------------------------------------------------------------------------

    /** Pick Blue for phones/tablets and Dark for TV when no theme has been saved. */
    fun resolveDefaultTheme(isTelevision: Boolean) {
        theme = resolveInitialTheme(appSettings.theme, isTelevision)
    }

    fun setStatus(message: String, isError: Boolean = false) {
        statusMessage = message
        statusIsError = isError
    }

    private fun errorText(error: Throwable): String =
        error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName

    fun go(screen: AppScreen) {
        this.screen = screen
    }

    fun setThemeChoice(themeName: String) {
        if (themeName !in THEME_OPTIONS || themeName == theme) return
        theme = themeName
        persistSettings()
    }

    fun updateUiScalePercent(percent: Int) {
        if (percent !in UI_SCALE_OPTIONS || percent == uiScalePercent) return
        uiScalePercent = percent
        persistSettings()
        setStatus("Interface size set to $percent%.")
    }

    fun setPaneModeChoice(mode: String) {
        if (mode !in PANE_MODE_OPTIONS || mode == paneMode) return
        paneMode = mode
        persistSettings()
    }

    fun toggleHiddenFiles() {
        showHiddenFiles = !showHiddenFiles
        persistSettings()
        setStatus(if (showHiddenFiles) "Showing hidden files." else "Hiding hidden files.")
        reloadLocal(preserveSelection = true)
        if (browseClient != null) reloadRemote(remotePath, preserveSelection = true)
    }

    fun setColumnWidths(side: PaneSide, widths: ColumnWidths) {
        if (side == PaneSide.LOCAL) localColumnWidths = widths else remoteColumnWidths = widths
    }

    fun resetColumnWidths(side: PaneSide) {
        if (side == PaneSide.LOCAL) localColumnWidths = null else remoteColumnWidths = null
        persistSettings()
        setStatus(if (side == PaneSide.LOCAL) "Reset local columns." else "Reset remote columns.")
    }

    fun persistSettings() {
        appSettings.theme = theme
        appSettings.uiScalePercent = uiScalePercent
        appSettings.lastSiteId = selectedSiteId
        appSettings.paneMode = paneMode
        appSettings.showHiddenFiles = showHiddenFiles
        appSettings.localColumnWidths = localColumnWidths?.toStorageString() ?: ""
        appSettings.remoteColumnWidths = remoteColumnWidths?.toStorageString() ?: ""
        appSettings.localPath = currentLocal?.let { provider.encode(it.location) } ?: ""
        appSettings.mountedPlaces = mountedPlaces.toMutableList()
        try {
            storage.saveSettings(appSettings)
        } catch (e: Exception) {
            setStatus("Could not save settings: ${errorText(e)}", true)
        }
    }

    private fun saveSitesOrReport() {
        try {
            storage.saveSites(sites)
        } catch (e: Exception) {
            setStatus("Could not save sites: ${errorText(e)}", true)
        }
    }

    // -------------------------------------------------------------------------
    // Local pane
    // -------------------------------------------------------------------------

    private fun reloadLocal(preserveSelection: Boolean, silent: Boolean = false) {
        val fs = currentLocal ?: return
        val token = ++localToken
        if (!silent) localLoading = true
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { fs.listEntries() } }
            if (token != localToken || currentLocal !== fs) return@launch
            localLoading = false
            result.onSuccess { entries ->
                val visible = if (showHiddenFiles) entries else entries.filter { !it.isHidden }
                localEntries = visible
                val names = visible.map { it.name }.toSet()
                if (preserveSelection) {
                    localChecked = localChecked.intersect(names)
                    if (localHighlight !in names) localHighlight = null
                } else {
                    localChecked = emptySet()
                    localHighlight = null
                    localCheckAnchor = null
                }
            }.onFailure { e ->
                if (!silent) {
                    localEntries = emptyList()
                    localChecked = emptySet()
                    localHighlight = null
                    localCheckAnchor = null
                    setStatus("Could not read local folder: ${errorText(e)}", true)
                }
            }
        }
    }

    fun navigateLocal(fs: LocalFs) {
        currentLocal = fs
        localFilter = ""
        persistSettings()
        reloadLocal(preserveSelection = false)
    }

    fun navigateLocalToPath(text: String) {
        val raw = text.trim()
        if (raw.isEmpty()) {
            setStatus("Enter a local folder path.", true)
            return
        }
        val location = if (raw.startsWith(LocalFsProvider.SAF_PREFIX)) provider.decode(raw) else LocalLocation.FileDir(raw)
        val fs = provider.openOrNull(location)
        if (fs == null) {
            setStatus(
                "That folder is not available. Grant storage access for device storage, or use Places to mount device folders.",
                true
            )
            return
        }
        navigateLocal(fs)
    }

    fun localUp() {
        val fs = currentLocal ?: return
        val parent = try { fs.parentDirectory() } catch (e: Exception) { null }
        if (parent == null) {
            setStatus("Already at the top of local storage.")
        } else {
            navigateLocal(parent)
        }
    }

    fun setLocalFilterQuery(query: String) {
        if (query != localFilter) localFilter = query
    }

    fun openLocalFolder(name: String) {
        val fs = currentLocal ?: return
        if (localLoading) return
        localLoading = true
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { fs.childDirectory(name) } }
            if (currentLocal !== fs) return@launch
            result.onSuccess { navigateLocal(it) }.onFailure { e ->
                localLoading = false
                setStatus("Could not open folder: ${errorText(e)}", true)
            }
        }
    }

    fun localRefresh() {
        reloadLocal(preserveSelection = true)
    }

    fun highlightLocal(name: String?) {
        localHighlight = name
        localCheckAnchor = name
    }

    fun toggleLocalChecked(name: String) {
        localChecked = if (name in localChecked) localChecked - name else localChecked + name
        localCheckAnchor = name
    }

    /** Shift+click checks every visible row from the last anchor to [name]. */
    fun selectLocalRangeTo(name: String) {
        val anchor = localCheckAnchor
        if (anchor == null) {
            localHighlight = name
            localCheckAnchor = name
            return
        }
        localChecked = checkedRange(localSorted, localChecked, anchor, name)
        localHighlight = name
    }

    /** Ctrl+click toggles one row and makes it the new range anchor. */
    fun toggleLocalCheckedWithAnchor(name: String) {
        localChecked = if (name in localChecked) localChecked - name else localChecked + name
        localHighlight = name
        localCheckAnchor = name
    }

    fun toggleLocalAll() {
        val names = localVisibleEntries().map { it.name }.toSet()
        localChecked = if (names.isNotEmpty() && localChecked.containsAll(names)) {
            localChecked - names
        } else {
            localChecked + names
        }
    }

    fun clearLocalSelection() {
        localChecked = emptySet()
        localHighlight = null
        localCheckAnchor = null
    }

    fun reverseLocalSelection() {
        val names = localVisibleEntries().map { it.name }
        val visibleNames = names.toSet()
        val visibleChecked = localChecked.intersect(visibleNames)
        val start = if (visibleChecked.isNotEmpty()) {
            visibleChecked
        } else {
            localHighlight?.takeIf { it in visibleNames }?.let { setOf(it) } ?: emptySet()
        }
        localChecked = (localChecked - visibleNames) + names.filter { it !in start }.toSet()
        localHighlight = null
    }

    fun clearLocalChecks() {
        localChecked = emptySet()
        localCheckAnchor = null
    }

    fun sortLocal(field: SortField) {
        localSort = if (localSort.field == field) localSort.copy(ascending = !localSort.ascending) else SortOrder(field, true)
    }

    fun localSelectionEntries(): List<FileEntry> {
        val visible = localVisibleEntries()
        val visibleNames = visible.map { it.name }.toSet()
        val checkedVisible = localChecked.intersect(visibleNames)
        if (checkedVisible.isNotEmpty()) return visible.filter { it.name in checkedVisible }
        val highlight = localHighlight ?: return emptyList()
        return visible.filter { it.name == highlight }
    }

    /**
     * Recursively summarize selected local or remote entries for the Properties dialog.
     * The caller runs this off the main thread; progress callbacks switch back to Compose
     * state on the main dispatcher. Cancelling the calling coroutine stops the walk.
     */
    suspend fun scanProperties(
        side: PaneSide,
        entries: List<FileEntry>,
        onProgress: suspend (String) -> Unit
    ): List<PropertyScanResult> {
        val reporter = PropertyProgressReporter(onProgress)
        if (side == PaneSide.LOCAL) {
            val local = currentLocal
                ?: return entries.map {
                    PropertyScanResult(0, 0, 0, error = "The local folder is not available.")
                }
            return entries.map { entry ->
                if (!entry.isDirectory) {
                    PropertyScanResult(1, 0, entry.size)
                } else {
                    try {
                        val child = local.childDirectory(entry.name)
                        reporter.update(child.displayPath, force = true)
                        scanLocalFolder(child, reporter, 0)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        PropertyScanResult(0, 0, 0, error = errorText(e))
                    }
                }
            }
        }

        val client = browseClient
            ?: return entries.map {
                PropertyScanResult(0, 0, 0, error = "Connect to a site before viewing remote properties.")
            }
        val base = remotePath
        return browseMutex.withLock {
            entries.map { entry ->
                if (!entry.isDirectory) {
                    PropertyScanResult(1, 0, entry.size)
                } else {
                    val path = FtpPaths.combineRemoteDirectory(base, entry.name)
                    try {
                        reporter.update(path, force = true)
                        scanRemoteFolder(client, path, reporter, 0)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        PropertyScanResult(0, 0, 0, error = errorText(e))
                    }
                }
            }
        }
    }

    private suspend fun scanLocalFolder(
        directory: LocalFs,
        reporter: PropertyProgressReporter,
        depth: Int
    ): PropertyScanResult {
        if (depth > 64) throw IOException("Local folders are nested too deeply to summarize.")
        currentCoroutineContext().ensureActive()
        var files = 0L
        var folders = 0L
        var bytes = 0L
        for (child in directory.listEntries()) {
            currentCoroutineContext().ensureActive()
            if (child.isDirectory) {
                folders += 1
                val childDirectory = directory.childDirectory(child.name)
                reporter.update(childDirectory.displayPath)
                val sub = scanLocalFolder(childDirectory, reporter, depth + 1)
                files += sub.files
                folders += sub.folders
                bytes += sub.bytes
            } else {
                files += 1
                bytes += child.size
            }
        }
        return PropertyScanResult(files, folders, bytes)
    }

    private suspend fun scanRemoteFolder(
        client: FtpClient,
        path: String,
        reporter: PropertyProgressReporter,
        depth: Int
    ): PropertyScanResult {
        if (depth > 64) throw IOException("Remote folders are nested too deeply to summarize.")
        currentCoroutineContext().ensureActive()
        var files = 0L
        var folders = 0L
        var bytes = 0L
        for (child in client.list(path, includeHidden = true)) {
            currentCoroutineContext().ensureActive()
            if (child.isDirectory) {
                folders += 1
                val childPath = FtpPaths.combineRemoteDirectory(path, child.name)
                reporter.update(childPath)
                val sub = scanRemoteFolder(client, childPath, reporter, depth + 1)
                files += sub.files
                folders += sub.folders
                bytes += sub.bytes
            } else {
                files += 1
                bytes += child.size
            }
        }
        return PropertyScanResult(files, folders, bytes)
    }

    /**
     * Called after the local destination picker chooses a folder for Copy to / Move to.
     * Returns null when the request was accepted (including when an overwrite confirmation
     * is now open), or an error message that the picker should display and keep open.
     */
    suspend fun chooseLocalTransferDestination(
        destination: LocalFs,
        action: LocalTransferAction
    ): String? {
        val source = currentLocal ?: return "The local folder is not available."
        if (action.names.isEmpty()) return "Highlight or check one or more local items."
        val plan = withContext(Dispatchers.IO) {
            runCatching { buildLocalTransferPlan(source, destination, action.names, action.move) }
        }.getOrElse { return errorText(it) }
        if (plan.conflicts.isNotEmpty()) {
            val names = plan.conflicts.take(6).joinToString(", ") +
                if (plan.conflicts.size > 6) " and ${plan.conflicts.size - 6} more" else ""
            confirmRequest = ConfirmRequest(
                title = "Overwrite local items?",
                message = "The destination already contains: $names. Continue and overwrite?",
                confirmLabel = "Overwrite",
                destructive = true
            ) {
                confirmRequest = null
                startLocalTransfer(plan)
            }
        } else {
            startLocalTransfer(plan)
        }
        return null
    }

    private fun buildLocalTransferPlan(
        source: LocalFs,
        destination: LocalFs,
        names: List<String>,
        move: Boolean
    ): LocalTransferPlan {
        val nameSet = names.toSet()
        val entries = source.listEntries().filter { it.name in nameSet }
        if (entries.isEmpty()) throw IOException("The selected local items no longer exist.")
        if (destination.location == source.location) {
            throw IOException("Choose a destination folder other than the current local folder.")
        }
        val selectedFolders = entries.mapNotNull { entry ->
            if (!entry.isDirectory) return@mapNotNull null
            runCatching { source.childDirectory(entry.name).location }.getOrNull()
        }
        var current: LocalFs? = destination
        var steps = 0
        while (current != null && steps++ < 1024) {
            if (current.location in selectedFolders) {
                throw IOException("A folder cannot be copied or moved into itself.")
            }
            current = try {
                current.parentDirectory()
            } catch (e: Exception) {
                throw IOException("Could not inspect the destination folder: ${errorText(e)}", e)
            }
        }
        val destinationNames = destination.listEntries().map { it.name.lowercase() }.toSet()
        val conflicts = entries.map { it.name }.filter { it.lowercase() in destinationNames }
        return LocalTransferPlan(
            sourceDirectory = source,
            entries = entries,
            destinationDirectory = destination,
            conflicts = conflicts,
            move = move
        )
    }

    private fun startLocalTransfer(plan: LocalTransferPlan) {
        val needsWait = plan.entries.any { it.isDirectory } ||
            plan.entries.sumOf { it.size } >= 8L * 1024 * 1024
        val wait = if (needsWait) {
            WaitRequest(
                title = if (plan.move) "Moving local items" else "Copying local items",
                message = "Please wait while the selected local items are " +
                    (if (plan.move) "moved." else "copied.") +
                    " This may take a while."
            )
        } else {
            null
        }
        mutateLocal(
            successMessage = if (plan.move) {
                "Moved ${plan.entries.size} local item(s)."
            } else {
                "Copied ${plan.entries.size} local item(s)."
            },
            clearSelection = true,
            wait = wait
        ) { source ->
            if (plan.move) {
                LocalTransferEngine.moveEntries(source, plan.entries, plan.destinationDirectory)
            } else {
                LocalTransferEngine.copyEntries(source, plan.entries, plan.destinationDirectory)
            }
        }
    }

    fun localDeleteTargets(): List<FileEntry> = localSelectionEntries()

    fun localRenameTarget(): FileEntry? {
        val visible = localVisibleEntries()
        val visibleNames = visible.map { it.name }.toSet()
        val checkedVisible = localChecked.intersect(visibleNames)
        if (checkedVisible.size > 1) return null
        if (checkedVisible.size == 1) return visible.firstOrNull { it.name in checkedVisible }
        val highlight = localHighlight ?: return null
        return visible.firstOrNull { it.name == highlight }
    }

    private fun mutateLocal(
        successMessage: String,
        clearSelection: Boolean,
        wait: WaitRequest? = null,
        action: (LocalFs) -> Unit
    ) {
        val fs = currentLocal ?: return
        val seq = ++localMutationSeq
        localLoading = true
        if (wait != null) waitRequest = wait
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { action(fs) } }
            if (wait != null) waitRequest = null
            if (currentLocal !== fs || seq != localMutationSeq) return@launch
            if (result.isFailure) {
                localLoading = false
                setStatus(errorText(result.exceptionOrNull() ?: RuntimeException("Operation failed.")), true)
                return@launch
            }
            localLoading = false
            setStatus(successMessage)
            if (clearSelection) {
                reloadLocal(preserveSelection = false)
            } else {
                reloadLocal(preserveSelection = true)
            }
        }
    }

    fun localNewFolder(name: String) {
        val newName = name.trim()
        if (!FtpPaths.isValidRemoteName(newName)) {
            setStatus("Enter a valid folder name.", true)
            return
        }
        if (localEntries.any { it.name == newName }) {
            setStatus("An item named \"$newName\" already exists.", true)
            return
        }
        mutateLocal("Created folder \"$newName\".", clearSelection = true) { fs -> fs.createDirectory(newName) }
    }

    fun localRename(oldName: String, newName: String) {
        val target = newName.trim()
        if (!FtpPaths.isValidRemoteName(target)) {
            setStatus("Enter a valid name.", true)
            return
        }
        if (target == oldName) return
        if (localEntries.any { it.name == target }) {
            setStatus("An item named \"$target\" already exists.", true)
            return
        }
        mutateLocal("Renamed \"$oldName\" to \"$target\".", clearSelection = true) { fs -> fs.renameEntry(oldName, target) }
    }

    private fun deleteLocalItems(items: List<FileEntry>) {
        if (items.isEmpty()) return
        val hasFolder = items.any { it.isDirectory }
        val wait = if (hasFolder) {
            WaitRequest(
                title = if (items.size == 1) "Deleting local folder" else "Deleting local items",
                message = "Please wait while the selected local items and their contents are deleted. This may take a while."
            )
        } else {
            null
        }
        mutateLocal(
            successMessage = "Deleted ${items.size} local item(s).",
            clearSelection = true,
            wait = wait
        ) { fs ->
            val result = deleteLocalTargets(
                fs,
                items.map { DeletePathTarget(it.name, it.isDirectory) }
            )
            if (result.failures.isNotEmpty()) {
                throw IOException(result.failures.take(3).joinToString("; "))
            }
        }
    }

    /** Shared local delete worker for pane deletion and compare-mirror cleanup. */
    private fun deleteLocalTargets(root: LocalFs, targets: List<DeletePathTarget>): DeleteWorkerResult {
        val failures = ArrayList<String>()
        var completed = 0
        for (target in targets) {
            try {
                val parts = target.relativePath.split('/').filter { it.isNotEmpty() }
                if (parts.isEmpty()) throw IOException("The item name is empty.")
                val parent = resolveLocalDirectory(root, parts.dropLast(1))
                parent.deleteEntry(parts.last(), recursive = target.isDirectory)
                completed++
            } catch (e: Exception) {
                failures.add("${target.relativePath} - ${errorText(e)}")
            }
        }
        return DeleteWorkerResult(completed, failures)
    }

    fun requestDeleteLocal() {
        val items = localDeleteTargets()
        if (items.isEmpty()) {
            setStatus("Select a file or folder to delete.")
            return
        }
        val names = items.joinToString(", ") { it.name }
        confirmRequest = ConfirmRequest(
            title = if (items.size == 1) "Delete local item?" else "Delete local items?",
            message = "Delete $names from local storage? Folders are deleted with all of their contents. This cannot be undone.",
            confirmLabel = "Delete",
            destructive = true
        ) {
            confirmRequest = null
            deleteLocalItems(items)
        }
    }

    fun openLocalFile(name: String) {
        val fs = currentLocal ?: return
        try {
            val view = when (fs) {
                is SafLocalFs -> {
                    val uri = fs.contentUriFor(name) ?: throw IOException("The local item is no longer available.")
                    val mime = fs.mimeTypeFor(name)?.takeIf { it.isNotBlank() } ?: mimeForName(name)
                    Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                is FileLocalFs -> {
                    val file = File(fs.fileDirectory, name)
                    nudgeFileProvider(file)
                    val uri = FileProvider.getUriForFile(app, app.packageName + ".files", file)
                    val mime = app.contentResolver.getType(uri) ?: mimeForName(name)
                    Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                else -> throw IOException("This local folder cannot open files.")
            }
            app.startActivity(Intent.createChooser(view, "Open with").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            setStatus("Could not open \"$name\": ${errorText(e)}", true)
        }
    }

    private fun nudgeFileProvider(file: File) {
        // FileProvider requires the file to exist; a clear error is produced if it does not.
        if (!file.isFile) throw IOException("The local file does not exist.")
    }

    private fun mimeForName(name: String): String {
        val extension = name.substringAfterLast('.', "").lowercase()
        return if (extension.isEmpty()) "*/*" else MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "*/*"
    }

    fun primaryLocalAction(entry: FileEntry) {
        localHighlight = entry.name
        if (entry.isDirectory) {
            openLocalFolder(entry.name)
        } else if (paneMode != PANE_MODE_LOCAL) {
            requestUpload(listOf(entry))
        } else {
            openLocalFile(entry.name)
        }
    }

    // -------------------------------------------------------------------------
    // Remote pane and connections
    // -------------------------------------------------------------------------

    fun connectSite(siteId: String) {
        val site = sites.firstOrNull { it.id == siteId } ?: return
        if (connecting) return
        if (connectedSiteId != null && connectedSiteId != siteId) {
            disconnect(silent = true)
        }
        selectedSiteId = siteId
        persistSettings()
        screen = AppScreen.Main
        if (connectedSiteId == siteId) {
            setStatus("Already connected to ${site.endpointLabel}.")
            return
        }
        connect()
    }

    fun connect() {
        if (connecting) return
        if (connectedSiteId != null) return
        val site = selectedSite
        if (site == null) {
            setStatus("Add a site before connecting.")
            screen = AppScreen.Sites
            return
        }
        val host: String
        try {
            host = FtpPaths.cleanHost(site.host)
        } catch (e: Exception) {
            setStatus("The selected site has an invalid host: ${errorText(e)}", true)
            return
        }
        if (site.port !in 1..65535) {
            setStatus("The selected site has an invalid port.", true)
            return
        }
        val remoteFolderError = FtpPaths.remoteFolderInputError(site.remotePath)
        if (remoteFolderError != null) {
            setStatus(remoteFolderError, true)
            return
        }
        if (!hasLocalNetworkAccess(app)) {
            setStatus("Allow Nearby devices access so PowerFTP can connect to devices on your Wi-Fi.", true)
            return
        }
        connecting = true
        setStatus("Connecting to ${site.endpointLabel}…")
        val generation = ++remoteGeneration
        val client = FtpClient(site.cloneSite())
        val startPath = FtpPaths.normalizeRemoteDirectory(site.remotePath)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    client.open()
                    client.list(startPath, showHiddenFiles)
                }
            }
            if (generation != remoteGeneration) {
                withContext(Dispatchers.IO) { runCatching { client.cancel() } }
                return@launch
            }
            connecting = false
            result.onSuccess { entries ->
                browseClient = client
                connectedSiteId = site.id
                remotePath = startPath
                remoteEntries = entries
                remoteChecked = emptySet()
                remoteHighlight = null
                remoteCheckAnchor = null
                remoteFilter = ""
                if (paneMode == PANE_MODE_LOCAL) paneMode = PANE_MODE_BOTH
                persistSettings()
                setStatus("Connected to ${site.endpointLabel} over ${site.protocolLabel}.")
                applySiteLocalStart(site)
            }.onFailure { e ->
                withContext(Dispatchers.IO) { runCatching { client.cancel() } }
                setStatus("Connection failed: ${FtpClient.describeException(e, site.trustInvalidCertificate)}", true)
            }
        }
    }

    private fun applySiteLocalStart(site: SiteProfile) {
        if (site.localPath.isBlank()) return
        val location = provider.decode(site.localPath) ?: return
        val fs = provider.openOrNull(location) ?: return
        currentLocal = fs
        localFilter = ""
        persistSettings()
        reloadLocal(preserveSelection = false)
    }

    fun disconnect(silent: Boolean = false) {
        val old = browseClient
        browseClient = null
        remoteGeneration++
        remoteRequestSeq++
        connectedSiteId = null
        connecting = false
        remotePath = "/"
        remoteEntries = emptyList()
        remoteFilter = ""
        remoteChecked = emptySet()
        remoteHighlight = null
        remoteCheckAnchor = null
        remoteLoading = false
        waitRequest = null
        queue.cancelAll()
        try { old?.cancel() } catch (_: Exception) {}
        if (!silent) setStatus("Disconnected.")
        persistSettings()
    }

    private fun reloadRemote(path: String, preserveSelection: Boolean, silent: Boolean = false) {
        val client = browseClient ?: return
        val generation = remoteGeneration
        val seq = ++remoteRequestSeq
        if (!silent) remoteLoading = true
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                browseMutex.withLock {
                    runCatching {
                        try {
                            client.list(path, showHiddenFiles)
                        } catch (e: Exception) {
                            // Idle FTP control connections are sometimes dropped while pooled
                            // transfer connections stay busy. Reconnect and retry once before
                            // treating the refresh as failed.
                            if (generation != remoteGeneration || client !== browseClient) throw e
                            client.open()
                            client.list(path, showHiddenFiles)
                        }
                    }
                }
            }
            if (generation != remoteGeneration || client !== browseClient || seq != remoteRequestSeq) return@launch
            remoteLoading = false
            result.onSuccess { entries ->
                remotePath = path
                remoteEntries = entries
                val names = entries.map { it.name }.toSet()
                if (preserveSelection) {
                    remoteChecked = remoteChecked.intersect(names)
                    if (remoteHighlight !in names) remoteHighlight = null
                } else {
                    remoteChecked = emptySet()
                    remoteHighlight = null
                    remoteCheckAnchor = null
                }
            }.onFailure { e ->
                if (!silent) {
                    setStatus(FtpClient.describeException(e, connectedSite?.trustInvalidCertificate == true), true)
                }
            }
        }
    }

    fun navigateRemote(path: String) {
        if (browseClient == null) {
            setStatus("Connect to a site before browsing remote folders.", true)
            return
        }
        remoteFilter = ""
        reloadRemote(FtpPaths.normalizeRemoteDirectory(path), preserveSelection = false)
    }

    fun remoteUp() {
        navigateRemote(FtpPaths.getParentRemoteDirectory(remotePath))
    }

    fun remoteRoot() {
        navigateRemote("/")
    }

    fun remoteRefresh() {
        reloadRemote(remotePath, preserveSelection = true)
    }

    fun setRemoteFilterQuery(query: String) {
        if (query != remoteFilter) remoteFilter = query
    }

    private fun mutateRemote(
        successMessage: String,
        clearSelection: Boolean,
        action: (FtpClient, String) -> Unit
    ) {
        val client = browseClient ?: return
        val path = remotePath
        val generation = remoteGeneration
        val seq = ++remoteRequestSeq
        remoteLoading = true
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                browseMutex.withLock {
                    runCatching {
                        action(client, path)
                        client.list(path, showHiddenFiles)
                    }
                }
            }
            if (generation != remoteGeneration || client !== browseClient || seq != remoteRequestSeq) return@launch
            remoteLoading = false
            result.onSuccess { entries ->
                remoteEntries = entries
                if (clearSelection) {
                    remoteChecked = emptySet()
                    remoteHighlight = null
                } else {
                    val names = entries.map { it.name }.toSet()
                    remoteChecked = remoteChecked.intersect(names)
                    if (remoteHighlight !in names) remoteHighlight = null
                }
                setStatus(successMessage)
            }.onFailure { e ->
                setStatus(FtpClient.describeException(e, connectedSite?.trustInvalidCertificate == true), true)
            }
        }
    }

    fun remoteNewFolder(name: String) {
        val newName = name.trim()
        if (!FtpPaths.isValidRemoteName(newName)) {
            setStatus("Enter a valid folder name.", true)
            return
        }
        if (remoteEntries.any { it.name == newName }) {
            setStatus("An item named \"$newName\" already exists.", true)
            return
        }
        if (!isConnected) return
        mutateRemote("Created remote folder \"$newName\".", clearSelection = true) { client, path ->
            client.makeDirectory(FtpPaths.combineRemoteDirectory(path, newName))
        }
    }

    fun remoteRename(oldName: String, newName: String) {
        val target = newName.trim()
        if (!FtpPaths.isValidRemoteName(target)) {
            setStatus("Enter a valid name.", true)
            return
        }
        if (target == oldName) return
        if (remoteEntries.any { it.name == target }) {
            setStatus("An item named \"$target\" already exists.", true)
            return
        }
        if (!isConnected) return
        mutateRemote("Renamed \"$oldName\" to \"$target\".", clearSelection = true) { client, path ->
            client.rename(path, oldName, target)
        }
    }

    /**
     * Applies a Unix permission mode to the selected remote entries. Folders are
     * changed recursively when [recursive] is true; individual failures are shown
     * without stopping the remaining targets.
     */
    fun remoteSetPermissions(items: List<FileEntry>, mode: String, recursive: Boolean) {
        if (items.isEmpty()) {
            setStatus("Select a remote file or folder to change permissions.", true)
            return
        }
        val normalizedMode = normalizeUnixMode(mode)
        if (normalizedMode == null) {
            setStatus("Enter three or four octal digits, for example 755.", true)
            return
        }
        val client = browseClient ?: return
        val path = remotePath
        val generation = remoteGeneration
        val seq = ++remoteRequestSeq
        val trustInvalidCertificate = connectedSite?.trustInvalidCertificate == true
        remoteLoading = true
        waitRequest = WaitRequest(
            title = "Setting remote permissions",
            message = "Applying mode $normalizedMode to ${items.size} remote item(s)${if (recursive) " and their contents" else ""}."
        )
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                browseMutex.withLock {
                    runCatching {
                        val failures = ArrayList<String>()
                        var completed = 0
                        for (item in items) {
                            val itemPath = if (item.isDirectory) {
                                FtpPaths.combineRemoteDirectory(path, item.name)
                            } else {
                                FtpPaths.combineRemotePath(path, item.name)
                            }
                            try {
                                if (item.isDirectory && recursive) {
                                    val itemFailures = client.setPermissionsRecursive(itemPath, normalizedMode)
                                    if (itemFailures.isEmpty()) completed++ else failures.addAll(itemFailures)
                                } else {
                                    client.setPermission(itemPath, normalizedMode)
                                    completed++
                                }
                            } catch (e: Exception) {
                                failures.add("$itemPath - ${FtpClient.describeException(e, trustInvalidCertificate)}")
                            }
                        }
                        client.list(path, showHiddenFiles) to Triple(completed, failures, items.size)
                    }
                }
            }
            waitRequest = null
            if (generation != remoteGeneration || client !== browseClient || seq != remoteRequestSeq) return@launch
            remoteLoading = false
            result.onSuccess { (entries, summary) ->
                val (completed, failures, total) = summary
                remoteEntries = entries
                val names = entries.map { it.name }.toSet()
                remoteChecked = remoteChecked.intersect(names)
                if (remoteHighlight !in names) remoteHighlight = null
                if (failures.isEmpty()) {
                    setStatus("Set mode $normalizedMode on $completed remote item(s).")
                } else {
                    val preview = failures.take(3).joinToString("; ")
                    val more = if (failures.size > 3) " (+${failures.size - 3} more)" else ""
                    setStatus(
                        "Changed permissions on $completed of $total remote item(s). Could not change: $preview$more",
                        true
                    )
                }
            }.onFailure { e ->
                setStatus(FtpClient.describeException(e, trustInvalidCertificate), true)
            }
        }
    }

    private fun deleteRemoteItems(items: List<FileEntry>) {
        if (items.isEmpty()) return
        val client = browseClient ?: return
        val path = remotePath
        val generation = remoteGeneration
        val seq = ++remoteRequestSeq
        val trustInvalidCertificate = connectedSite?.trustInvalidCertificate == true
        remoteLoading = true
        waitRequest = WaitRequest(
            title = "Deleting remote items",
            message = "Please wait while the selected remote items and their contents are deleted. This may take a while."
        )
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                browseMutex.withLock {
                    runCatching {
                        val deleted = deleteRemoteTargets(
                            client,
                            path,
                            items.map { DeletePathTarget(it.name, it.isDirectory) },
                            trustInvalidCertificate
                        )
                        client.list(path, showHiddenFiles) to deleted
                    }
                }
            }
            waitRequest = null
            if (generation != remoteGeneration || client !== browseClient || seq != remoteRequestSeq) return@launch
            remoteLoading = false
            result.onSuccess { (entries, summary) ->
                val completed = summary.completed
                val failures = summary.failures
                val total = items.size
                remoteEntries = entries
                remoteChecked = emptySet()
                remoteHighlight = null
                if (failures.isEmpty()) {
                    setStatus("Deleted $completed remote item(s).")
                } else {
                    val preview = failures.take(3).joinToString("; ")
                    val more = if (failures.size > 3) " (+${failures.size - 3} more)" else ""
                    setStatus(
                        "Deleted $completed of $total selected remote item(s). Could not delete: $preview$more",
                        true
                    )
                }
            }.onFailure { e ->
                setStatus(FtpClient.describeException(e, connectedSite?.trustInvalidCertificate == true), true)
            }
        }
    }

    /** Shared remote delete worker for pane deletion and compare-mirror cleanup. */
    private fun deleteRemoteTargets(
        client: FtpClient,
        rootPath: String,
        targets: List<DeletePathTarget>,
        trustInvalidCertificate: Boolean
    ): DeleteWorkerResult {
        val base = FtpPaths.normalizeRemoteDirectory(rootPath)
        val failures = ArrayList<String>()
        var completed = 0
        for (target in targets) {
            val relative = target.relativePath.trim('/')
            if (relative.isEmpty()) {
                failures.add("${target.relativePath} - The item name is empty.")
                continue
            }
            val itemPath = if (target.isDirectory) {
                FtpPaths.normalizeRemoteDirectory(base + relative)
            } else {
                FtpPaths.normalizeRemoteFile(base + relative)
            }
            try {
                if (target.isDirectory) {
                    val itemFailures = client.deleteRemoteDirectoryRecursive(itemPath)
                    if (itemFailures.isEmpty()) completed++ else failures.addAll(itemFailures)
                } else {
                    client.deleteFile(itemPath)
                    completed++
                }
            } catch (e: Exception) {
                failures.add("$itemPath - ${FtpClient.describeException(e, trustInvalidCertificate)}")
            }
        }
        return DeleteWorkerResult(completed, failures)
    }

    fun requestDeleteRemote() {
        if (!isConnected) return
        val items = remoteDeleteTargets()
        if (items.isEmpty()) {
            setStatus("Select a file or folder to delete.")
            return
        }
        val names = items.joinToString(", ") { it.name }
        confirmRequest = ConfirmRequest(
            title = if (items.size == 1) "Delete remote item?" else "Delete remote items?",
            message = "Delete $names on the server? Folders are deleted with all of their contents. This cannot be undone.",
            confirmLabel = "Delete",
            destructive = true
        ) {
            confirmRequest = null
            deleteRemoteItems(items)
        }
    }

    fun highlightRemote(name: String?) {
        remoteHighlight = name
        remoteCheckAnchor = name
    }

    fun toggleRemoteChecked(name: String) {
        remoteChecked = if (name in remoteChecked) remoteChecked - name else remoteChecked + name
        remoteCheckAnchor = name
    }

    /** Shift+click checks every visible row from the last anchor to [name]. */
    fun selectRemoteRangeTo(name: String) {
        val anchor = remoteCheckAnchor
        if (anchor == null) {
            remoteHighlight = name
            remoteCheckAnchor = name
            return
        }
        remoteChecked = checkedRange(remoteSorted, remoteChecked, anchor, name)
        remoteHighlight = name
    }

    /** Ctrl+click toggles one row and makes it the new range anchor. */
    fun toggleRemoteCheckedWithAnchor(name: String) {
        remoteChecked = if (name in remoteChecked) remoteChecked - name else remoteChecked + name
        remoteHighlight = name
        remoteCheckAnchor = name
    }

    fun toggleRemoteAll() {
        val names = remoteVisibleEntries().map { it.name }.toSet()
        remoteChecked = if (names.isNotEmpty() && remoteChecked.containsAll(names)) {
            remoteChecked - names
        } else {
            remoteChecked + names
        }
    }

    fun clearRemoteSelection() {
        remoteChecked = emptySet()
        remoteHighlight = null
        remoteCheckAnchor = null
    }

    fun reverseRemoteSelection() {
        val names = remoteVisibleEntries().map { it.name }
        val visibleNames = names.toSet()
        val visibleChecked = remoteChecked.intersect(visibleNames)
        val start = if (visibleChecked.isNotEmpty()) {
            visibleChecked
        } else {
            remoteHighlight?.takeIf { it in visibleNames }?.let { setOf(it) } ?: emptySet()
        }
        remoteChecked = (remoteChecked - visibleNames) + names.filter { it !in start }.toSet()
        remoteHighlight = null
    }

    fun clearRemoteChecks() {
        remoteChecked = emptySet()
        remoteCheckAnchor = null
    }

    fun sortRemote(field: SortField) {
        remoteSort = if (remoteSort.field == field) remoteSort.copy(ascending = !remoteSort.ascending) else SortOrder(field, true)
    }

    fun remoteSelectionEntries(): List<FileEntry> {
        val visible = remoteVisibleEntries()
        val visibleNames = visible.map { it.name }.toSet()
        val checkedVisible = remoteChecked.intersect(visibleNames)
        if (checkedVisible.isNotEmpty()) return visible.filter { it.name in checkedVisible }
        val highlight = remoteHighlight ?: return emptyList()
        return visible.filter { it.name == highlight }
    }

    fun remoteDeleteTargets(): List<FileEntry> = remoteSelectionEntries()

    fun remoteRenameTarget(): FileEntry? {
        val visible = remoteVisibleEntries()
        val visibleNames = visible.map { it.name }.toSet()
        val checkedVisible = remoteChecked.intersect(visibleNames)
        if (checkedVisible.size > 1) return null
        if (checkedVisible.size == 1) return visible.firstOrNull { it.name in checkedVisible }
        val highlight = remoteHighlight ?: return null
        return visible.firstOrNull { it.name == highlight }
    }

    fun primaryRemoteAction(entry: FileEntry) {
        remoteHighlight = entry.name
        if (entry.isDirectory) {
            navigateRemote(FtpPaths.combineRemoteDirectory(remotePath, entry.name))
        } else {
            requestDownload(listOf(entry))
        }
    }

    /** Used by the remote folder chooser. Reuses the active connection under the mutex. */
    suspend fun listRemoteForChooser(path: String): Result<List<FileEntry>> {
        val client = browseClient ?: return Result.failure(IOException("Connect to a site before browsing remote folders."))
        return withContext(Dispatchers.IO) {
            browseMutex.withLock { runCatching { client.list(path, showHiddenFiles) } }
        }
    }

    // -------------------------------------------------------------------------
    // Transfers
    // -------------------------------------------------------------------------

    private fun requestUpload(items: List<FileEntry>) {
        if (items.isEmpty()) {
            setStatus("Select a local file or folder to upload.")
            return
        }
        if (!isConnected || browseClient == null) {
            setStatus("Connect to a site before uploading.", true)
            return
        }
        val site = connectedSite ?: selectedSite
        if (site == null) {
            setStatus("Connect to a site before uploading.", true)
            return
        }
        val source = currentLocal
        if (source == null) {
            setStatus("The local folder is not available.", true)
            return
        }
        val remoteDirectory = remotePath
        val conflicts = items.map { it.name }.filter { name -> remoteEntries.any { it.name == name } }
        val action = {
            enqueueUploads(source, items, remoteDirectory, site)
        }
        if (conflicts.isNotEmpty()) {
            val names = conflicts.joinToString(", ")
            val plural = if (conflicts.size == 1) "already exists" else "already exist"
            confirmRequest = ConfirmRequest(
                title = "Overwrite remote items?",
                message = "$names $plural in $remoteDirectory. Continue and overwrite?",
                confirmLabel = "Overwrite"
            ) {
                confirmRequest = null
                action()
            }
        } else {
            action()
        }
    }

    private fun enqueueUploads(
        source: LocalFs,
        items: List<FileEntry>,
        remoteDirectory: String,
        site: SiteProfile
    ) {
        try {
            for (item in items) {
                if (item.isDirectory) {
                    queue.enqueueUploadDirectory(source, item.name, remoteDirectory, site)
                } else {
                    queue.enqueueUploadFile(source, item.name, remoteDirectory, item.size, site)
                }
            }
            localChecked = emptySet()
            setStatus("Queued ${items.size} item(s) for upload.")
        } catch (e: Exception) {
            setStatus("Could not queue upload: ${errorText(e)}", true)
        }
    }

    private fun requestDownload(items: List<FileEntry>) {
        if (items.isEmpty()) {
            setStatus("Select a remote file or folder to download.")
            return
        }
        if (!isConnected) {
            setStatus("Connect to a site before downloading.", true)
            return
        }
        val site = connectedSite ?: return
        val target = currentLocal
        if (target == null) {
            setStatus("The local folder is not available.", true)
            return
        }
        val remoteDirectory = remotePath
        val localNames = items.map { FtpPaths.sanitizeLocalFileName(it.name) }
        val conflicts = localNames.filter { name -> localEntries.any { it.name == name } }
        val action = {
            enqueueDownloads(remoteDirectory, items, target, site)
        }
        if (conflicts.isNotEmpty()) {
            val names = conflicts.joinToString(", ")
            val plural = if (conflicts.size == 1) "already exists" else "already exist"
            confirmRequest = ConfirmRequest(
                title = "Overwrite local items?",
                message = "$names $plural in the local folder. Continue and overwrite?",
                confirmLabel = "Overwrite"
            ) {
                confirmRequest = null
                action()
            }
        } else {
            action()
        }
    }

    private fun enqueueDownloads(
        remoteDirectory: String,
        items: List<FileEntry>,
        target: LocalFs,
        site: SiteProfile
    ) {
        try {
            for (item in items) {
                if (item.isDirectory) {
                    queue.enqueueDownloadDirectory(remoteDirectory, item.name, target, site)
                } else {
                    queue.enqueueDownloadFile(remoteDirectory, item.name, target, item.size, site)
                }
            }
            remoteChecked = emptySet()
            setStatus("Queued ${items.size} item(s) for download.")
        } catch (e: Exception) {
            setStatus("Could not queue download: ${errorText(e)}", true)
        }
    }

    fun uploadSelection() {
        requestUpload(localSelectionEntries())
    }

    fun downloadSelection() {
        requestDownload(remoteSelectionEntries())
    }

    private suspend fun refreshAfterTransfer(
        silent: Boolean = false,
        local: Boolean = true,
        remote: Boolean = true
    ) {
        val fs = currentLocal
        if (local) reloadLocal(preserveSelection = true, silent = silent)
        if (remote && browseClient != null && fs != null) {
            // Let the view finish its current frame; the queue callback may fire from its worker.
            reloadRemote(remotePath, preserveSelection = true, silent = silent)
        }
    }

    /**
     * Refresh the pane(s) affected by the running queue at most once per second. The
     * final idle callback still does the complete refresh once the queue drains.
     */
    private fun refreshQueuePanesIfDue() {
        val activeJobs = queue.jobs.value.filter {
            it.status == TransferStatus.QUEUED || it.status == TransferStatus.RUNNING
        }
        if (activeJobs.isEmpty()) return
        val now = System.currentTimeMillis()
        synchronized(queuePaneRefreshLock) {
            if (now - lastQueuePaneRefreshAt < 1000L) return
            lastQueuePaneRefreshAt = now
        }
        val refreshLocal = activeJobs.any { !it.isUpload }
        val refreshRemote = activeJobs.any { it.isUpload }
        viewModelScope.launch {
            refreshAfterTransfer(silent = true, local = refreshLocal, remote = refreshRemote)
        }
    }

    // -------------------------------------------------------------------------
    // Folder compare and sync
    // -------------------------------------------------------------------------

    fun startCompare() {
        val local = currentLocal
        val site = connectedSite
        if (!isConnected || browseClient == null || site == null || local == null) {
            setStatus("Connect to a site and open a local folder before comparing.", true)
            return
        }
        val remote = FtpPaths.normalizeRemoteDirectory(remotePath)
        val generation = ++compareGeneration
        compareScanner?.requestCancel()
        val scanner = FolderCompareScanner(local, remote, site.cloneSite())
        compareScanner = scanner
        compareLocalRoot = local
        compareRemoteRoot = remote
        compareSiteId = site.id
        compareResult = null
        compareError = ""
        compareProgress = 0
        compareScanning = true
        compareApplying = false
        compareDeleteExtras = false
        screen = AppScreen.Compare
        setStatus("Scanning folders for differences…")
        viewModelScope.launch {
            var lastReported = -1
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    scanner.scan { count ->
                        if (count != 1 && count - lastReported < 10) return@scan
                        lastReported = count
                        viewModelScope.launch {
                            if (generation == compareGeneration && scanner === compareScanner) {
                                compareProgress = count
                            }
                        }
                    }
                }
            }
            if (generation != compareGeneration || scanner !== compareScanner) return@launch
            compareScanning = false
            result.onSuccess { compared ->
                compareResult = compared
                compareProgress = compared.totalCompared
                val word = if (compared.differenceCount == 1) "difference" else "differences"
                setStatus("Compared ${compared.totalCompared} item(s): ${compared.differenceCount} $word.")
            }.onFailure { error ->
                if (error is CompareCancelledException) {
                    compareError = "The folder comparison was cancelled."
                    setStatus("Folder comparison cancelled.")
                } else {
                    val message = errorText(error)
                    compareError = message
                    setStatus("Compare failed: $message", true)
                }
            }
        }
    }

    fun cancelCompareScan() {
        if (!compareScanning) return
        compareScanner?.requestCancel()
        setStatus("Cancelling folder comparison…")
    }

    fun closeCompare() {
        if (compareApplying) return
        compareGeneration++
        compareScanner?.requestCancel()
        compareScanner = null
        compareScanning = false
        waitRequest = null
        screen = AppScreen.Main
    }

    fun changeCompareDeleteExtras(value: Boolean) {
        if (!compareApplying) compareDeleteExtras = value
    }

    fun requestCompareSync(direction: CompareSyncDirection) {
        if (compareScanning || compareApplying) return
        val result = compareResult ?: return
        val plan = buildComparePlan(result, direction, compareDeleteExtras)
        if (plan.items.isEmpty()) {
            val conflictText = if (plan.conflictCount > 0) {
                " ${plan.conflictCount} type conflict(s) must be resolved manually."
            } else {
                ""
            }
            setStatus("Nothing to sync in that direction.$conflictText")
            return
        }
        if (plan.deletionCount > 0) {
            val target = if (direction == CompareSyncDirection.UPLOAD) "remote" else "local"
            val action = if (direction == CompareSyncDirection.UPLOAD) {
                "make the remote folder match local"
            } else {
                "make the local folder match remote"
            }
            confirmRequest = ConfirmRequest(
                title = "Delete extra $target items?",
                message = "This will $action and permanently delete ${plan.deletionCount} extra destination " +
                    "item(s). Type conflicts stay untouched. This cannot be undone.",
                confirmLabel = "Delete and sync",
                destructive = true
            ) {
                confirmRequest = null
                performCompareSync(plan)
            }
        } else {
            performCompareSync(plan)
        }
    }

    private fun performCompareSync(plan: ComparePlan) {
        if (compareApplying || compareScanning) return
        val local = compareLocalRoot
        val site = connectedSite
        val client = browseClient
        if (local == null || site == null || client == null) {
            setStatus("The comparison is no longer connected. Refresh it and try again.", true)
            return
        }
        val remote = compareRemoteRoot
        val generation = compareGeneration
        compareApplying = true
        waitRequest = WaitRequest(
            title = "Preparing folder sync",
            message = "Creating folders, queuing transfers, and removing extra destination items where requested."
        )
        viewModelScope.launch {
            val prepared = withContext(Dispatchers.IO) {
                runCatching {
                    browseMutex.withLock {
                        prepareCompareSync(client, local, remote, site, plan)
                    }
                }
            }
            waitRequest = null
            compareApplying = false
            if (generation != compareGeneration) return@launch
            prepared.onSuccess { outcome ->
                // The plan is now handed to the queue and delete workers. Leave the
                // comparison when it is requested again by starting a fresh scan.
                compareGeneration++
                compareScanner = null
                compareLocalRoot = null
                screen = AppScreen.Main
                reloadLocal(preserveSelection = true, silent = true)
                if (browseClient === client) {
                    reloadRemote(remotePath, preserveSelection = true, silent = true)
                }
                val deleted = outcome.localDeletes.completed + outcome.remoteDeletes.completed
                val message = buildString {
                    append("Queued ${outcome.queuedTransfers} sync transfer(s)")
                    if (outcome.createdDirectories > 0) {
                        append(", created ${outcome.createdDirectories} folder(s)")
                    }
                    if (deleted > 0) append(", deleted $deleted extra item(s)")
                    append(".")
                }
                if (outcome.failures.isEmpty()) {
                    setStatus(message)
                } else {
                    val preview = outcome.failures.take(3).joinToString("; ")
                    val more = if (outcome.failures.size > 3) " (+${outcome.failures.size - 3} more)" else ""
                    setStatus("$message Some actions failed: $preview$more", true)
                }
            }.onFailure { error ->
                val message = errorText(error)
                compareError = message
                setStatus("Could not prepare folder sync: $message", true)
            }
        }
    }

    /**
     * Runs on an IO thread while the browse connection is locked. File copies are only
     * enqueued; the transfer queue performs them on its own connections.
     */
    private fun prepareCompareSync(
        client: FtpClient,
        localRoot: LocalFs,
        remoteRoot: String,
        site: SiteProfile,
        plan: ComparePlan
    ): CompareSyncResult {
        // The compare scan uses its own connection. The browser connection may have
        // idled out while a large remote tree was scanned, so refresh it before remote
        // folder creation or deletion reuses it.
        client.open()
        val failures = ArrayList<String>()
        var createdDirectories = 0
        val remoteDirectories = plan.items.filter { it.kind == ComparePlanKind.CREATE_REMOTE_DIR }
            .sortedBy { it.remoteRelativePath.count { char -> char == '/' } }
        for (item in remoteDirectories) {
            val path = FtpPaths.normalizeRemoteDirectory(
                joinRemoteRelative(remoteRoot, item.remoteRelativePath)
            )
            client.ensureDirectory(path)
            createdDirectories++
        }
        val localDirectories = plan.items.filter { it.kind == ComparePlanKind.CREATE_LOCAL_DIR }
            .sortedBy { it.localRelativePath.count { char -> char == '/' } }
        for (item in localDirectories) {
            ensureLocalDirectory(localRoot, localSegments(item.localRelativePath))
            createdDirectories++
        }

        var queued = 0
        for (item in plan.items) {
            try {
                when (item.kind) {
                    ComparePlanKind.UPLOAD_FILE -> {
                        val segments = localSegments(item.localRelativePath)
                        val parent = resolveLocalDirectory(localRoot, segments.dropLast(1))
                        val remoteFilePath = joinRemoteRelative(remoteRoot, item.remoteRelativePath)
                        queue.enqueueUploadFile(
                            parent,
                            segments.last(),
                            FtpPaths.getParentRemoteDirectory(remoteFilePath),
                            item.size,
                            site
                        )
                        queued++
                    }
                    ComparePlanKind.DOWNLOAD_FILE -> {
                        val segments = localSegments(item.localRelativePath)
                        val parent = resolveLocalDirectory(localRoot, segments.dropLast(1))
                        val remoteFilePath = joinRemoteRelative(remoteRoot, item.remoteRelativePath)
                        queue.enqueueDownloadFile(
                            FtpPaths.getParentRemoteDirectory(remoteFilePath),
                            remoteFilePath.substringAfterLast('/'),
                            parent,
                            item.size,
                            site
                        )
                        queued++
                    }
                    else -> Unit
                }
            } catch (e: Exception) {
                failures.add("${item.relativePath} - ${errorText(e)}")
            }
        }

        val localDeleteTargets = plan.items
            .filter { it.kind == ComparePlanKind.DELETE_LOCAL }
            .map { DeletePathTarget(it.localRelativePath, it.isDirectory) }
        val localDeletes = deleteLocalTargets(localRoot, localDeleteTargets)
        failures.addAll(localDeletes.failures)

        val remoteDeleteTargets = plan.items
            .filter { it.kind == ComparePlanKind.DELETE_REMOTE }
            .map { DeletePathTarget(it.remoteRelativePath, it.isDirectory) }
        val remoteDeletes = deleteRemoteTargets(
            client,
            remoteRoot,
            remoteDeleteTargets,
            site.trustInvalidCertificate
        )
        failures.addAll(remoteDeletes.failures)
        return CompareSyncResult(
            queuedTransfers = queued,
            createdDirectories = createdDirectories,
            localDeletes = localDeletes,
            remoteDeletes = remoteDeletes,
            failures = failures
        )
    }

    private fun localSegments(relativePath: String): List<String> =
        relativePath.split('/').filter { it.isNotEmpty() }

    private fun resolveLocalDirectory(root: LocalFs, segments: List<String>): LocalFs {
        var current = root
        for (segment in segments) {
            if (!FtpPaths.isValidRemoteName(segment)) {
                throw IOException("The local item name is not valid: $segment")
            }
            current = current.childDirectory(segment)
        }
        return current
    }

    private fun ensureLocalDirectory(root: LocalFs, segments: List<String>): LocalFs {
        var current = root
        for (segment in segments) {
            if (!FtpPaths.isValidRemoteName(segment)) {
                throw IOException("The local item name is not valid: $segment")
            }
            current = try {
                current.childDirectory(segment)
            } catch (e: IOException) {
                current.createDirectory(segment)
                current.childDirectory(segment)
            }
        }
        return current
    }

    private fun joinRemoteRelative(root: String, relativePath: String): String {
        var current = FtpPaths.normalizeRemoteDirectory(root)
        for (segment in localSegments(relativePath)) {
            if (!FtpPaths.isValidRemoteName(segment)) {
                throw IOException("The remote item name is not valid: $segment")
            }
            current = FtpPaths.combineRemotePath(current, segment)
        }
        return FtpPaths.normalizeRemoteFile(current)
    }

    // -------------------------------------------------------------------------
    // Folder chooser helpers
    // -------------------------------------------------------------------------

    fun chooseLocalFolder(fs: LocalFs) {
        navigateLocal(fs)
        screen = AppScreen.Main
    }

    /** Opens a file-backed local folder as the root the built-in Serve server exposes. */
    fun chooseServeRootFolder(fs: LocalFs) {
        val directory = fs.fileDirectory ?: return
        appSettings.serveRoot = directory.path
        persistSettings()
        screen = AppScreen.Serve
    }

    /** Start folder for the Serve receive-folder picker. Only file-backed folders are valid. */
    fun serveFolderPickerStart(): LocalFs? {
        currentLocal?.takeIf { it.fileDirectory != null }?.let { return it }
        provider.openDeviceStorage()?.let { return it }
        return provider.open(provider.defaultLocation())
    }

    fun chooseRemoteFolder(path: String) {
        screen = AppScreen.Main
        navigateRemote(path)
    }

    // -------------------------------------------------------------------------
    // Sites
    // -------------------------------------------------------------------------

    fun siteForEditor(siteId: String?): SiteProfile? {
        if (siteId == null) return null
        return sites.firstOrNull { it.id == siteId }?.cloneSite()
    }

    fun openSiteEditor(siteId: String?) {
        screen = AppScreen.SiteEditor(siteId)
    }

    fun saveSite(site: SiteProfile, isNew: Boolean): Boolean {
        val host = site.host.trim()
        if (host.isEmpty()) {
            setStatus("A server host name is required.", true)
            return false
        }
        val cleanedHost: String
        try {
            cleanedHost = FtpPaths.cleanHost(host)
        } catch (e: Exception) {
            setStatus(errorText(e), true)
            return false
        }
        if (site.port !in 1..65535) {
            setStatus("The port must be between 1 and 65535.", true)
            return false
        }
        val name = site.name.trim().ifBlank { cleanedHost }
        val normalized = site.copy(
            id = if (isNew || site.id.isBlank()) UUID.randomUUID().toString().replace("-", "") else site.id,
            name = name,
            host = cleanedHost,
            protocol = if (site.useTls) "ftps" else "ftp",
            remotePath = FtpPaths.normalizeRemoteDirectory(site.remotePath),
            localPath = site.localPath.trim()
        )
        val updated = sites.toMutableList()
        val index = updated.indexOfFirst { it.id == normalized.id }
        if (index >= 0) updated[index] = normalized else updated.add(normalized)
        sites = updated.toList()
        // While a connection is active, keep that site selected in the header. The new
        // or edited profile becomes selectable from the Sites screen (Connect switches).
        selectedSiteId = if (connectedSiteId != null && connectedSiteId != normalized.id) {
            connectedSiteId!!
        } else {
            normalized.id
        }
        saveSitesOrReport()
        persistSettings()
        setStatus("Saved site \"${normalized.name}\".")
        screen = AppScreen.Sites
        return true
    }

    /**
     * Creates the site encoded by a Serve receiver QR code and connects to it.
     * The site is kept even if the first connection attempt fails.
     */
    fun importReceiverSite(invite: ReceiverInvite): Boolean {
        val id = UUID.randomUUID().toString().replace("-", "")
        val site = invite.toSiteProfile(receiverSiteName()).copy(id = id)
        if (!saveSite(site, isNew = false)) return false
        connectSite(id)
        return true
    }

    fun deleteSite(siteId: String) {
        val site = sites.firstOrNull { it.id == siteId } ?: return
        if (connectedSiteId == siteId) disconnect(silent = true)
        sites = sites.filter { it.id != siteId }
        if (selectedSiteId == siteId) {
            selectedSiteId = sites.firstOrNull()?.id ?: ""
        }
        saveSitesOrReport()
        persistSettings()
        setStatus("Deleted site \"${site.name}\".")
        if (screen is AppScreen.SiteEditor) screen = AppScreen.Sites
    }

    fun duplicateSite(siteId: String) {
        val source = sites.firstOrNull { it.id == siteId } ?: return
        val names = sites.map { it.name }
        val copy = source.cloneSite().copy(
            id = UUID.randomUUID().toString().replace("-", ""),
            name = SiteStorage.makeUniqueName("${source.name} copy", names)
        )
        sites = sites + copy
        saveSitesOrReport()
        setStatus("Duplicated site as \"${copy.name}\".")
    }

    fun exportSitesJson(includePasswords: Boolean): String = storage.exportSitesJson(sites, includePasswords)

    fun exportSitesToUri(uri: Uri, includePasswords: Boolean) {
        val json = exportSitesJson(includePasswords)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val stream = app.contentResolver.openOutputStream(uri)
                        ?: throw IOException("Could not open the export file.")
                    stream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                }
            }
            result.onSuccess {
                setStatus("Exported ${sites.size} site(s)${if (includePasswords) " with passwords" else ""}.")
            }.onFailure { e ->
                setStatus("Could not export sites: ${errorText(e)}", true)
            }
        }
    }

    fun importSitesFromUri(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = app.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: throw IOException("Could not open the import file.")
                    storage.importSitesJson(text)
                }
            }
            result.onSuccess { imported ->
                val existing = sites.toMutableList()
                val names = existing.map { it.name }.toMutableList()
                for (site in imported.sites) {
                    site.name = SiteStorage.makeUniqueName(site.name, names)
                    names.add(site.name)
                    existing.add(site)
                }
                sites = existing.toList()
                if (selectedSiteId.isBlank() && sites.isNotEmpty()) selectedSiteId = sites.first().id
                saveSitesOrReport()
                persistSettings()
                val skippedText = if (imported.skipped > 0) ", skipped ${imported.skipped} invalid" else ""
                setStatus("Imported ${imported.sites.size} site(s)$skippedText.")
            }.onFailure { e ->
                setStatus("Could not import sites: ${errorText(e)}", true)
            }
        }
    }

    fun importSitesFromText(text: String) {
        viewModelScope.launch {
            val result = runCatching { storage.importSitesJson(text) }
            result.onSuccess { imported ->
                val existing = sites.toMutableList()
                val names = existing.map { it.name }.toMutableList()
                for (site in imported.sites) {
                    site.name = SiteStorage.makeUniqueName(site.name, names)
                    names.add(site.name)
                    existing.add(site)
                }
                sites = existing.toList()
                if (selectedSiteId.isBlank() && sites.isNotEmpty()) selectedSiteId = sites.first().id
                saveSitesOrReport()
                persistSettings()
                setStatus("Imported ${imported.sites.size} site(s).")
            }.onFailure { e ->
                setStatus("Could not import sites: ${errorText(e)}", true)
            }
        }
    }

    suspend fun testConnection(site: SiteProfile): Result<Int> {
        val remoteFolderError = FtpPaths.remoteFolderInputError(site.remotePath)
        if (remoteFolderError != null) return Result.failure(IllegalArgumentException(remoteFolderError))
        if (!hasLocalNetworkAccess(app)) {
            return Result.failure(
                IllegalStateException("Allow Nearby devices access so PowerFTP can connect to devices on your Wi-Fi.")
            )
        }
        return withContext(Dispatchers.IO) {
            runCatching {
                val client = FtpClient(site.cloneSite())
                try {
                    client.open()
                    val entries = client.list(FtpPaths.normalizeRemoteDirectory(site.remotePath))
                    entries.size
                } finally {
                    try { client.close() } catch (_: Exception) {}
                }
            }
        }
    }

    fun currentLocalPathEncoded(): String = currentLocal?.let { provider.encode(it.location) } ?: ""

    fun currentLocalDisplayPath(): String = currentLocal?.displayPath ?: ""

    fun localFsForAppStorage(): LocalFs? = provider.open(provider.defaultLocation())

    fun localFsForDeviceStorage(): LocalFs? = provider.openDeviceStorage()

    fun deviceStoragePath(): String = provider.deviceStoragePath()

    fun requestStorageAccessPrompt() {
        storageAccessPromptRequest += 1
    }

    fun openDeviceStorage(): Boolean {
        val fs = provider.openDeviceStorage()
        if (fs != null) {
            navigateLocal(fs)
            return true
        }
        if (!hasBroadStorageAccess(app)) {
            requestStorageAccessPrompt()
            setStatus("Allow storage access to browse device storage.")
            return false
        }
        setStatus("Device storage is not available.", true)
        return false
    }

    fun localFsForMounted(place: MountedPlace): LocalFs? = provider.openOrNull(provider.mountedRoot(place))

    fun localFsForEncoded(encoded: String): LocalFs? =
        provider.openOrNull(provider.decode(encoded))

    fun encodeLocalLocation(location: LocalLocation): String = provider.encode(location)

    fun describeLocalPath(encoded: String): String {
        if (encoded.isBlank()) return ""
        val location = provider.decode(encoded) ?: return encoded
        return when (location) {
            is LocalLocation.FileDir -> location.path
            is LocalLocation.SafDir -> location.treeLabel
        }
    }

    fun currentLocalIsSaf(): Boolean = currentLocal is SafLocalFs

    fun currentLocalIsFile(): Boolean = currentLocal?.fileDirectory != null

    fun currentLocalForServing(): File? = currentLocal?.fileDirectory

    // -------------------------------------------------------------------------
    // Mounted device folders (SAF)
    // -------------------------------------------------------------------------

    fun addMountedTree(uri: Uri) {
        mountTreeForPicker(uri) { place ->
            if (place == null) return@mountTreeForPicker
            val rootLocation = provider.mountedRoot(place)
            val fs = provider.openOrNull(rootLocation)
            if (fs != null) {
                setStatus("Mounted \"${place.name}\".")
                navigateLocal(fs)
            } else {
                setStatus("Mounted \"${place.name}\", but it could not be opened.", true)
            }
        }
    }

    /**
     * Persists access to a folder chosen with the system folder picker and reports the
     * new mount. Used both by the Places dialog and by the startup-folder browser.
     */
    fun mountTreeForPicker(uri: Uri, onResult: (MountedPlace?) -> Unit) {
        viewModelScope.launch {
            val place = withContext(Dispatchers.IO) { provider.addMountedTree(uri) }
            if (place == null) {
                setStatus("Could not keep access to that folder. Choose a folder on this device and allow access.", true)
                onResult(null)
                return@launch
            }
            if (mountedPlaces.none { it.treeUri == place.treeUri }) {
                mountedPlaces = mountedPlaces + place
                persistSettings()
            }
            onResult(place)
        }
    }

    fun navigateToDefaultLocal() {
        provider.open(provider.defaultLocation())?.let { navigateLocal(it) }
    }

    fun navigateToMounted(place: MountedPlace) {
        val fs = provider.openOrNull(provider.mountedRoot(place))
        if (fs != null) navigateLocal(fs)
        else setStatus("The mounted folder \"${place.name}\" is not available. Mount it again.", true)
    }

    fun removeMounted(place: MountedPlace) {
        val current = currentLocal
        if (current is SafLocalFs && current.location.treeUri == place.treeUri) {
            navigateToDefaultLocal()
        }
        provider.releaseMounted(place)
        mountedPlaces = mountedPlaces.filter { it.treeUri != place.treeUri }
        persistSettings()
        setStatus("Unmounted \"${place.name}\".")
    }

    // -------------------------------------------------------------------------
    // Serve mode
    // -------------------------------------------------------------------------

    fun serveDefaults(): AppSettings = appSettings.copySettings()

    fun defaultServeRoot(): String {
        val saved = appSettings.serveRoot
        if (saved.isNotBlank() && File(saved).isDirectory) return saved
        if (Environment.getExternalStorageState() == Environment.MEDIA_MOUNTED) {
            val externalRoot = Environment.getExternalStorageDirectory()
            if (externalRoot != null && externalRoot.path.isNotBlank()) {
                return externalRoot.path + File.separator
            }
        }
        currentLocal?.fileDirectory?.let { return it.path }
        return provider.appRoot.path
    }

    /**
     * True when the receive folder is outside the app's private storage area and the app
     * therefore needs broad storage access to read and write it.
     */
    fun serveRootNeedsBroadStorageAccess(path: String): Boolean {
        if (path.isBlank()) return false
        return try {
            val target = File(path).canonicalFile
            val appRoot = provider.appRoot.canonicalFile
            target != appRoot && !target.path.startsWith(appRoot.path + File.separator)
        } catch (_: Exception) {
            true
        }
    }

    fun updateServeSettings(config: ServeConfig) {
        appSettings.serveRoot = config.rootPath
        appSettings.serveUsername = config.username
        appSettings.servePassword = config.password
        appSettings.servePort = config.port
        appSettings.serveUseTls = config.useTls
        persistSettings()
    }

    fun startServe(config: ServeConfig) {
        updateServeSettings(config)
        FtpServerService.start(app, config)
    }

    fun stopServe() {
        FtpServerService.stop(app)
    }

    fun appRootPath(): String = provider.appRoot.path

    // -------------------------------------------------------------------------
    // App updates
    // -------------------------------------------------------------------------

    fun checkForUpdatesIfNeeded() {
        if (!updateChecked && !updateChecking && !updateDownloading) checkForUpdates()
    }

    fun checkForUpdates() {
        if (updateChecking || updateDownloading) return
        updateChecking = true
        updateChecked = false
        updateError = ""
        updateRelease = null
        updateReadyFile = null
        updateProgress = 0f
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { UpdateChecker.fetchLatestRelease() }
            }
            updateChecking = false
            updateChecked = true
            result.onSuccess { release ->
                updateRelease = release.takeIf {
                    UpdateChecker.isNewer(it.version, BuildConfig.VERSION_NAME)
                }
            }.onFailure { error ->
                updateError = "Could not check for updates: ${errorText(error)}"
            }
        }
    }

    fun downloadUpdate() {
        val release = updateRelease ?: return
        if (updateDownloading || updateChecking) return
        updateDownloading = true
        updateProgress = 0f
        updateError = ""
        updateReadyFile = null
        viewModelScope.launch {
            var lastProgressAt = 0L
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val directory = File(app.cacheDir, "updates").apply { mkdirs() }
                    val safeVersion = release.version.replace(Regex("[^0-9A-Za-z._-]"), "_")
                    val target = File(directory, "PowerFTP-kotlin-$safeVersion.apk")
                    UpdateChecker.downloadReleaseApk(release, target) { downloaded, total ->
                        val now = System.currentTimeMillis()
                        if (now - lastProgressAt >= 120 || (total > 0L && downloaded >= total)) {
                            lastProgressAt = now
                            val fraction = if (total > 0L) {
                                (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                            } else {
                                -1f
                            }
                            viewModelScope.launch {
                                if (updateDownloading) updateProgress = fraction
                            }
                        }
                    }
                    target
                }
            }
            updateDownloading = false
            result.onSuccess { file ->
                updateProgress = 1f
                updateReadyFile = file
                setStatus("PowerFTP Kotlin ${release.version} is ready to install.")
            }.onFailure { error ->
                updateProgress = 0f
                updateError = "Could not download the update: ${errorText(error)}"
            }
        }
    }

    fun installUpdate() {
        val release = updateRelease ?: return
        val file = updateReadyFile
        if (file == null || !file.isFile) {
            updateError = "Download the update before installing it."
            updateReadyFile = null
            return
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !app.packageManager.canRequestPackageInstalls()
            ) {
                updateError = "Allow PowerFTP Kotlin to install apps, then tap Install update again."
                val settingsIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${app.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                app.startActivity(settingsIntent)
                return
            }
            val uri = FileProvider.getUriForFile(app, app.packageName + ".files", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, UpdateChecker.APK_MIME_TYPE)
                clipData = android.content.ClipData.newRawUri("update", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            app.startActivity(intent)
            updateError = ""
        } catch (error: Exception) {
            updateError = "Could not open the installer: ${errorText(error)}"
        }
    }

    // -------------------------------------------------------------------------
    // Dialogs and lifecycle
    // -------------------------------------------------------------------------

    private fun observeTransferActivity() {
        viewModelScope.launch {
            var active = false
            queue.jobs.collect { jobs ->
                val nowActive = jobs.any {
                    it.status == TransferStatus.QUEUED || it.status == TransferStatus.RUNNING
                }
                if (nowActive != active) {
                    active = nowActive
                    setTransferWakeLock(active)
                }
                if (nowActive) {
                    refreshQueuePanesIfDue()
                } else {
                    synchronized(queuePaneRefreshLock) { lastQueuePaneRefreshAt = 0L }
                }
            }
        }
    }

    @SuppressLint("WakelockTimeout")
    private fun setTransferWakeLock(active: Boolean) {
        try {
            if (active) {
                val lock = transferWakeLock ?: powerManager
                    ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PowerFTP:transfer")
                    ?.apply { setReferenceCounted(false) }
                    ?.also { transferWakeLock = it }
                if (lock != null && !lock.isHeld) lock.acquire()
            } else {
                releaseTransferWakeLock()
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseTransferWakeLock() {
        val lock = transferWakeLock
        transferWakeLock = null
        if (lock != null && lock.isHeld) {
            try { lock.release() } catch (_: Exception) {}
        }
    }

    fun dismissConfirm() {
        confirmRequest = null
    }

    override fun onCleared() {
        releaseTransferWakeLock()
        super.onCleared()
        try { browseClient?.cancel() } catch (_: Exception) {}
        browseClient = null
        try { queue.close() } catch (_: Exception) {}
        try { FtpServerService.stop(app) } catch (_: Exception) {}
    }
}
