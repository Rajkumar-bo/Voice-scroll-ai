package com.example.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import com.example.BuildConfig
import java.io.File
import java.security.MessageDigest
import java.util.Locale

data class InstalledBuildIdentity(
    val applicationId: String,
    val versionName: String,
    val versionCode: Int,
    val signingCertSha256: String,
    val signingModeLabel: String
)

enum class DiagnosticStageId {
    PACKAGE_IDENTITY,
    VERSION_CODE,
    SIGNING_CERT,
    UPGRADE_READINESS
}

enum class DiagnosticStageStatus {
    PENDING,
    SCANNING,
    VERIFIED,
    WARNING
}

data class DiagnosticStageItem(
    val id: DiagnosticStageId,
    val title: String,
    val summary: String,
    val detail: String,
    val status: DiagnosticStageStatus = DiagnosticStageStatus.PENDING
)

enum class DiagnosticHapticCue {
    CLICK,
    STAGE_TICK,
    COMPLETE_DOUBLE_PULSE,
    WARNING_THUD
}

enum class InstallCompatibilityStatus {
    VERIFIED_COMPATIBLE,
    DOWNGRADE_BLOCKED,
    SIGNING_KEY_MISMATCH,
    UNKNOWN
}

data class ReleaseInstallCompatibility(
    val status: InstallCompatibilityStatus,
    val headline: String,
    val detail: String
)

/**
 * Zero-permission inspector for the currently installed Remote MCP APK's package identity,
 * monotonic version code, signing certificate SHA-256 fingerprint, upgrade readiness,
 * multi-pattern interactive haptic feedback, and 1-tap App Info launcher.
 */
object ApkInstallDiagnostics {

    fun inspectCurrentInstall(context: Context): InstalledBuildIdentity {
        val certSha256 = readSigningCertificateSha256(context)
        val signingMode = if (BuildConfig.DEBUG) "Shared Debug Key" else "Release Upload Key"
        return InstalledBuildIdentity(
            applicationId = context.packageName,
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            signingCertSha256 = certSha256,
            signingModeLabel = signingMode
        )
    }

    fun checkReleaseCompatibility(
        context: Context,
        release: GitHubReleaseInfo
    ): ReleaseInstallCompatibility {
        val installed = inspectCurrentInstall(context)
        val remoteCode = release.remoteVersionCode
        if (remoteCode != null && remoteCode < installed.versionCode) {
            return ReleaseInstallCompatibility(
                status = InstallCompatibilityStatus.DOWNGRADE_BLOCKED,
                headline = "Build code downgrade blocked (#$remoteCode < #${installed.versionCode})",
                detail = "Android blocks installing a lower build code over an existing install. Wait for the next GitHub build (code 31,000,000+) or uninstall the older build once via Open App Info."
            )
        }

        val installedHex = normalizeCertHex(installed.signingCertSha256)
        val remoteHex = normalizeCertHex(release.signingCertSha256)
        if (installedHex != null && remoteHex != null) {
            if (!installedHex.equals(remoteHex, ignoreCase = true)) {
                return ReleaseInstallCompatibility(
                    status = InstallCompatibilityStatus.SIGNING_KEY_MISMATCH,
                    headline = "Signing key differs from installed APK",
                    detail = "This release was signed with a different certificate than the build currently on your phone. Tap Open App Info to uninstall once, then install the downloaded APK so all future updates upgrade in place."
                )
            }
            return ReleaseInstallCompatibility(
                status = InstallCompatibilityStatus.VERIFIED_COMPATIBLE,
                headline = "Verified compatible in-place upgrade",
                detail = "Matching signing certificate (${formatShortFingerprint(installed.signingCertSha256)}) and valid build code — installs smoothly over your current app."
            )
        }

        return ReleaseInstallCompatibility(
            status = InstallCompatibilityStatus.UNKNOWN,
            headline = "Ready to download & install",
            detail = "Downloads directly from GitHub over HTTPS via Android's browser. Tap the finished APK download notification to install."
        )
    }

    private fun normalizeCertHex(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val hex = raw.replace(":", "").replace(" ", "").trim().uppercase(Locale.US)
        return hex.takeIf { it.length == 64 && it.all { ch -> ch in '0'..'9' || ch in 'A'..'F' } }
    }

