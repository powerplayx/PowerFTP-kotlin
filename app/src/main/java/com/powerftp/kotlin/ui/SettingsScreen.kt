package com.powerftp.kotlin.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerftp.kotlin.BuildConfig
import com.powerftp.kotlin.R
import com.powerftp.kotlin.app.AppScreen
import com.powerftp.kotlin.app.AppViewModel
import com.powerftp.kotlin.core.THEME_OPTIONS
import com.powerftp.kotlin.core.UI_SCALE_OPTIONS
import com.powerftp.kotlin.core.themeDisplayName

/**
 * App-level preferences. The interface size is applied at the Compose root so
 * text, icons, rows, dialogs, and spacing all change together.
 */
@Composable
fun SettingsScreen(vm: AppViewModel) {
    val colors = PfTheme.colors
    val tv = LocalTvMode.current
    val selectedIndex = UI_SCALE_OPTIONS.indexOf(vm.uiScalePercent).coerceAtLeast(0)
    val selectedThemeIndex = THEME_OPTIONS.indexOf(vm.theme).coerceAtLeast(0)

    BackHandler { vm.go(AppScreen.Main) }
    LaunchedEffect(Unit) { vm.checkForUpdatesIfNeeded() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding()
            .padding(horizontal = if (tv) 22.dp else 12.dp, vertical = 8.dp)
    ) {
        Column(Modifier.fillMaxSize()) {
            PfScreenHeader(
                title = "Settings",
                subtitle = "Adjust PowerFTP's appearance and which files it shows.",
                onBack = { vm.go(AppScreen.Main) }
            )
            Spacer(Modifier.height(8.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PfCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = "Theme",
                            color = colors.textPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Blue is the default on phones and tablets; TV defaults to Dark. Choose any theme and it is remembered.",
                            color = colors.textSecondary,
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                        Spacer(Modifier.height(14.dp))
                        PfSegmented(
                            options = THEME_OPTIONS.map { themeDisplayName(it) },
                            selectedIndex = selectedThemeIndex,
                            onSelected = { vm.setThemeChoice(THEME_OPTIONS[it]) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                PfCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = "About",
                            color = colors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "PowerFTP Kotlin",
                            color = colors.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Version ${BuildConfig.VERSION_NAME}  ·  Build ${BuildConfig.BUILD_NUMBER}  ·  Version code ${BuildConfig.VERSION_CODE}",
                            color = colors.textSecondary,
                            fontSize = 12.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Android port of the PowerFTP dual-pane FTP/FTPS client.",
                            color = colors.textMuted,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }
                }

                PfCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = "Updates",
                            color = colors.textPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Check GitHub for the latest PowerFTP Kotlin release. The downloaded APK is verified with the release SHA-256 checksum before Android's installer opens.",
                            color = colors.textSecondary,
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                        val release = vm.updateRelease
                        val downloaded = vm.updateReadyFile != null
                        val summary = when {
                            vm.updateChecking -> "Checking GitHub for the latest release…"
                            vm.updateDownloading -> if (vm.updateProgress >= 0f) {
                                "Downloading ${(vm.updateProgress * 100).toInt()}%…"
                            } else {
                                "Downloading the update…"
                            }
                            release != null && downloaded -> "Version ${release.version} is ready to install."
                            release != null -> "Version ${release.version} is available (current: ${BuildConfig.VERSION_NAME})."
                            vm.updateChecked && vm.updateError.isBlank() -> "You are using the latest version (${BuildConfig.VERSION_NAME})."
                            else -> ""
                        }
                        if (summary.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = summary,
                                color = if (release != null) colors.accent else colors.textSecondary,
                                fontSize = 13.sp,
                                lineHeight = 19.sp
                            )
                        }
                        if (release != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "What's new",
                                color = colors.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = release.notes.trim().ifBlank { "This release has no published notes." },
                                color = colors.textSecondary,
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )
                        }
                        if (vm.updateDownloading) {
                            Spacer(Modifier.height(8.dp))
                            PfProgressBar(
                                progress = vm.updateProgress.takeIf { it >= 0f },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (vm.updateError.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = vm.updateError,
                                color = colors.danger,
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        if (release != null) {
                            PfButton(
                                text = when {
                                    downloaded -> "Install update ${release.version}"
                                    vm.updateDownloading -> "Downloading…"
                                    else -> "Download update ${release.version}"
                                },
                                onClick = {
                                    if (downloaded) vm.installUpdate()
                                    else if (!vm.updateDownloading) vm.downloadUpdate()
                                },
                                icon = if (downloaded) R.drawable.ic_upload else R.drawable.ic_download,
                                style = PfButtonStyle.PRIMARY,
                                enabled = !vm.updateDownloading,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                        PfButton(
                            text = if (vm.updateChecking) "Checking…" else "Check for updates",
                            onClick = { vm.checkForUpdates() },
                            icon = R.drawable.ic_refresh,
                            style = if (release != null) PfButtonStyle.SECONDARY else PfButtonStyle.PRIMARY,
                            enabled = !vm.updateChecking && !vm.updateDownloading,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                PfCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = "Hidden files",
                            color = colors.textPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Show dotfiles and hidden folders in the local and remote panes. This setting is remembered.",
                            color = colors.textSecondary,
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                        Spacer(Modifier.height(10.dp))
                        PfToggle(
                            label = "Show hidden files",
                            checked = vm.showHiddenFiles,
                            onChange = { vm.toggleHiddenFiles() },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                PfCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = "Interface size",
                            color = colors.textPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Scales text, icons, rows, and spacing throughout PowerFTP. Use a smaller size if the default layout feels too large, including when a phone's system font is larger. Changes apply immediately and are remembered.",
                            color = colors.textSecondary,
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                        Spacer(Modifier.height(14.dp))
                        PfSegmented(
                            options = UI_SCALE_OPTIONS.map { "$it%" },
                            selectedIndex = selectedIndex,
                            onSelected = { vm.updateUiScalePercent(UI_SCALE_OPTIONS[it]) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Current size: ${vm.uiScalePercent}%  ·  Default: 100%",
                            color = colors.textMuted,
                            fontSize = 11.sp
                        )
                    }
                }

                PfCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = "Tip",
                            color = colors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Try 90% or 80% when the default interface feels crowded. On a tablet or TV, 100% is the normal size. The panes, menus, dialogs, and this settings page all follow the choice.",
                            color = colors.textSecondary,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }
                }
            }
            PfStatusLine(vm)
        }
    }
}
