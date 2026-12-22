// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.data.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException

/** Metadata for a release published by a configured repository. */
data class UpdateRelease(
    val tagName: String,
    val versionName: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val sha256Hex: String?,
    val releaseNotes: String
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val release: UpdateRelease) : UpdateCheckResult()
    data class UpToDate(val currentVersion: String) : UpdateCheckResult()
    data class NotConfigured(val message: String) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

/**
 * Pure JVM update helpers. Network access is limited to HTTPS and downloads
 * are restricted to the release hosts trusted by [isTrustedDownloadUrl].
 */
object AppUpdater {
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 8_000
    private const val CHECK_TIMEOUT_MS = 8_000L
    private const val MAX_RELEASE_RESPONSE_BYTES = 256 * 1024
    private const val MAX_REDIRECTS = 5
    private const val USER_AGENT = "WayWake-Update-Checker/4.2 (+https://github.com/badoderso/WayWake)"

    private val repoSlugRegex = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")
    private val sha256Regex = Regex(
        "(?i)(?<![0-9a-f])[0-9a-f]{64}(?![0-9a-f])"
    )
    private val trustedHosts = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com"
    )
    private val redirectCodes = setOf(301, 302, 303, 307, 308)

    /** Returns true only for a single owner/repository path without traversal. */
    fun isValidRepoSlug(slug: String): Boolean {
        return slug.matches(repoSlugRegex) &&
            !slug.contains("..") &&
            slug.none { it.isWhitespace() }
    }

    /**
     * Compares the numeric Major.Minor.Patch components of two versions.
     * A leading v/V and pre-release or build suffixes are ignored.
     */
    fun compareSemver(a: String, b: String): Int {
        val left = semverComponents(a)
        val right = semverComponents(b)
        val componentCount = maxOf(left.size, right.size, 3)

        for (index in 0 until componentCount) {
            val comparison = compareNumericStrings(
                left.getOrElse(index) { "0" },
                right.getOrElse(index) { "0" }
            )
            if (comparison != 0) return comparison
        }
        return 0
    }

    /** Allows only HTTPS URLs on the explicitly trusted release hosts. */
    fun isTrustedDownloadUrl(url: String): Boolean {
        return try {
            val uri = URI(url)
            uri.scheme?.equals("https", ignoreCase = true) == true &&
                uri.rawUserInfo == null &&
                uri.host?.lowercase(Locale.ROOT) in trustedHosts
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Parses the latest-release response without Android dependencies.
     * A detached .sha256 asset is represented by its download URL when no
     * literal digest is present; the installer resolves it before verifying.
     */
    fun parseReleaseJson(rawJson: String, currentVersion: String): UpdateCheckResult {
        if (rawJson.isBlank()) {
            return UpdateCheckResult.Error("Die Release-Antwort ist leer.")
        }

        return try {
            val root = Json.parseToJsonElement(rawJson) as? JsonObject
                ?: return UpdateCheckResult.Error("Ungültiges Release-Format.")
            val tagName = root.stringValue("tag_name")
                ?: root.stringValue("name")
                ?: return UpdateCheckResult.Error("Release enthält keinen Versions-Tag.")
            if (tagName.isBlank()) {
                return UpdateCheckResult.Error("Release enthält keinen Versions-Tag.")
            }

            val versionName = tagName.trim().removeLeadingVersionPrefix()
            if (versionName.isBlank()) {
                return UpdateCheckResult.Error("Release enthält einen ungültigen Versions-Tag.")
            }
            if (compareSemver(versionName, currentVersion) <= 0) {
                return UpdateCheckResult.UpToDate(currentVersion)
            }

            val releaseNotes = root.stringValue("body").orEmpty()
            val assets = root["assets"] as? JsonArray
            val assetObjects = assets.orEmpty().mapNotNull { it as? JsonObject }
            val apkAsset = assetObjects.firstOrNull { asset ->
                asset.stringValue("name")?.endsWith(".apk", ignoreCase = true) == true
            }
            val apkDownloadUrl = apkAsset?.stringValue("browser_download_url")
                ?.takeIf { it.isNotBlank() }

            // GitHub may expose a digest directly on an asset. Prefer a
            // literal digest, then a body digest, then a detached checksum.
            val assetDigest = assetObjects.firstNotNullOfOrNull { asset ->
                asset.stringValue("digest")?.let(::extractSha256)
            }
            val bodyDigest = extractSha256(releaseNotes)
            val checksumAssetUrl = assetObjects.firstOrNull { asset ->
                asset.stringValue("name")?.endsWith(".sha256", ignoreCase = true) == true
            }?.stringValue("browser_download_url")?.takeIf { it.isNotBlank() }
            val sha256 = assetDigest ?: bodyDigest ?: checksumAssetUrl

            UpdateCheckResult.UpdateAvailable(
                UpdateRelease(
                    tagName = tagName,
                    versionName = versionName,
                    htmlUrl = root.stringValue("html_url").orEmpty(),
                    apkDownloadUrl = apkDownloadUrl,
                    sha256Hex = sha256,
                    releaseNotes = releaseNotes
                )
            )
        } catch (_: Exception) {
            UpdateCheckResult.Error("Release-Daten konnten nicht gelesen werden.")
        }
    }

    /** Computes a lowercase SHA-256 digest using a bounded 8 KB buffer. */
    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8 * 1024)
        file.inputStream().buffered().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read == 0) continue
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte ->
            "%02x".format(Locale.ROOT, byte.toInt() and 0xff)
        }
    }

    /** Checks the configured repository's latest release over HTTPS. */
    suspend fun checkForUpdates(
        repoSlug: String,
        currentVersion: String
    ): UpdateCheckResult {
        if (repoSlug.isBlank()) {
            return UpdateCheckResult.NotConfigured(
                "Kein Update-Repository konfiguriert. Optional owner/repo eintragen."
            )
        }
        if (!isValidRepoSlug(repoSlug)) {
            return UpdateCheckResult.Error(
                "Ungültiges Repository. Erwartet wird das Format owner/repo."
            )
        }

        return try {
            withContext(Dispatchers.IO) {
                withTimeout(CHECK_TIMEOUT_MS) {
                    var connection: HttpURLConnection? = null
                    try {
                        val endpoint = URI(
                            "https://api.github.com/repos/$repoSlug/releases/latest"
                        ).toURL()
                        val activeConnection = (endpoint.openConnection() as HttpURLConnection).apply {
                            requestMethod = "GET"
                            connectTimeout = CONNECT_TIMEOUT_MS
                            readTimeout = READ_TIMEOUT_MS
                            instanceFollowRedirects = false
                            useCaches = false
                            setRequestProperty("User-Agent", USER_AGENT)
                            setRequestProperty("Accept", "application/vnd.github+json")
                            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                        }
                        connection = activeConnection

                        when (activeConnection.responseCode) {
                            HttpURLConnection.HTTP_OK -> {
                                if (activeConnection.contentLengthLong > MAX_RELEASE_RESPONSE_BYTES) {
                                    UpdateCheckResult.Error("Die Release-Antwort ist zu groß.")
                                } else {
                                    val body = activeConnection.inputStream.use { input ->
                                        readBoundedUtf8(input, MAX_RELEASE_RESPONSE_BYTES)
                                    }
                                    parseReleaseJson(body, currentVersion)
                                }
                            }
                            HttpURLConnection.HTTP_NOT_FOUND,
                            HttpURLConnection.HTTP_FORBIDDEN -> {
                                UpdateCheckResult.Error(
                                    "Repo ist privat oder noch nicht erreichbar."
                                )
                            }
                            else -> {
                                UpdateCheckResult.Error(
                                    "Update-Server antwortete mit HTTP ${activeConnection.responseCode}."
                                )
                            }
                        }
                    } finally {
                        connection?.disconnect()
                    }
                }
            }
        } catch (_: TimeoutCancellationException) {
            UpdateCheckResult.Error("Zeitüberschreitung bei der Update-Suche.")
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            UpdateCheckResult.Error(
                "Update-Suche fehlgeschlagen. Netzwerkverbindung prüfen."
            )
        }
    }

    /**
     * Downloads a file with a hard size limit and manual redirect validation.
     * The destination is replaced only after a complete successful download.
     */
    suspend fun downloadFile(
        url: String,
        target: File,
        maxBytes: Long = 100L * 1024 * 1024,
        onProgress: (Float) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        if (maxBytes <= 0L) {
            return@withContext Result.failure(
                IllegalArgumentException("Die maximale Dateigröße muss positiv sein.")
            )
        }
        if (!isTrustedDownloadUrl(url)) {
            return@withContext Result.failure(
                IllegalArgumentException("Download-URL ist nicht vertrauenswürdig.")
            )
        }

        val destination = target.absoluteFile
        val parent = destination.parentFile ?: return@withContext Result.failure(
            IOException("Zielverzeichnis fehlt.")
        )
        val temporary = File(parent, "${destination.name}.part")
        var connection: HttpURLConnection? = null

        try {
            if (!parent.exists() && !parent.mkdirs() && !parent.exists()) {
                throw IOException("Zielverzeichnis konnte nicht erstellt werden.")
            }
            if (temporary.exists() && !temporary.delete()) {
                throw IOException("Alte Teildatei konnte nicht entfernt werden.")
            }

            var currentUrl = url
            var redirectCount = 0
            while (true) {
                if (!isTrustedDownloadUrl(currentUrl)) {
                    throw IOException("Redirect zu einem nicht vertrauenswürdigen Host abgelehnt.")
                }

                val activeConnection = (URI(currentUrl).toURL().openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    instanceFollowRedirects = false
                    useCaches = false
                    setRequestProperty("User-Agent", USER_AGENT)
                    setRequestProperty("Accept", "application/octet-stream")
                }
                connection = activeConnection

                val responseCode = activeConnection.responseCode
                if (responseCode in redirectCodes) {
                    val location = activeConnection.getHeaderField("Location")
                        ?: throw IOException("Redirect ohne Zieladresse.")
                    val nextUrl = URI(currentUrl).resolve(location).toString()
                    activeConnection.disconnect()
                    connection = null
                    redirectCount += 1
                    if (redirectCount > MAX_REDIRECTS) {
                        throw IOException("Zu viele Redirects beim Download.")
                    }
                    if (!isTrustedDownloadUrl(nextUrl)) {
                        throw IOException("Redirect zu einem nicht vertrauenswürdigen Host abgelehnt.")
                    }
                    currentUrl = nextUrl
                    continue
                }

                if (responseCode != HttpURLConnection.HTTP_OK) {
                    throw IOException("Download-Server antwortete mit HTTP $responseCode.")
                }

                val totalBytes = activeConnection.contentLengthLong
                if (totalBytes > maxBytes) {
                    throw IOException("Download überschreitet die maximale Dateigröße.")
                }

                activeConnection.inputStream.use { input ->
                    FileOutputStream(temporary).use { output ->
                        copyBounded(input, output, maxBytes, totalBytes, onProgress)
                    }
                }
                onProgress(1f)
                activeConnection.disconnect()
                connection = null
                break
            }

            if (destination.exists() && !destination.delete()) {
                throw IOException("Vorherige Datei konnte nicht ersetzt werden.")
            }
            if (!temporary.renameTo(destination)) {
                temporary.copyTo(destination, overwrite = true)
                temporary.delete()
            }
            Result.success(target)
        } catch (cancellation: CancellationException) {
            temporary.delete()
            throw cancellation
        } catch (error: Exception) {
            temporary.delete()
            Result.failure(error)
        } finally {
            connection?.disconnect()
        }
    }

    private fun semverComponents(version: String): List<String> {
        val trimmed = version.trim().removeLeadingVersionPrefix()
        val core = trimmed.substringBefore('-').substringBefore('+')
        return core.split('.').map { component ->
            component.takeWhile { it in '0'..'9' }.ifEmpty { "0" }
        }
    }

    private fun String.removeLeadingVersionPrefix(): String {
        return if (startsWith("v", ignoreCase = true)) substring(1) else this
    }

    private fun compareNumericStrings(a: String, b: String): Int {
        val normalizedA = a.trimStart('0').ifEmpty { "0" }
        val normalizedB = b.trimStart('0').ifEmpty { "0" }
        if (normalizedA.length != normalizedB.length) {
            return if (normalizedA.length > normalizedB.length) 1 else -1
        }
        return normalizedA.compareTo(normalizedB).coerceIn(-1, 1)
    }

    private fun JsonObject.stringValue(key: String): String? {
        val element = this[key] ?: return null
        return (element as? JsonPrimitive)?.takeIf { it.isString }?.content
    }

    private fun extractSha256(text: String): String? {
        return sha256Regex.find(text)?.value?.lowercase(Locale.ROOT)
    }

    private fun readBoundedUtf8(input: InputStream, maxBytes: Int): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            if (total + read > maxBytes) {
                throw IOException("Die Release-Antwort überschreitet 256 KB.")
            }
            output.write(buffer, 0, read)
            total += read
        }
        return String(output.toByteArray(), Charsets.UTF_8)
    }

    private fun copyBounded(
        input: InputStream,
        output: FileOutputStream,
        maxBytes: Long,
        totalBytes: Long,
        onProgress: (Float) -> Unit
    ) {
        val buffer = ByteArray(8 * 1024)
        var downloaded = 0L
        var lastProgress = -1f
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            if (downloaded + read > maxBytes) {
                throw IOException("Download überschreitet die maximale Dateigröße.")
            }
            output.write(buffer, 0, read)
            downloaded += read
            if (totalBytes > 0L) {
                val progress = (downloaded.toDouble() / totalBytes.toDouble())
                    .toFloat()
                    .coerceIn(0f, 1f)
                if (progress != lastProgress) {
                    onProgress(progress)
                    lastProgress = progress
                }
            }
        }
    }
}
