package com.powerftp.kotlin.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat

/**
 * True when the app can read and write shared storage using raw file paths.
 * On Android 11+ this can only be granted through the All files access settings page;
 * on Android 10 and older it comes from the legacy storage runtime permissions.
 */
fun hasBroadStorageAccess(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= 30) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
    }
}

/**
 * True when the app may use sockets on the local network. Android 17 (API 37) requires
 * the runtime ACCESS_LOCAL_NETWORK permission for apps targeting API 37 or higher;
 * older Android versions allow local sockets through the INTERNET permission.
 */
fun hasLocalNetworkAccess(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < 37) return true
    return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_LOCAL_NETWORK) ==
        PackageManager.PERMISSION_GRANTED
}

fun legacyStoragePermissions(): Array<String> = arrayOf(
    Manifest.permission.READ_EXTERNAL_STORAGE,
    Manifest.permission.WRITE_EXTERNAL_STORAGE
)
