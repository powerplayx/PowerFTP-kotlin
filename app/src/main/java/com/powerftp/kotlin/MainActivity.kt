package com.powerftp.kotlin

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.powerftp.kotlin.app.AppViewModel
import com.powerftp.kotlin.app.hasLocalNetworkAccess
import com.powerftp.kotlin.ui.LocalAppDensity
import com.powerftp.kotlin.ui.LocalTvMode
import com.powerftp.kotlin.ui.PowerFtpApp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels()
    private val localNetworkPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted && Build.VERSION.SDK_INT >= 37) {
            viewModel.setStatus(
                "Allow Nearby devices access so PowerFTP can connect to servers and devices on your Wi-Fi.",
                true
            )
        }
    }
    private val isTelevision by lazy {
        // The extra lets developers preview TV focus behavior on a phone emulator:
        //   adb shell am start -n com.powerftp.kotlin/.MainActivity --ez tv_mode true
        packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            intent.getBooleanExtra(EXTRA_TV_MODE, false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel.resolveDefaultTheme(isTelevision)
        enableEdgeToEdge()
        setContent {
            val baseDensity = LocalDensity.current
            val scaledDensity = Density(
                density = baseDensity.density * (viewModel.uiScalePercent / 100f),
                fontScale = baseDensity.fontScale
            )
            CompositionLocalProvider(
                LocalTvMode provides isTelevision,
                LocalDensity provides scaledDensity,
                LocalAppDensity provides scaledDensity
            ) {
                PowerFtpApp(viewModel)
            }
        }
        if (Build.VERSION.SDK_INT >= 37 && !hasLocalNetworkAccess(this)) {
            runCatching {
                localNetworkPermissionLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
            }
        }
        // Keep the screen awake while files are queued or transferring. The ViewModel also
        // holds a partial wake lock so transfers continue if the app goes to the background.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.queue.jobs.collect { jobs ->
                    if (jobs.any { it.isActive }) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_TV_MODE = "tv_mode"
    }
}