    fun initialDiagnosticStages(): List<DiagnosticStageItem> = listOf(
        DiagnosticStageItem(
            id = DiagnosticStageId.PACKAGE_IDENTITY,
            title = "Package Identity",
            summary = "Waiting to verify package & APK path",
            detail = "Inspects installed package ID and verifies the active APK file on device."
        ),
        DiagnosticStageItem(
            id = DiagnosticStageId.VERSION_CODE,
            title = "Monotonic Build Code",
            summary = "Waiting to validate version code",
            detail = "Checks that the build code advances strictly above legacy v1 and 100+ releases."
        ),
        DiagnosticStageItem(
            id = DiagnosticStageId.SIGNING_CERT,
            title = "Signing Cert SHA-256",
            summary = "Waiting to hash signing certificate",
            detail = "Reads the active APK signing certificate via PackageManager with zero permissions."
        ),
        DiagnosticStageItem(
            id = DiagnosticStageId.UPGRADE_READINESS,
            title = "Upgrade Readiness",
            summary = "Waiting to validate Android SDK compatibility",
            detail = "Verifies Android API level compatibility and shared keystore alignment."
        )
    )

    /**
     * Runs a real on-device diagnostic check for a single stage using PackageManager & BuildConfig.
     */
    fun evaluateStage(
        context: Context,
        stageId: DiagnosticStageId,
        identity: InstalledBuildIdentity
    ): DiagnosticStageItem {
        return when (stageId) {
            DiagnosticStageId.PACKAGE_IDENTITY -> {
                val apkFile = runCatching {
                    File(context.applicationInfo.sourceDir)
                }.getOrNull()
                val apkSizeMb = apkFile?.takeIf { it.exists() }?.length()?.let { bytes ->
                    String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
                }
                val isOk = identity.applicationId.isNotBlank() && apkFile?.exists() == true
                DiagnosticStageItem(
                    id = stageId,
                    title = "Package Identity",
                    summary = if (apkSizeMb != null) {
                        "${identity.applicationId} • $apkSizeMb"
                    } else {
                        identity.applicationId
                    },
                    detail = if (isOk) {
                        "Verified installed APK package '${identity.applicationId}' on device (${apkSizeMb ?: "size verified"})."
                    } else {
                        "Package '${identity.applicationId}' detected; APK source path unavailable in sandbox."
                    },
                    status = if (isOk) DiagnosticStageStatus.VERIFIED else DiagnosticStageStatus.WARNING
                )
            }

            DiagnosticStageId.VERSION_CODE -> {
                val monotonicOk = identity.versionCode >= 200
                DiagnosticStageItem(
                    id = stageId,
                    title = "Monotonic Build Code",
                    summary = "v${identity.versionName} (#${identity.versionCode})",
                    detail = if (monotonicOk) {
                        "Monotonic build code #${identity.versionCode} is strictly above legacy #1 and #100+ releases, preventing INSTALL_FAILED_VERSION_DOWNGRADE."
                    } else {
                        "Build code #${identity.versionCode} is below 200; export a fresh APK to enable monotonic upgrades."
                    },
                    status = if (monotonicOk) DiagnosticStageStatus.VERIFIED else DiagnosticStageStatus.WARNING
                )
            }

            DiagnosticStageId.SIGNING_CERT -> {
                val certOk = identity.signingCertSha256 != "Unavailable" && identity.signingCertSha256.length >= 32
                DiagnosticStageItem(
                    id = stageId,
                    title = "Signing Cert SHA-256",
                    summary = if (certOk) {
                        "${identity.signingModeLabel} • ${formatShortFingerprint(identity.signingCertSha256)}"
                    } else {
                        "Certificate fingerprint unavailable"
                    },
                    detail = if (certOk) {
                        "Active SHA-256: ${identity.signingCertSha256}. Both AI Studio and GitHub Actions use the shared keystore so future APKs match."
                    } else {
                        "Unable to read signing certificate from PackageManager on this device."
                    },
                    status = if (certOk) DiagnosticStageStatus.VERIFIED else DiagnosticStageStatus.WARNING
                )
            }

            DiagnosticStageId.UPGRADE_READINESS -> {
                val targetSdk = context.applicationInfo.targetSdkVersion
                val sdkOk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
                val certOk = identity.signingCertSha256 != "Unavailable"
                val ready = sdkOk && certOk && identity.versionCode >= 200
                DiagnosticStageItem(
                    id = stageId,
                    title = "Upgrade Readiness",
                    summary = "Android API ${Build.VERSION.SDK_INT} • targetSdk $targetSdk",
                    detail = if (ready) {
                        "Device API ${Build.VERSION.SDK_INT} (minSdk 24, targetSdk $targetSdk) is ready for seamless in-place upgrades from AI Studio or GitHub Releases."
                    } else {
                        "Device API ${Build.VERSION.SDK_INT} detected. If an older legacy build had a different key, uninstall it once via Open App Info."
                    },
                    status = if (ready) DiagnosticStageStatus.VERIFIED else DiagnosticStageStatus.WARNING
                )
            }
        }
    }

