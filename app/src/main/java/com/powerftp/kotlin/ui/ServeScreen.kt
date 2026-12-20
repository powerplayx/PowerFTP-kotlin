package com.powerftp.kotlin.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.powerftp.kotlin.R
import com.powerftp.kotlin.app.AppScreen
import com.powerftp.kotlin.app.AppViewModel
import com.powerftp.kotlin.app.PaneSide
import com.powerftp.kotlin.app.ServeConfig
import com.powerftp.kotlin.app.ServeStatus
import com.powerftp.kotlin.app.ServerState
import com.powerftp.kotlin.app.hasBroadStorageAccess
import com.powerftp.kotlin.app.hasLocalNetworkAccess
import com.powerftp.kotlin.core.ReceiverInvite
import com.powerftp.kotlin.core.ReceiverLink
import com.powerftp.kotlin.core.ServeValidation
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

@Composable
fun ServeScreen(vm: AppViewModel) {
    val colors = PfTheme.colors
    val tv = LocalTvMode.current
    val context = LocalContext.current
    val status by ServerState.status.collectAsState()
    val defaults = remember { vm.serveDefaults() }
    val initialConfig = status.activeConfig
    val initialRoot = initialConfig?.rootPath ?: vm.defaultServeRoot()

    var rootText by remember { mutableStateOf(initialRoot) }
    var username by remember { mutableStateOf(initialConfig?.username ?: defaults.serveUsername) }
    var password by remember { mutableStateOf(initialConfig?.password ?: defaults.servePassword) }
    var portText by remember { mutableStateOf((initialConfig?.port ?: defaults.servePort).toString()) }
    var useTls by remember { mutableStateOf(initialConfig?.useTls ?: defaults.serveUseTls) }
    var showPassword by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }
    var askExit by remember { mutableStateOf(false) }
    var hasStorageAccess by remember { mutableStateOf(hasBroadStorageAccess(context)) }
    var showQr by remember { mutableStateOf(false) }
    var showQrWhenRunning by remember { mutableStateOf(false) }
    var pendingServeConfig by remember { mutableStateOf<ServeConfig?>(null) }
    val initialFocus = remember { FocusRequester() }

    val locked = status.active

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    fun startServeNow(config: ServeConfig) {
        localError = null
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            runCatching { notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
        vm.startServe(config)
        showQrWhenRunning = true
    }

    val localNetworkPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val config = pendingServeConfig
        pendingServeConfig = null
        if (granted && config != null) {
            startServeNow(config)
        } else if (!granted && config != null) {
            localError = "Allow Nearby devices access for PowerFTP to start the server on your Wi-Fi."
        }
    }

    val storageSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val granted = hasBroadStorageAccess(context)
        hasStorageAccess = granted
        if (granted) localError = null
    }
    val storagePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val granted = hasBroadStorageAccess(context)
        hasStorageAccess = granted
        if (granted) localError = null
    }

    fun saveSettings() {
        val port = portText.trim().toIntOrNull()?.takeIf { it in 1..65535 } ?: defaults.servePort
        vm.updateServeSettings(ServeConfig(rootText.trim(), username.trim(), password, port, useTls))
    }

    fun leave() {
        saveSettings()
        vm.go(AppScreen.Main)
    }

    fun handleBack() {
        if (status.active) askExit = true else leave()
    }

    fun requestStorageAccess() {
        localError = null
        if (Build.VERSION.SDK_INT >= 30) {
            val direct = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
            try {
                storageSettingsLauncher.launch(direct)
            } catch (_: Exception) {
                try {
                    storageSettingsLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                } catch (_: Exception) {
                    localError = "Open Settings > Apps > PowerFTP and allow All files access."
                }
            }
        } else {
            try {
                storagePermissionLauncher.launch(
                    arrayOf(
                        Manifest.permission.READ_EXTERNAL_STORAGE,
                        Manifest.permission.WRITE_EXTERNAL_STORAGE
                    )
                )
            } catch (_: Exception) {
                localError = "Open Settings > Apps > PowerFTP > Permissions and allow storage access."
            }
        }
    }

    fun buildConfig(): ServeConfig? {
        val root = rootText.trim()
        if (root.isEmpty()) {
            localError = "Choose a receive folder."
            return null
        }
        if (vm.serveRootNeedsBroadStorageAccess(root) && !hasBroadStorageAccess(context)) {
            hasStorageAccess = false
            localError = if (Build.VERSION.SDK_INT >= 30) {
                "Allow All files access for PowerFTP to serve shared storage, then try again."
            } else {
                "Grant storage permission to PowerFTP to serve shared storage, then try again."
            }
            return null
        }
        val port = portText.trim().toIntOrNull()
        if (port == null) {
            localError = "The port must be a number between ${ServeValidation.MIN_PORT} and ${ServeValidation.MAX_PORT}."
            return null
        }
        val problem = ServeValidation.validate(
            rootPath = root,
            username = username,
            password = password,
            port = port
        )
        if (problem != null) {
            localError = problem
            return null
        }
        val folder = File(root)
        return ServeConfig(folder.absolutePath, username.trim(), password, port, useTls)
    }

    val needsStorageAccess = !locked && !hasStorageAccess &&
        vm.serveRootNeedsBroadStorageAccess(rootText)

    BackHandler { handleBack() }

    LaunchedEffect(Unit) {
        if (tv) {
            delay(160)
            runCatching { initialFocus.requestFocus() }
        }
    }
    LaunchedEffect(status.active) {
        if (tv && !askExit) {
            delay(120)
            runCatching { initialFocus.requestFocus() }
        }
    }
    LaunchedEffect(status.isRunning, showQrWhenRunning) {
        if (status.isRunning && showQrWhenRunning) {
            showQrWhenRunning = false
            showQr = true
        }
    }
    LaunchedEffect(status.phase) {
        if (status.phase == "error") showQrWhenRunning = false
        if (!status.isRunning) showQr = false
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
                title = "Serve",
                subtitle = "Receive files from another device on the same network.",
                onBack = { handleBack() }
            )
            Spacer(Modifier.height(6.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Text(
                    text = "Run a lightweight file server on this device. Another computer can upload files into the receive folder using the username, password, port, and protocol below. On the client device, Remote folder / opens this receive folder, which is the server root.",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
                FormLabel("Receive into")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PfTextField(
                        value = rootText,
                        onValueChange = { rootText = it },
                        modifier = Modifier.weight(1f),
                        placeholder = "Receive folder path",
                        enabled = !locked
                    )
                    PfButton(
                        text = "Select Folder",
                        onClick = {
                            localError = null
                            vm.go(AppScreen.FolderChooser(PaneSide.LOCAL, serveRoot = true))
                        },
                        icon = R.drawable.ic_folder,
                        style = PfButtonStyle.SECONDARY,
                        compact = true,
                        enabled = !locked
                    )
                }
                Text(
                    text = if (vm.currentLocalIsFile()) {
                        "Current local folder: ${vm.currentLocalDisplayPath()}. Select Folder to choose the receive folder."
                    } else {
                        "The current local folder is a mounted device folder. Select Folder to choose a file-backed receive folder."
                    },
                    color = colors.textMuted,
                    fontSize = 10.sp,
                    lineHeight = 14.sp
                )
                if (needsStorageAccess) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.accent.copy(alpha = 0.08f))
                            .border(1.dp, colors.accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                            .padding(12.dp)
                    ) {
                        Text(
                            text = "Shared storage access needed",
                            color = colors.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = if (Build.VERSION.SDK_INT >= 30) {
                                "Grant All files access so the server can read and write /storage/emulated/0. Android will open the All files access screen for PowerFTP. Clients who log in can browse this folder."
                            } else {
                                "Grant storage read and write access so the server can use /storage/emulated/0. Clients who log in can browse this folder."
                            },
                            color = colors.textSecondary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                        Spacer(Modifier.height(8.dp))
                        PfButton(
                            text = "Grant storage access",
                            onClick = { requestStorageAccess() },
                            icon = R.drawable.ic_folder,
                            style = PfButtonStyle.PRIMARY,
                            compact = true
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(Modifier.weight(1f)) {
                        FormLabel("Username")
                        Spacer(Modifier.height(4.dp))
                        PfTextField(
                            value = username,
                            onValueChange = { username = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = "Username",
                            enabled = !locked
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        FormLabel("Password")
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PfTextField(
                                value = password,
                                onValueChange = { password = it },
                                modifier = Modifier.weight(1f),
                                placeholder = "Password",
                                password = !showPassword,
                                enabled = !locked
                            )
                            PfButton(
                                text = if (showPassword) "Hide" else "Show",
                                onClick = { showPassword = !showPassword },
                                style = PfButtonStyle.SECONDARY,
                                compact = true
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.width(108.dp)) {
                        FormLabel("Port")
                        Spacer(Modifier.height(4.dp))
                        PfTextField(
                            value = portText,
                            onValueChange = { value -> portText = value.filter { it.isDigit() }.take(5) },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = "2121",
                            enabled = !locked,
                            keyboardType = KeyboardType.Number
                        )
                    }
                    Text(
                        text = "Use passive FTP on the other device.",
                        color = colors.textMuted,
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f)
                    )
                }
                FormLabel("Protocol")
                PfSegmented(
                    options = listOf("FTP", "FTPS (TLS)"),
                    selectedIndex = if (useTls) 1 else 0,
                    onSelected = { useTls = it == 1 },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !locked
                )
                Text(
                    text = if (useTls) "Explicit TLS with a self-signed certificate generated on this device."
                    else "Plain FTP is not encrypted.",
                    color = colors.textMuted,
                    fontSize = 10.sp
                )
                localError?.let { message -> ServeErrorCard(message) }
                if (status.phase != "stopped") {
                    ServeStatusCard(status = status, onShowQr = { showQr = true })
                }
                Text(
                    text = "FTPS uses a self-signed certificate; on the other device choose FTPS (TLS) and trust the certificate. Plain FTP is not encrypted. Use only on a trusted local network and do not expose the port to the internet.",
                    color = colors.textMuted,
                    fontSize = 10.sp,
                    lineHeight = 14.sp
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PfButton(
                    text = if (status.isStarting) "Starting…" else "Start server",
                    onClick = {
                        val config = buildConfig() ?: return@PfButton
                        if (!hasLocalNetworkAccess(context)) {
                            pendingServeConfig = config
                            runCatching {
                                localNetworkPermissionLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                            }.onFailure {
                                pendingServeConfig = null
                                localError = "Allow Nearby devices access for PowerFTP to start the server on your Wi-Fi."
                            }
                        } else {
                            startServeNow(config)
                        }
                    },
                    icon = R.drawable.ic_sites,
                    style = PfButtonStyle.PRIMARY,
                    enabled = !status.active,
                    modifier = Modifier
                        .weight(1f)
                        .then(if (!status.active) Modifier.focusRequester(initialFocus) else Modifier)
                )
                PfButton(
                    text = "Stop server",
                    onClick = {
                        localError = null
                        vm.stopServe()
                    },
                    icon = R.drawable.ic_stop,
                    style = PfButtonStyle.SECONDARY,
                    enabled = status.active,
                    modifier = Modifier
                        .weight(1f)
                        .then(if (status.active) Modifier.focusRequester(initialFocus) else Modifier)
                )
            }
        }
    }

    if (askExit) {
        ServeExitDialog(
            onKeepRunning = {
                askExit = false
                leave()
            },
            onStopServer = {
                askExit = false
                vm.stopServe()
                leave()
            },
            onDismiss = { askExit = false }
        )
    }
    if (showQr && status.isRunning) {
        ReceiverQrDialog(status = status, onDismiss = { showQr = false })
    }
}

@Composable
private fun ServeErrorCard(message: String) {
    val colors = PfTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.dangerSoft)
            .border(1.dp, colors.danger.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
            .padding(14.dp)
    ) {
        Text("Server could not start", color = colors.danger, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(message, color = colors.danger, fontSize = 12.sp, lineHeight = 17.sp)
    }
}

@Composable
private fun ServeStatusCard(status: ServeStatus, onShowQr: () -> Unit) {
    val colors = PfTheme.colors
    val isError = status.phase == "error"
    val borderColor = when {
        isError -> colors.danger
        status.isRunning -> colors.success
        else -> colors.accent
    }
    val background = when {
        isError -> colors.dangerSoft
        status.isRunning -> colors.success.copy(alpha = 0.08f)
        else -> colors.accent.copy(alpha = 0.07f)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(background)
            .border(1.dp, borderColor.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
            .padding(14.dp)
    ) {
        when {
            isError -> {
                Text("Server could not start", color = colors.danger, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(status.error.ifBlank { "Unknown error." }, color = colors.danger, fontSize = 12.sp, lineHeight = 17.sp)
            }
            status.isStarting -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = colors.accent, strokeWidth = 3.dp, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Starting server on port ${status.port}", color = colors.accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text("Preparing the listening socket and certificate.", color = colors.textSecondary, fontSize = 11.sp)
                    }
                }
            }
            status.isRunning -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "${if (status.useTls) "FTPS" else "FTP"} active on port ${status.port}",
                            color = colors.success,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = when (status.clients) {
                                0 -> "No clients connected"
                                1 -> "1 client connected"
                                else -> "${status.clients} clients connected"
                            },
                            color = colors.textSecondary,
                            fontSize = 11.sp
                        )
                    }
                    PfPill("Running", colors.success, colors.success.copy(alpha = 0.16f))
                }
                Spacer(Modifier.height(8.dp))
                val scheme = if (status.useTls) "ftps" else "ftp"
                status.addresses.forEach { address ->
                    Text(
                        text = "$scheme://$address:${status.port}",
                        color = colors.accent,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                }
                if (status.transfers.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.accent.copy(alpha = 0.08f))
                            .padding(10.dp)
                    ) {
                        Text(
                            text = "Transfer activity",
                            color = colors.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(6.dp))
                        status.transfers.forEach { transfer ->
                            val fraction = if (transfer.totalBytes > 0) {
                                (transfer.bytesTransferred.toFloat() / transfer.totalBytes)
                                    .coerceIn(0f, 1f)
                            } else {
                                null
                            }
                            val client = transfer.clientAddress.ifBlank { "client" }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = if (transfer.isUpload) {
                                        "Receiving from $client"
                                    } else {
                                        "Sending to $client"
                                    },
                                    color = colors.textSecondary,
                                    fontSize = 11.sp,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (transfer.totalBytes > 0) {
                                        "${formatSize(transfer.bytesTransferred)} / ${formatSize(transfer.totalBytes)}"
                                    } else {
                                        "${formatSize(transfer.bytesTransferred)} received"
                                    },
                                    color = colors.textSecondary,
                                    fontSize = 10.sp
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = transfer.name,
                                color = colors.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(4.dp))
                            PfProgressBar(
                                progress = fraction,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                PfButton(
                    text = "Show receiver QR",
                    onClick = onShowQr,
                    icon = R.drawable.ic_qr_scan,
                    style = PfButtonStyle.SECONDARY,
                    compact = true,
                    enabled = status.activeConfig != null
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Scan it in PowerFTP Kotlin to create a receiver site and connect.",
                    color = colors.textSecondary,
                    fontSize = 10.sp,
                    lineHeight = 14.sp
                )
                if (status.lastReceivedTime > 0 && status.lastReceivedName.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(status.lastReceivedTime))
                    Text(
                        text = "Last received: ${status.lastReceivedName} · $time",
                        color = colors.textSecondary,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (status.useTls) {
                        "On the other device, choose FTPS (TLS) and trust the self-signed certificate."
                    } else {
                        "Plain FTP is not encrypted. Use it only on a trusted local network."
                    },
                    color = colors.textSecondary,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
            }
        }
    }
}

