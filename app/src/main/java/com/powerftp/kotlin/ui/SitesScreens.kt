package com.powerftp.kotlin.ui

import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerftp.kotlin.R
import com.powerftp.kotlin.app.AppScreen
import com.powerftp.kotlin.app.AppViewModel
import com.powerftp.kotlin.core.FtpClient
import com.powerftp.kotlin.core.FtpPaths
import com.powerftp.kotlin.core.FileEntry
import com.powerftp.kotlin.core.LocalFs
import com.powerftp.kotlin.core.ReceiverLink
import com.powerftp.kotlin.core.SiteProfile
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SitesScreen(vm: AppViewModel, onExport: () -> Unit, onImport: () -> Unit) {
    val colors = PfTheme.colors
    val tv = LocalTvMode.current
    val initialFocus = remember { FocusRequester() }
    var pendingDelete by remember { mutableStateOf<SiteProfile?>(null) }

    BackHandler { vm.go(AppScreen.Main) }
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
                title = "Saved sites",
                subtitle = "Save server details once, then connect with one tap.",
                onBack = { vm.go(AppScreen.Main) }
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PfButton(
                    text = "New site",
                    onClick = { vm.openSiteEditor(null) },
                    icon = R.drawable.ic_plus,
                    style = PfButtonStyle.PRIMARY,
                    compact = true,
                    modifier = if (vm.sites.isEmpty()) Modifier.focusRequester(initialFocus) else Modifier
                )
                PfButton(
                    text = "Import",
                    onClick = onImport,
                    icon = R.drawable.ic_download,
                    style = PfButtonStyle.SECONDARY,
                    compact = true
                )
                PfButton(
                    text = "Export",
                    onClick = onExport,
                    icon = R.drawable.ic_upload,
                    style = PfButtonStyle.SECONDARY,
                    compact = true
                )
            }
            Spacer(Modifier.height(8.dp))
            if (vm.sites.isEmpty()) {
                PfCard(Modifier.weight(1f).fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            Modifier
                                .size(58.dp)
                                .clip(CircleShape)
                                .background(colors.accentSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            PfIcon(R.drawable.ic_sites, null, Modifier.size(28.dp), colors.accent)
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "No saved sites yet",
                            color = colors.textPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Create a site for an FTP or FTPS server, or import a PowerFTP-sites.json export from PowerFTP for Windows.",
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
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(vm.sites, key = { _, site -> site.id }) { index, site ->
                        SiteCard(
                            vm = vm,
                            site = site,
                            connectFocus = if (index == 0) initialFocus else null,
                            onDelete = { pendingDelete = site }
                        )
                    }
                }
            }
            PfStatusLine(vm)
        }
    }

    pendingDelete?.let { site ->
        ConfirmDialog(
            title = "Delete site?",
            message = "Delete \"${site.name}\"? Its saved connection details and encrypted password will be removed. This cannot be undone.",
            confirmLabel = "Delete site",
            destructive = true,
            onConfirm = {
                pendingDelete = null
                vm.deleteSite(site.id)
            },
            onDismiss = { pendingDelete = null }
        )
    }
}

@Composable
private fun SiteCard(
    vm: AppViewModel,
    site: SiteProfile,
    connectFocus: FocusRequester?,
    onDelete: () -> Unit
) {
    val colors = PfTheme.colors
    PfCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(colors.accentSoft),
                    contentAlignment = Alignment.Center
                ) {
                    PfIcon(R.drawable.ic_sites, null, Modifier.size(20.dp), colors.accent)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = site.name,
                        color = colors.textPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${site.protocolLabel}  ·  ${site.endpointLabel}",
                        color = colors.textSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Remote folder: ${site.remotePath}",
                        color = colors.textMuted,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                if (site.id == vm.connectedSiteId) {
                    PfPill("Connected", colors.success, colors.success.copy(alpha = 0.14f))
                } else if (site.id == vm.selectedSiteId) {
                    PfPill("Current", colors.accent, colors.accentSoft)
                }
            }
            Spacer(Modifier.height(10.dp))
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (maxWidth < 470.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SiteConnectButton(vm, site, connectFocus)
                            SiteEditButton(vm, site)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SiteDuplicateButton(vm, site)
                            SiteDeleteButton(onDelete)
                        }
                    }
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SiteConnectButton(vm, site, connectFocus)
                        SiteEditButton(vm, site)
                        SiteDuplicateButton(vm, site)
                        SiteDeleteButton(onDelete)
                    }
                }
            }
        }
    }
}

