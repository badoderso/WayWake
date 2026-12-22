// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.data.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/** Installs downloaded releases in the standard distribution. */
object FlavorUpdateInstaller {
    val supportsInAppInstall: Boolean = true

    private val safeVersionRegex = Regex("^[A-Za-z0-9][A-Za-z0-9._+-]*$")
    private val sha256HexRegex = Regex("^[0-9a-fA-F]{64}$")
    private val sha256FindRegex = Regex(
        "(?i)(?<![0-9a-f])[0-9a-f]{64}(?![0-9a-f])"
    )

    suspend fun downloadAndInstall(
        context: Context,
        release: UpdateRelease,
        onProgress: (Float) -> Unit = {}
    ): Result<Unit> {
        if (!release.versionName.matches(safeVersionRegex) ||
            release.versionName.contains("..")
        ) {
            return Result.failure(
                IllegalArgumentException("Ungültige Versionsbezeichnung für den Download.")
            )
        }
        val apkUrl = release.apkDownloadUrl ?: return Result.failure(
            IllegalStateException("Dieses Release enthält keinen APK-Download.")
        )
        val apkFile = File(
            context.cacheDir,
            "updates/WayWake-${release.versionName}.apk"
        )

        val downloadResult = AppUpdater.downloadFile(
            url = apkUrl,
            target = apkFile,
            onProgress = onProgress
        )
        if (downloadResult.isFailure) {
            apkFile.delete()
            return Result.failure(
                downloadResult.exceptionOrNull()
                    ?: IllegalStateException("APK-Download fehlgeschlagen.")
            )
        }

        val expectedSha256Result = resolveExpectedSha256(
            context = context,
            value = release.sha256Hex,
            versionName = release.versionName
        )
        if (expectedSha256Result.isFailure) {
            apkFile.delete()
            return Result.failure(
                expectedSha256Result.exceptionOrNull()
                    ?: IllegalStateException("SHA-256-Prüfsumme konnte nicht geladen werden.")
            )
        }

        val expectedSha256 = expectedSha256Result.getOrNull()
        if (expectedSha256 != null) {
            val actualSha256 = try {
                withContext(Dispatchers.IO) { AppUpdater.sha256Hex(apkFile) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                apkFile.delete()
                return Result.failure(error)
            }
            if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
                apkFile.delete()
                return Result.failure(
                    IllegalStateException("SHA-256-Prüfsumme stimmt nicht überein.")
                )
            }
        }

        return try {
            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_ACTIVITY_NEW_TASK
                )
            }
            context.startActivity(installIntent)
            Result.success(Unit)
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    /** Resolves a detached checksum asset without exposing it to the UI. */
    private suspend fun resolveExpectedSha256(
        context: Context,
        value: String?,
        versionName: String
    ): Result<String?> {
        if (value == null) return Result.success(null)
        if (sha256HexRegex.matches(value)) return Result.success(value)

        val checksumFile = File(
            context.cacheDir,
            "updates/WayWake-$versionName.sha256"
        )
        return try {
            val downloaded = AppUpdater.downloadFile(
                url = value,
                target = checksumFile,
                maxBytes = 4 * 1024L
            ).getOrThrow()
            val checksumText = withContext(Dispatchers.IO) {
                downloaded.readText(Charsets.UTF_8)
            }
            val hash = sha256FindRegex.find(checksumText)?.value
            if (hash == null) {
                Result.failure(
                    IllegalStateException("Die SHA-256-Datei enthält keinen gültigen Hash.")
                )
            } else {
                Result.success(hash)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Result.failure(error)
        } finally {
            checksumFile.delete()
        }
    }
}
