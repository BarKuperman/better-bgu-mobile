package com.betterbgu.app.core.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import java.io.File

internal object ApkInstaller {
    // Android 8 uses the original signatures API. Compare current signers, never just the package name.
    @Suppress("DEPRECATION")
    private fun PackageInfo.signers() = if (Build.VERSION.SDK_INT >= 28) {
        signingInfo?.apkContentsSigners?.toSet().orEmpty()
    } else {
        signatures?.toSet().orEmpty()
    }

    @Suppress("DEPRECATION")
    fun verify(context: Context, file: File, release: Release, checksum: String) {
        if (file.length() != release.size || !matchesChecksum(file, checksum)) throw InvalidUpdate()
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val current = pm.getPackageInfo(context.packageName, flags)
        val apk = pm.getPackageArchiveInfo(file.absolutePath, flags) ?: throw InvalidUpdate()
        val installedSigners = current.signers()
        val valid = AppUpdateRules.compatible(
            release.tag, current.versionName.orEmpty(), apk.versionName, apk.packageName == current.packageName,
            PackageInfoCompat.getLongVersionCode(current), PackageInfoCompat.getLongVersionCode(apk),
            installedSigners.isNotEmpty() && installedSigners == apk.signers(),
        )
        if (!valid) throw InvalidUpdate()
    }

    fun permissionIntent(context: Context) = Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", context.packageName, null),
    )

    fun open(context: Context, apk: File) {
        // Only the verified local APK is exposed, with a temporary read grant.
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        context.startActivity(Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
    }
}