@Composable
private fun SiteConnectButton(vm: AppViewModel, site: SiteProfile, connectFocus: FocusRequester?) {
    var buttonModifier: Modifier = Modifier
    if (connectFocus != null) buttonModifier = buttonModifier.focusRequester(connectFocus)
    PfButton(
        text = if (site.id == vm.connectedSiteId) "Connected" else "Connect",
        onClick = { vm.connectSite(site.id) },
        style = if (site.id == vm.connectedSiteId) PfButtonStyle.SECONDARY else PfButtonStyle.PRIMARY,
        compact = true,
        enabled = !vm.connecting,
        modifier = buttonModifier
    )
}

@Composable
private fun SiteEditButton(vm: AppViewModel, site: SiteProfile) {
    PfButton(
        text = "Edit",
        onClick = { vm.openSiteEditor(site.id) },
        icon = R.drawable.ic_edit,
        style = PfButtonStyle.SECONDARY,
        compact = true
    )
}

@Composable
private fun SiteDuplicateButton(vm: AppViewModel, site: SiteProfile) {
    PfButton(
        text = "Duplicate",
        onClick = { vm.duplicateSite(site.id) },
        icon = R.drawable.ic_plus,
        style = PfButtonStyle.SECONDARY,
        compact = true
    )
}

@Composable
private fun SiteDeleteButton(onDelete: () -> Unit) {
    PfButton(
        text = "Delete",
        onClick = onDelete,
        icon = R.drawable.ic_delete,
        style = PfButtonStyle.GHOST,
        compact = true
    )
}