@Composable
private fun ReceiverQrDialog(status: ServeStatus, onDismiss: () -> Unit) {
    val colors = PfTheme.colors
    val config = status.activeConfig ?: return
    val addresses = status.addresses.ifEmpty { listOf("127.0.0.1") }
    var addressIndex by remember { mutableStateOf(0) }
    val selectedIndex = addressIndex.coerceIn(0, addresses.lastIndex)
    val address = addresses[selectedIndex]
    val invite = ReceiverInvite(
        host = address,
        port = status.port,
        useTls = status.useTls,
        username = status.username,
        password = config.password,
        remotePath = "/",
        passiveMode = true,
        trustInvalidCertificate = status.useTls
    )
    val link = ReceiverLink.encode(invite)
    val protocol = if (status.useTls) "FTPS" else "FTP"

    PfDialogCard(onDismiss = onDismiss, maxWidth = 520.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Receiver ready",
                color = colors.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Scan this QR code with PowerFTP Kotlin. It creates a site named \"Receiver #<date and time>\" and connects automatically.",
                color = colors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(10.dp))
            if (addresses.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Address",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    PfComboBox(
                        options = addresses,
                        selectedIndex = selectedIndex,
                        onSelected = { addressIndex = it },
                        modifier = Modifier.weight(1f),
                        compact = true,
                        contentDescription = "QR address"
                    )
                }
                Spacer(Modifier.height(8.dp))
            } else if (address.startsWith("127.")) {
                Text(
                    text = "No Wi-Fi or Ethernet address was found. Connect this device to the same local network as the scanning device.",
                    color = colors.danger,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
            }
            BoxWithConstraints(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                val qrSize = minOf(240.dp, maxWidth - 28.dp)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.White)
                        .border(1.dp, colors.borderStrong, RoundedCornerShape(18.dp))
                        .padding(14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    QrCodeImage(
                        content = link,
                        size = qrSize,
                        contentDescription = "Receiver QR code for $address port ${status.port}",
                        modifier = Modifier.size(qrSize)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = "$protocol · $address:${status.port} · user ${status.username}",
                color = colors.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "This code contains the receiver username and password. Keep it private, and use it only on a trusted local network.",
                color = colors.textMuted,
                fontSize = 10.sp,
                lineHeight = 14.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(12.dp))
            PfButton(
                text = "Done",
                onClick = onDismiss,
                style = PfButtonStyle.PRIMARY,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ServeExitDialog(
    onKeepRunning: () -> Unit,
    onStopServer: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = PfTheme.colors
    val tv = LocalTvMode.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (tv) {
            delay(90)
            runCatching { focus.requestFocus() }
        }
    }
    PfDialogCard(onDismiss = onDismiss) {
        Text("Server is running", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "Keep serving in the background, or stop the server before leaving?",
            color = colors.textSecondary,
            fontSize = 13.sp,
            lineHeight = 19.sp
        )
        Spacer(Modifier.height(16.dp))
        PfButton(
            text = "Keep running",
            onClick = onKeepRunning,
            style = PfButtonStyle.PRIMARY,
            modifier = Modifier.fillMaxWidth().focusRequester(focus)
        )
        Spacer(Modifier.height(8.dp))
        PfButton(
            text = "Stop server",
            onClick = onStopServer,
            icon = R.drawable.ic_stop,
            style = PfButtonStyle.DANGER,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        PfButton(
            text = "Cancel",
            onClick = onDismiss,
            style = PfButtonStyle.SECONDARY,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
