package com.anadcurukovic.berylux.feature.account

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * Android 17's local network rule. Debug builds talk to the API on this computer, a local address.
 * Android 17 lets an app reach it only with [PERMISSION]. Only debug builds declare it.
 */
internal object LocalNetwork {
    const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

    // Android 17, where the rule starts.
    private const val FIRST_SDK = 37

    /** Ask only where Android has the rule, this build declares the permission, and it isn't granted yet. */
    fun mustAsk(sdk: Int, declared: () -> Boolean, granted: () -> Boolean): Boolean =
        sdk >= FIRST_SDK && declared() && !granted()

    fun mustAsk(context: Context): Boolean =
        mustAsk(Build.VERSION.SDK_INT, { declared(context) }, { granted(context) })

    /** This app's page in Android's settings, where a denied permission can be allowed. */
    fun settings(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun declared(context: Context): Boolean {
        val manager = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            manager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()),
            )
        } else {
            @Suppress("DEPRECATION") // The flags overload starts on Android 13.
            manager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        }
        return info.requestedPermissions?.contains(PERMISSION) == true
    }

    private fun granted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED
}