@Composable
fun SiteEditorScreen(vm: AppViewModel, siteId: String?) {
    val colors = PfTheme.colors
    val tv = LocalTvMode.current
    val scope = rememberCoroutineScope()
    val isNew = siteId == null
    val initial = remember(siteId) { vm.siteForEditor(siteId) ?: SiteProfile() }
    val initialSafDisplay = remember(siteId) {
        if (initial.localPath.startsWith("pfmsaf:")) {
            vm.localFsForEncoded(initial.localPath)?.displayPath ?: vm.describeLocalPath(initial.localPath)
        } else {
            null
        }
    }

    var name by remember { mutableStateOf(initial.name) }
    var host by remember { mutableStateOf(initial.host) }
    var portText by remember { mutableStateOf(initial.port.toString()) }
    var protocolIndex by remember { mutableStateOf(if (initial.useTls) 1 else 0) }
    var username by remember { mutableStateOf(initial.username) }
    var password by remember { mutableStateOf(initial.password) }
    var showPassword by remember { mutableStateOf(false) }
    var remotePath by remember { mutableStateOf(initial.remotePath.ifBlank { "/" }) }
    var localDisplay by remember { mutableStateOf(initialSafDisplay ?: initial.localPath) }
    var localEncoded by remember { mutableStateOf(initial.localPath) }
    var safDisplay by remember { mutableStateOf(initialSafDisplay) }
    var safEncoded by remember { mutableStateOf(if (initialSafDisplay != null) initial.localPath else null) }
    var passiveMode by remember { mutableStateOf(initial.passiveMode) }
    var trustInvalid by remember { mutableStateOf(initial.trustInvalidCertificate) }
    var testing by remember { mutableStateOf(false) }
    var testMessage by remember { mutableStateOf<String?>(null) }
    var testError by remember { mutableStateOf(false) }
    var showStartupFolderDialog by remember { mutableStateOf(false) }
    val nameFocus = remember { FocusRequester() }
    val startupFolderFocus = remember { FocusRequester() }
    val context = LocalContext.current
    val hasCamera = remember(context) {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
    }
    var scanNotice by remember { mutableStateOf<String?>(null) }

    fun handleScanContents(contents: String) {
        val invite = ReceiverLink.parse(contents)
        if (invite == null) {
            scanNotice = "That QR code is not a PowerFTP receiver invite."
            return
        }
        if (!vm.importReceiverSite(invite)) {
            scanNotice = vm.statusMessage.ifBlank { "Could not create the receiver site." }
        }
    }

    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.takeIf { it.isNotBlank() }?.let { handleScanContents(it) }
    }

    fun launchScanner() {
        val options = ScanOptions().apply {
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            setPrompt("Scan the PowerFTP receiver QR code")
            setBeepEnabled(false)
            setOrientationLocked(false)
            setBarcodeImageEnabled(false)
        }
        runCatching { scanLauncher.launch(options) }.onFailure { error ->
            scanNotice = error.message?.takeIf { it.isNotBlank() } ?: "Could not open the camera."
        }
    }

    BackHandler(enabled = !showStartupFolderDialog) { vm.go(AppScreen.Sites) }
    LaunchedEffect(Unit) {
        if (tv) {
            delay(150)
            runCatching { nameFocus.requestFocus() }
        }
    }

    fun makeDraft(): SiteProfile? {
        if (host.trim().isEmpty()) {
            testMessage = "A server host name is required."
            testError = true
            return null
        }
        val port = portText.trim().toIntOrNull()
        if (port == null || port !in 1..65535) {
            testMessage = "The port must be a number between 1 and 65535."
            testError = true
            return null
        }
        val remoteFolderError = FtpPaths.remoteFolderInputError(remotePath)
        if (remoteFolderError != null) {
            testMessage = remoteFolderError
            testError = true
            return null
        }
        return SiteProfile(
            id = initial.id,
            name = name.trim(),
            host = host.trim(),
            port = port,
            protocol = if (protocolIndex == 1) "ftps" else "ftp",
            username = username,
            password = password,
            remotePath = remotePath.trim().ifBlank { "/" },
            localPath = localEncoded,
            passiveMode = passiveMode,
            trustInvalidCertificate = trustInvalid
        )
    }

    fun closeStartupFolderDialog() {
        showStartupFolderDialog = false
        if (tv) {
            scope.launch {
                delay(120)
                runCatching { startupFolderFocus.requestFocus() }
            }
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
                title = if (isNew) "New site" else "Edit site",
                subtitle = "Save these settings and connect with one tap. Passwords are encrypted on this device.",
                onBack = { vm.go(AppScreen.Sites) },
                trailing = {
                    if (isNew && hasCamera) {
                        PfButton(
                            text = "Scan QR",
                            onClick = { launchScanner() },
                            icon = R.drawable.ic_qr_scan,
                            style = PfButtonStyle.SECONDARY,
                            compact = true
                        )
                    }
                }
            )
            Spacer(Modifier.height(6.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FormLabel("Site name")
                PfTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = "e.g. My web server",
                    focusRequester = nameFocus
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(Modifier.weight(1f)) {
                        FormLabel("Protocol")
                        Spacer(Modifier.height(4.dp))
                        PfSegmented(
                            options = listOf("FTP", "FTPS (TLS)"),
                            selectedIndex = protocolIndex,
                            onSelected = { index ->
                                protocolIndex = index
                                val portValue = portText.trim().toIntOrNull()
                                if (portValue == 21 || portValue == 990 || portValue == 2121) {
                                    // Keep the existing port; FTP and explicit FTPS usually
                                    // share the control port.
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Column(Modifier.width(108.dp)) {
                        FormLabel("Port")
                        Spacer(Modifier.height(4.dp))
                        PfTextField(
                            value = portText,
                            onValueChange = { value -> portText = value.filter { it.isDigit() }.take(5) },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = "21",
                            keyboardType = KeyboardType.Number
                        )
                    }
                }
                FormLabel("Host")
                PfTextField(
                    value = host,
                    onValueChange = { host = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = "ftp.example.com or 203.0.113.10"
                )
                FormLabel("Username")
                PfTextField(
                    value = username,
                    onValueChange = { username = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = "Leave blank for anonymous"
                )
                FormLabel("Password")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PfTextField(
                        value = password,
                        onValueChange = { password = it },
                        modifier = Modifier.weight(1f),
                        placeholder = "Password",
                        password = !showPassword
                    )
                    PfButton(
                        text = if (showPassword) "Hide" else "Show",
                        onClick = { showPassword = !showPassword },
                        style = PfButtonStyle.SECONDARY,
                        compact = false
                    )
                }
                FormLabel("Remote folder")
                PfTextField(
                    value = remotePath,
                    onValueChange = { remotePath = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = "/"
                )
                Text(
                    text = "This is a folder on the FTP server, not on this device. For a PowerFTP Serve receiver use /; the receive folder is the server root.",
                    color = colors.textMuted,
                    fontSize = 10.sp,
                    lineHeight = 14.sp
                )
                FormLabel("Local folder (optional)")
                PfTextField(
                    value = localDisplay,
                    onValueChange = { text ->
                        localDisplay = text
                        localEncoded = if (safEncoded != null && safDisplay != null && text == safDisplay) {
                            safEncoded!!
                        } else {
                            text.trim()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = "Optional: local folder opened after connecting"
                )
                PfButton(
                    text = "Select startup folder",
                    onClick = { showStartupFolderDialog = true },
                    icon = R.drawable.ic_folder,
                    style = PfButtonStyle.SECONDARY,
                    compact = true,
                    modifier = Modifier.focusRequester(startupFolderFocus)
                )
                Text(
                    text = "The site opens in this folder after connecting. Select startup folder to browse device storage, app storage, or a mounted device folder; a local path can also be typed above.",
                    color = colors.textMuted,
                    fontSize = 10.sp,
                    lineHeight = 14.sp
                )
                PfToggle(
                    label = "Passive mode",
                    checked = passiveMode,
                    onChange = { passiveMode = it }
                )
                PfToggle(
                    label = "Trust invalid TLS certificate",
                    checked = trustInvalid,
                    onChange = { trustInvalid = it }
                )
                Text(
                    text = "FTPS uses explicit TLS (AUTH TLS) on the selected port; implicit FTPS is not supported. Passive mode is recommended behind firewalls and NAT routers. Only enable certificate trust for servers you control.",
                    color = colors.textMuted,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
                testMessage?.let { message ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background((if (testError) colors.danger else colors.success).copy(alpha = 0.12f))
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = message,
                            color = if (testError) colors.danger else colors.success,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PfButton(
                    text = "Cancel",
                    onClick = { vm.go(AppScreen.Sites) },
                    style = PfButtonStyle.SECONDARY,
                    dense = true,
                    modifier = Modifier.weight(1f)
                )
                PfButton(
                    text = if (testing) "Testing…" else "Test connection",
                    onClick = {
                        val draft = makeDraft() ?: return@PfButton
                        testing = true
                        testMessage = null
                        testError = false
                        scope.launch {
                            val result = vm.testConnection(draft)
                            testing = false
                            result.onSuccess { count ->
                                testError = false
                                testMessage = "Connection OK: $count item(s) in ${FtpPaths.normalizeRemoteDirectory(draft.remotePath)}."
                            }.onFailure { error ->
                                testError = true
                                testMessage = "Test failed: ${FtpClient.describeException(error, draft.trustInvalidCertificate)}"
                            }
                        }
                    },
                    style = PfButtonStyle.SECONDARY,
                    enabled = !testing,
                    dense = true,
                    modifier = Modifier.weight(1.35f)
                )
                PfButton(
                    text = "Save site",
                    onClick = {
                        val draft = makeDraft() ?: return@PfButton
                        testing = true
                        val saved = vm.saveSite(draft, isNew)
                        testing = false
                        if (!saved) {
                            testMessage = vm.statusMessage
                            testError = true
                        }
                    },
                    icon = R.drawable.ic_check,
                    style = PfButtonStyle.PRIMARY,
                    enabled = !testing,
                    dense = true,
                    modifier = Modifier.weight(1.15f)
                )
            }
        }
        if (showStartupFolderDialog) {
            StartupFolderDialog(
                vm = vm,
                initialEncoded = localEncoded,
                onDismiss = { closeStartupFolderDialog() },
                onSelect = { fs ->
                    val encoded = vm.encodeLocalLocation(fs.location)
                    localDisplay = fs.displayPath
                    localEncoded = encoded
                    if (encoded.startsWith("pfmsaf:")) {
                        safDisplay = fs.displayPath
                        safEncoded = encoded
                    } else {
                        safDisplay = null
                        safEncoded = null
                    }
                    testMessage = null
                    testError = false
                    closeStartupFolderDialog()
                }
            )
        }
        scanNotice?.let { message ->
            PfDialogCard(onDismiss = { scanNotice = null }) {
                Text(
                    text = "Scan failed",
                    color = colors.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = message,
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
                Spacer(Modifier.height(14.dp))
                PfButton(
                    text = "Close",
                    onClick = { scanNotice = null },
                    style = PfButtonStyle.SECONDARY,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun StartupFolderDialog(
    vm: AppViewModel,
    initialEncoded: String,
    onDismiss: () -> Unit,
    onSelect: (LocalFs) -> Unit
) {
    val colors = PfTheme.colors
    val tv = LocalTvMode.current
    val scope = rememberCoroutineScope()
    val firstFocus = remember { FocusRequester() }
    var current by remember {
        mutableStateOf(
            vm.localFsForEncoded(initialEncoded)
                ?: vm.currentLocal
                ?: vm.localFsForAppStorage()
        )
    }
    var entries by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var folderError by remember { mutableStateOf<String?>(null) }
    val parent = remember(current) {
        try {
            current?.parentDirectory()
        } catch (_: Exception) {
            null
        }
    }

    val addFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            vm.mountTreeForPicker(uri) { place ->
                if (place == null) {
                    folderError = "Could not add that folder."
                } else {
                    val fs = vm.localFsForMounted(place)
                    if (fs != null) {
                        folderError = null
                        current = fs
                    } else {
                        folderError = "Mounted \"${place.name}\", but it could not be opened."
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (tv) {
            delay(140)
            runCatching { firstFocus.requestFocus() }
        }
    }

    LaunchedEffect(current) {
        val fs = current
        if (fs == null) {
            entries = emptyList()
            loading = false
            folderError = "No local folder is available."
            return@LaunchedEffect
        }
        loading = true
        folderError = null
        val result = withContext(Dispatchers.IO) { runCatching { fs.listEntries() } }
        if (current !== fs) return@LaunchedEffect
        result.onSuccess { list ->
            entries = list
                .filter { it.isDirectory && (vm.showHiddenFiles || !it.isHidden) }
                .sortedBy { it.name.lowercase() }
        }.onFailure { error ->
            entries = emptyList()
            folderError = error.message?.takeIf { it.isNotBlank() } ?: "Could not read this folder."
        }
        loading = false
    }

    fun chooseRoot(fs: LocalFs?) {
        if (fs != null) {
            folderError = null
            current = fs
        } else {
            folderError = "That folder is not available."
        }
    }

    fun openFolder(name: String) {
        val fs = current ?: return
        loading = true
        folderError = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { fs.childDirectory(name) } }
            if (current !== fs) return@launch
            result.onSuccess { current = it }.onFailure { error ->
                loading = false
                folderError = error.message?.takeIf { it.isNotBlank() } ?: "Could not open this folder."
            }
        }
    }

    val canSelect = current != null && !loading && folderError == null
    PfDialogCard(onDismiss = onDismiss, maxWidth = 620.dp) {
        Text(
            text = "Select startup folder",
            color = colors.textPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = "Pick a folder for this site's local start folder.",
            color = colors.textSecondary,
            fontSize = 12.sp,
            lineHeight = 16.sp
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PfButton(
                text = "App storage",
                onClick = { chooseRoot(vm.localFsForAppStorage()) },
                icon = R.drawable.ic_folder,
                style = PfButtonStyle.SECONDARY,
                compact = true,
                modifier = Modifier.focusRequester(firstFocus)
            )
            PfButton(
                text = "Device storage",
                onClick = {
                    val fs = vm.localFsForDeviceStorage()
                    if (fs != null) {
                        chooseRoot(fs)
                    } else {
                        vm.requestStorageAccessPrompt()
                        folderError = "Allow storage access to browse device storage."
                    }
                },
                icon = R.drawable.ic_sites,
                style = PfButtonStyle.SECONDARY,
                compact = true
            )
            vm.mountedPlaces.forEach { place ->
                PfButton(
                    text = place.name,
                    onClick = { chooseRoot(vm.localFsForMounted(place)) },
                    style = PfButtonStyle.SECONDARY,
                    compact = true
                )
            }
            PfButton(
                text = "Add device folder…",
                onClick = {
                    try {
                        addFolderLauncher.launch(null)
                    } catch (_: Exception) {
                        folderError = "Could not open the folder picker."
                    }
                },
                icon = R.drawable.ic_plus,
                style = PfButtonStyle.GHOST,
                compact = true
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PfIconButton(
                icon = R.drawable.ic_arrow_up,
                contentDescription = "Up one folder",
                onClick = {
                    if (parent != null) {
                        folderError = null
                        current = parent
                    }
                },
                enabled = parent != null,
                size = 38.dp
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.surfaceAlt)
                    .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = current?.displayPath ?: "No folder selected",
                    color = colors.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        HorizontalDivider(color = colors.border)
        Spacer(Modifier.height(2.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 110.dp, max = 190.dp)
        ) {
            when {
                loading && entries.isEmpty() -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = colors.accent,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(26.dp)
                    )
                }
                folderError != null -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = folderError ?: "Could not read this folder.",
                        color = colors.danger,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        textAlign = TextAlign.Center
                    )
                }
                entries.isEmpty() -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No subfolders.",
                        color = colors.textSecondary,
                        fontSize = 13.sp
                    )
                }
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(entries, key = { _, entry -> entry.name }) { _, entry ->
                        PfOptionRow(
                            text = entry.name,
                            icon = R.drawable.ic_folder,
                            onClick = { openFolder(entry.name) }
                        )
                    }
                }
            }
            if (loading && entries.isNotEmpty()) {
                PfProgressBar(
                    progress = null,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                )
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
                onClick = onDismiss,
                style = PfButtonStyle.SECONDARY,
                compact = true
            )
            Spacer(Modifier.width(8.dp))
            PfButton(
                text = "Select this folder",
                onClick = { current?.let(onSelect) },
                icon = R.drawable.ic_check,
                style = PfButtonStyle.PRIMARY,
                compact = true,
                enabled = canSelect
            )
        }
    }
}

@Composable
fun FormLabel(text: String) {
    Text(
        text = text,
        color = PfTheme.colors.textSecondary,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold
    )
}