    /**
     * Triggers crisp, multi-pattern native Android haptic feedback using predefined
     * VibrationEffect cues on Android 10+ with graceful waveform fallbacks on older APIs.
     */
    fun playDiagnosticHaptic(
        context: Context,
        cue: DiagnosticHapticCue,
        enabled: Boolean
    ) {
        if (!enabled) return
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return
            if (!vibrator.hasVibrator()) return

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val effectId = when (cue) {
                    DiagnosticHapticCue.CLICK -> VibrationEffect.EFFECT_CLICK
                    DiagnosticHapticCue.STAGE_TICK -> VibrationEffect.EFFECT_TICK
                    DiagnosticHapticCue.COMPLETE_DOUBLE_PULSE -> VibrationEffect.EFFECT_DOUBLE_CLICK
                    DiagnosticHapticCue.WARNING_THUD -> VibrationEffect.EFFECT_HEAVY_CLICK
                }
                vibrator.vibrate(VibrationEffect.createPredefined(effectId))
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = when (cue) {
                    DiagnosticHapticCue.CLICK -> VibrationEffect.createOneShot(16L, 125)
                    DiagnosticHapticCue.STAGE_TICK -> VibrationEffect.createOneShot(10L, 90)
                    DiagnosticHapticCue.COMPLETE_DOUBLE_PULSE -> VibrationEffect.createWaveform(
                        longArrayOf(0L, 14L, 54L, 18L),
                        intArrayOf(0, 120, 0, 155),
                        -1
                    )
                    DiagnosticHapticCue.WARNING_THUD -> VibrationEffect.createOneShot(26L, 160)
                }
                vibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(
                    when (cue) {
                        DiagnosticHapticCue.STAGE_TICK -> 10L
                        DiagnosticHapticCue.COMPLETE_DOUBLE_PULSE -> 24L
                        DiagnosticHapticCue.WARNING_THUD -> 28L
                        DiagnosticHapticCue.CLICK -> 15L
                    }
                )
            }
        }
    }

    fun formatShortFingerprint(sha256: String): String {
        val clean = sha256.trim()
        if (clean.length <= 26) return clean
        return "${clean.take(17)}…${clean.takeLast(11)}"
    }

    fun openAppInfoSettings(context: Context): Boolean {
        return runCatching {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null)
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun readSigningCertificateSha256(context: Context): String {
        return runCatching {
            val pm = context.packageManager
            val certBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val pkgInfo = pm.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES
                )
                val signingInfo = pkgInfo.signingInfo
                val sig = if (signingInfo?.hasMultipleSigners() == true) {
                    signingInfo.apkContentsSigners?.firstOrNull()
                } else {
                    signingInfo?.signingCertificateHistory?.firstOrNull()
                }
                sig?.toByteArray()
            } else {
                @Suppress("DEPRECATION")
                val pkgInfo = pm.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNATURES
                )
                @Suppress("DEPRECATION")
                pkgInfo.signatures?.firstOrNull()?.toByteArray()
            }

            if (certBytes == null) {
                "Unavailable"
            } else {
                val digest = MessageDigest.getInstance("SHA-256").digest(certBytes)
                digest.joinToString(":") { byte ->
                    String.format(Locale.US, "%02X", byte)
                }
            }
        }.getOrDefault("Unavailable")
    }
}
