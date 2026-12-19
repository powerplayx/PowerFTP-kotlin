package com.powerftp.kotlin.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerftp.kotlin.R
import com.powerftp.kotlin.app.AppScreen
import com.powerftp.kotlin.app.AppViewModel
import com.powerftp.kotlin.app.hasBroadStorageAccess
import com.powerftp.kotlin.app.legacyStoragePermissions
import com.powerftp.kotlin.core.BENCHMARK_STEP_NAMES
import com.powerftp.kotlin.core.BenchmarkConfig
import com.powerftp.kotlin.core.BenchmarkEnvironment
import com.powerftp.kotlin.core.BenchmarkEvent
import com.powerftp.kotlin.core.BenchmarkReport
import com.powerftp.kotlin.core.BenchmarkStep
import com.powerftp.kotlin.core.formatBenchmarkDuration
import com.powerftp.kotlin.core.runBenchmark
import com.powerftp.kotlin.core.saveBenchmarkReport
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class BenchmarkUiState(
    val running: Boolean = false,
    val currentStep: Int = 0,
    val steps: List<BenchmarkStep> = initialBenchmarkSteps(),
    val filesDone: Int = 0,
    val bytesDone: Long = 0,
    val message: String = "",
    val report: BenchmarkReport? = null,
    val resultPath: String = "",
    val error: String = ""
)

private fun initialBenchmarkSteps(): List<BenchmarkStep> =
    BENCHMARK_STEP_NAMES.mapIndexed { index, name ->
        BenchmarkStep(number = index + 1, name = name, status = BenchmarkStep.STATUS_PENDING)
    }

private fun applyBenchmarkEvent(state: BenchmarkUiState, event: BenchmarkEvent): BenchmarkUiState {
    return when (event) {
        is BenchmarkEvent.StepStarted -> state.copy(
            currentStep = event.number,
            filesDone = 0,
            bytesDone = 0,
            message = "Step ${event.number} of ${BENCHMARK_STEP_NAMES.size}: ${event.name}…",
            steps = state.steps.map { step ->
                if (step.number == event.number) step.copy(status = BenchmarkStep.STATUS_RUNNING) else step
            }
        )
        is BenchmarkEvent.Progress -> state.copy(
            filesDone = event.filesDone,
            bytesDone = event.bytesDone,
            message = event.message.ifBlank { state.message }
        )
        is BenchmarkEvent.StepFinished -> {
            val step = event.step
            state.copy(
                steps = state.steps.map { if (it.number == step.number) step else it },
                message = if (step.status == BenchmarkStep.STATUS_OK) {
                    "${step.name}: ${formatBenchmarkDuration(step.durationMs)}"
                } else {
                    "Failed at step ${step.number}: ${step.detail}"
                },
                error = if (step.status == BenchmarkStep.STATUS_FAILED) step.detail else state.error
            )
        }
        is BenchmarkEvent.Completed -> state.copy(
            report = event.report,
            message = if (event.report.success) "Saving report…" else "Benchmark failed.",
            error = if (event.report.success) "" else event.report.error.ifBlank { state.error }
        )
    }
}

private fun benchmarkEnvironment(context: Context): BenchmarkEnvironment {
    val version = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull().orEmpty()
    return BenchmarkEnvironment(
        appVersion = version,
        androidVersion = Build.VERSION.RELEASE,
        sdkInt = Build.VERSION.SDK_INT,
        manufacturer = Build.MANUFACTURER,
        deviceModel = Build.MODEL
    )
}

private fun saveBenchmarkReportWithFallback(context: Context, report: BenchmarkReport): Pair<String, String> {
    val attempts = listOf(
        File(report.config.resultDirectory),
        File(context.getExternalFilesDir(null) ?: context.filesDir, "benchmark")
    )
    var lastError = "Could not save the benchmark report."
    for (directory in attempts) {
        try {
            val file = saveBenchmarkReport(report, directory)
            return file.absolutePath to ""
        } catch (e: Exception) {
            lastError = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
        }
    }
    return "" to lastError
}

private fun formatBytes(bytes: Long): String {
    val mib = bytes / 1_048_576.0
    return if (mib >= 1.0) String.format(Locale.US, "%.2f MiB", mib)
    else String.format(Locale.US, "%.0f KiB", bytes / 1024.0)
}

