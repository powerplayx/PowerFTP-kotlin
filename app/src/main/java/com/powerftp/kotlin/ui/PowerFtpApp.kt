package com.powerftp.kotlin.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.powerftp.kotlin.R
import com.powerftp.kotlin.app.AppScreen
import com.powerftp.kotlin.app.AppViewModel
import com.powerftp.kotlin.app.hasBroadStorageAccess
import com.powerftp.kotlin.app.legacyStoragePermissions
import com.powerftp.kotlin.core.TransferStatus
import kotlinx.coroutines.delay

@Composable
fun PowerFtpApp(vm: AppViewModel) {
    val dark = vm.theme != "light"
    val view = LocalView.current
    var showExportDialog by remember { mutableStateOf(false) }
    var exportIncludePasswords by remember { mutableStateOf(false) }

    PowerFtpTheme(theme = vm.theme) {
        KeepScreenOnWhileTransferring(vm)
        SideEffect {
            val window = view.context.findActivity()?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
            }
        }

        val exportLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            if (uri != null) vm.exportSitesToUri(uri, exportIncludePasswords)
        }
        val importLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) vm.importSitesFromUri(uri)
        }
        val treeLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocumentTree()
        ) { uri ->
            if (uri != null) vm.addMountedTree(uri)
        }
        val context = LocalContext.current
        var showStorageAccessPrompt by remember { mutableStateOf(!hasBroadStorageAccess(context)) }
        val allFilesAccessLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { }
        val legacyStorageLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { }
        LaunchedEffect(vm.storageAccessPromptRequest) {
            if (vm.storageAccessPromptRequest > 0) {
                showStorageAccessPrompt = true
            }
        }

        fun requestBroadStorageAccess() {
            if (Build.VERSION.SDK_INT >= 30) {
                val direct = Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
                try {
                    allFilesAccessLauncher.launch(direct)
                } catch (_: Exception) {
                    try {
                        allFilesAccessLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                    } catch (_: Exception) {
                        try {
                            allFilesAccessLauncher.launch(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:${context.packageName}")
                                )
                            )
                        } catch (_: Exception) {
                        }
                    }
                }
            } else {
                try {
                    legacyStorageLauncher.launch(legacyStoragePermissions())
                } catch (_: Exception) {
                }
            }
        }

        PfScreenBackground {
            Box(Modifier.fillMaxSize()) {
                when (val screen = vm.screen) {
                    AppScreen.Main -> MainScreen(
                        vm = vm,
                        onExport = {
                            exportIncludePasswords = false
                            showExportDialog = true
                        },
                        onAddFolder = {
                            runCatching { treeLauncher.launch(null) }.onFailure { error ->
                                vm.setStatus("Could not open the folder picker: ${error.message}", true)
                            }
                        }
                    )
                    AppScreen.Sites -> SitesScreen(
                        vm = vm,
                        onExport = {
                            exportIncludePasswords = false
                            showExportDialog = true
                        },
                        onImport = {
                            runCatching { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }.onFailure { error ->
                                vm.setStatus("Could not open the file picker: ${error.message}", true)
                            }
                        }
                    )
                    is AppScreen.SiteEditor -> SiteEditorScreen(vm, screen.siteId)
                    AppScreen.Serve -> ServeScreen(vm)
                    AppScreen.Queue -> QueueScreen(vm)
                    AppScreen.Settings -> SettingsScreen(vm)
                    AppScreen.Benchmark -> BenchmarkScreen(vm)
                    is AppScreen.FolderChooser -> FolderChooserScreen(vm, screen.side)
                }
            }
        }

        vm.confirmRequest?.let { request ->
            ConfirmDialog(
                title = request.title,
                message = request.message,
                confirmLabel = request.confirmLabel,
                destructive = request.destructive,
                onConfirm = {
                    vm.dismissConfirm()
                    request.onConfirm()
                },
                onDismiss = { vm.dismissConfirm() }
            )
        }

        vm.waitRequest?.let { request ->
            PfWaitDialog(request)
        }

        if (showStorageAccessPrompt) {
            ConfirmDialog(
                title = if (Build.VERSION.SDK_INT >= 30) "Allow access to all files?" else "Allow storage access?",
                message = if (Build.VERSION.SDK_INT >= 30) {
                    "PowerFTP Kotlin uses All files access to browse internal storage from the local pane and to serve folders outside its own storage. Tap Open settings, turn on All files access for PowerFTP Kotlin, then return. You can also grant it later from Places or the Serve page."
                } else {
                    "PowerFTP Kotlin needs storage read and write access to browse internal storage and serve folders outside its own storage. Grant it now, or later from Places or the Serve page."
                },
                confirmLabel = if (Build.VERSION.SDK_INT >= 30) "Open settings" else "Grant permission",
                destructive = false,
                onConfirm = {
                    showStorageAccessPrompt = false
                    requestBroadStorageAccess()
                },
                onDismiss = { showStorageAccessPrompt = false },
                dismissLabel = "Not now"
            )
        }

        if (showExportDialog) {
            ExportSitesDialog(
                siteCount = vm.sites.size,
                includePasswords = exportIncludePasswords,
                onIncludePasswordsChange = { exportIncludePasswords = it },
                onDismiss = { showExportDialog = false },
                onExport = {
                    showExportDialog = false
                    try {
                        exportLauncher.launch("PowerFTP-sites.json")
                    } catch (e: Exception) {
                        vm.setStatus("Could not open the file picker: ${e.message}", true)
                    }
                }
            )
        }
    }
}

@Composable
private fun KeepScreenOnWhileTransferring(vm: AppViewModel) {
    val jobs by vm.queueJobs.collectAsState()
    val active = jobs.any {
        it.status == TransferStatus.QUEUED || it.status == TransferStatus.RUNNING
    }
    val view = LocalView.current
    LaunchedEffect(active) {
        view.keepScreenOn = active
    }
    DisposableEffect(Unit) {
        onDispose { view.keepScreenOn = false }
    }
}

@Composable
private fun ExportSitesDialog(
    siteCount: Int,
    includePasswords: Boolean,
    onIncludePasswordsChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onExport: () -> Unit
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
        Text("Export sites", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Save $siteCount saved site(s) as a portable PowerFTP-sites.json file. The Windows app can import the same format.",
            color = colors.textSecondary,
            fontSize = 13.sp,
            lineHeight = 19.sp
        )
        Spacer(Modifier.height(12.dp))
        PfToggle(
            label = "Include passwords (plain text)",
            checked = includePasswords,
            onChange = onIncludePasswordsChange,
            modifier = Modifier.fillMaxWidth().focusRequester(focus)
        )
        if (includePasswords) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Warning: the exported file will contain readable passwords. Store it like any other credential file.",
                color = colors.warning,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )
        }
        Spacer(Modifier.height(18.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End) {
            PfButton(text = "Cancel", onClick = onDismiss, style = PfButtonStyle.SECONDARY)
            Spacer(Modifier.width(10.dp))
            PfButton(
                text = "Choose file…",
                onClick = onExport,
                icon = R.drawable.ic_upload,
                style = PfButtonStyle.PRIMARY
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