@Composable
fun BenchmarkScreen(vm: AppViewModel) {
    val colors = PfTheme.colors
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val config = remember { BenchmarkConfig() }
    val state = remember { MutableStateFlow(BenchmarkUiState()) }
    val ui by state.collectAsState()
    var hasStorage by remember { mutableStateOf(hasBroadStorageAccess(context)) }

    val storageSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { hasStorage = hasBroadStorageAccess(context) }
    val legacyStorageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { hasStorage = hasBroadStorageAccess(context) }

    fun requestStorageAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            val direct = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
            val launched = runCatching { storageSettingsLauncher.launch(direct) }.isSuccess ||
                runCatching {
                    storageSettingsLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }.isSuccess
            if (!launched) {
                runCatching {
                    storageSettingsLauncher.launch(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:${context.packageName}")
                        )
                    )
                }
            }
        } else {
            runCatching { legacyStorageLauncher.launch(legacyStoragePermissions()) }
        }
    }

    fun startBenchmark() {
        if (state.value.running) return
        if (!hasStorage) {
            state.update { it.copy(error = "Grant All files access before running the benchmark.") }
            return
        }
        state.value = BenchmarkUiState(
            running = true,
            steps = initialBenchmarkSteps(),
            message = "Connecting and preparing the benchmark folders…"
        )
        scope.launch {
            val environment = benchmarkEnvironment(context)
            var report: BenchmarkReport? = null
            val failure = withContext(Dispatchers.IO) {
                runCatching {
                    report = runBenchmark(config, environment) { event ->
                        state.update { applyBenchmarkEvent(it, event) }
                    }
                }.exceptionOrNull()
            }
            if (failure != null) {
                state.update { current ->
                    current.copy(
                        running = false,
                        error = failure.message?.takeIf { it.isNotBlank() } ?: failure.javaClass.simpleName
                    )
                }
                return@launch
            }
            val finished = report
            if (finished == null) {
                state.update { it.copy(running = false, error = "The benchmark ended without a report.") }
                return@launch
            }
            val (path, saveError) = withContext(Dispatchers.IO) {
                saveBenchmarkReportWithFallback(context, finished)
            }
            state.update { current ->
                current.copy(
                    running = false,
                    resultPath = path,
                    error = when {
                        saveError.isNotBlank() -> saveError
                        !finished.success -> finished.error.ifBlank { "The benchmark did not complete every step." }
                        else -> ""
                    },
                    message = if (finished.success) "Benchmark complete." else "Benchmark ended with errors."
                )
            }
        }
    }

    BackHandler { if (!ui.running) vm.go(AppScreen.Main) }
    LaunchedEffect(Unit) {
        if (vm.consumeBenchmarkAutoStart()) {
            if (hasBroadStorageAccess(context)) startBenchmark()
            else state.update { it.copy(error = "Grant All files access before running the benchmark.") }
        }
    }
    DisposableEffect(ui.running) {
        view.keepScreenOn = ui.running
        onDispose { view.keepScreenOn = false }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Column(Modifier.fillMaxSize()) {
            PfScreenHeader(
                title = "Benchmark",
                subtitle = "PowerFTP kolin vs File manager + · six timed steps",
                onBack = { if (!ui.running) vm.go(AppScreen.Main) }
            )
            Spacer(Modifier.height(8.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!hasStorage && !ui.running) {
                    PfCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text(
                                text = "All files access is needed",
                                color = colors.textPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(5.dp))
                            Text(
                                text = "The benchmark creates /storage/emulated/0/${config.appName} and writes its JSON report under Documents. Allow All files access for PowerFTP Kotlin, then return here.",
                                color = colors.textSecondary,
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )
                            Spacer(Modifier.height(10.dp))
                            PfButton(
                                text = if (Build.VERSION.SDK_INT >= 30) "Open All files access" else "Grant storage access",
                                onClick = { requestStorageAccess() },
                                style = PfButtonStyle.PRIMARY
                            )
                        }
                    }
                }

                PfCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = "Benchmark inputs",
                            color = colors.textPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(8.dp))
                        BenchmarkValueRow("FTP server", "${config.username}@${config.host}:${config.port} (FTP)")
                        BenchmarkValueRow("Source", config.remoteSourceDirectory + "/")
                        BenchmarkValueRow("Local {app-name}", config.localFolderPath + "/shop")
                        BenchmarkValueRow("Remote {up-benchmark}", config.remoteUpPath)
                        BenchmarkValueRow("Upload destination", config.remoteUploadPath)
                        BenchmarkValueRow(
                            "Step 5 permission",
                            "SITE CHMOD ${config.permissionMode} on ${config.remoteUpPath} (folder only)"
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Connection login, cleanup of stale folders and creation of the empty remote up-benchmark folder are preparation and are not timed. A run deletes the folder it creates at the end.",
                            color = colors.textMuted,
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            PfButton(
                                text = if (ui.running) "Running…" else "Run benchmark",
                                onClick = { startBenchmark() },
                                icon = R.drawable.ic_benchmark,
                                style = PfButtonStyle.PRIMARY,
                                enabled = !ui.running && hasStorage
                            )
                            if (ui.running) {
                                Text(
                                    text = "Keep this screen open",
                                    color = colors.textSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                        if (ui.message.isNotBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = ui.message,
                                color = colors.textSecondary,
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )
                        }
                        if (ui.running) {
                            Spacer(Modifier.height(8.dp))
                            PfProgressBar(progress = null, modifier = Modifier.fillMaxWidth(), height = 6.dp)
                            if (ui.bytesDone > 0) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "Files ${ui.filesDone} · ${formatBytes(ui.bytesDone)} handled in this step",
                                    color = colors.textMuted,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }

                PfCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = "Steps",
                            color = colors.textPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(6.dp))
                        ui.steps.forEach { step ->
                            BenchmarkStepRow(step)
                        }
                    }
                }

                ui.report?.let { report ->
                    val totals = report.totals
                    PfCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text(
                                text = if (report.success) "Summary" else "Summary (incomplete)",
                                color = colors.textPrimary,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(8.dp))
                            BenchmarkValueRow("Total of six steps", formatBenchmarkDuration(totals.totalMs))
                            BenchmarkValueRow(
                                "Download",
                                "${formatBytes(totals.downloadBytes)} in ${formatBenchmarkDuration(totals.downloadMs)}" +
                                    String.format(Locale.US, " · %.2f MiB/s", totals.downloadMiBPerSec)
                            )
                            BenchmarkValueRow(
                                "Upload",
                                "${formatBytes(totals.uploadBytes)} in ${formatBenchmarkDuration(totals.uploadMs)}" +
                                    String.format(Locale.US, " · %.2f MiB/s", totals.uploadMiBPerSec)
                            )
                            BenchmarkValueRow(
                                "Dataset",
                                "${totals.files} files · ${totals.directories} folders"
                            )
                            BenchmarkValueRow(
                                "Steps",
                                "${totals.successfulSteps} OK · ${totals.failedSteps} failed · ${totals.skippedSteps} skipped"
                            )
                            if (ui.resultPath.isNotBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = "Report saved to ${ui.resultPath}",
                                    color = colors.textMuted,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp
                                )
                            }
                        }
                    }
                }

                if (ui.error.isNotBlank()) {
                    PfCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text(
                                text = "Error",
                                color = colors.danger,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = ui.error,
                                color = colors.danger,
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun BenchmarkValueRow(label: String, value: String) {
    val colors = PfTheme.colors
    Column(Modifier.padding(vertical = 3.dp)) {
        Text(
            text = label,
            color = colors.textMuted,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = value,
            color = colors.textPrimary,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            overflow = TextOverflow.Visible
        )
    }
}

@Composable
private fun BenchmarkStepRow(step: BenchmarkStep) {
    val colors = PfTheme.colors
    val statusColor = when (step.status) {
        BenchmarkStep.STATUS_OK -> colors.success
        BenchmarkStep.STATUS_FAILED -> colors.danger
        BenchmarkStep.STATUS_RUNNING -> colors.accent
        else -> colors.textMuted
    }
    val statusText = when (step.status) {
        BenchmarkStep.STATUS_OK -> "OK"
        BenchmarkStep.STATUS_FAILED -> "FAILED"
        BenchmarkStep.STATUS_RUNNING -> "RUNNING"
        BenchmarkStep.STATUS_SKIPPED -> "SKIPPED"
        else -> "PENDING"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "${step.number}.",
            color = colors.textMuted,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(22.dp)
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = step.name,
                color = colors.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            val detail = when {
                step.detail.isNotBlank() -> step.detail
                step.status == BenchmarkStep.STATUS_PENDING -> "Waiting"
                step.status == BenchmarkStep.STATUS_RUNNING -> "In progress"
                else -> ""
            }
            if (detail.isNotBlank()) {
                Text(
                    text = detail,
                    color = colors.textSecondary,
                    fontSize = 10.sp,
                    lineHeight = 14.sp
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = statusText,
                color = statusColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
            if (step.status == BenchmarkStep.STATUS_OK) {
                Text(
                    text = formatBenchmarkDuration(step.durationMs),
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
