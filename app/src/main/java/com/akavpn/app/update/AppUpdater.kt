package com.akavpn.app.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.akavpn.app.R
import com.akavpn.app.system.localized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** The newest published release and the APK for this phone. */
data class ReleaseInfo(
    val version: String,
    val notes: List<String>,
    val apk: ReleaseAsset?,
    val pageUrl: String,
)

/**
 * In-app updates from the public abukaiser/AKAvpn-releases repository (APKs only, no code),
 * where the cloud build publishes every build from main.
 *
 * The app goes online for this when the user taps "Check for updates", and once a day when it is opened
 * (Settings › Updates › Check automatically); the APK is downloaded only after the user says so.
 * It reads latest.json, which the workflow attaches to every release, as an ordinary download
 * (github.com/<repo>/releases/latest/download/latest.json): unlike api.github.com it has no
 * 60-requests-per-hour limit, which phones on mobile data (many users behind one address) hit.
 * It downloads the APK for this phone's CPU into the cache and opens Android's installer, which
 * always asks "Update this app?" and accepts only an APK signed with the same permanent key.
 *
 * Needs REQUEST_INSTALL_PACKAGES. Remove this feature before any Google Play release: Play
 * handles updates itself and does not allow self-updating apps.
 */
class AppUpdater(private val context: Context) {

    private val updatesDir get() = File(context.cacheDir, "updates")

    /** This app's versionName, e.g. "1.1.12" (the cloud build's run number is the last part). */
    val currentVersion: String by lazy {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }
    private val prefs get() = context.getSharedPreferences("updates", Context.MODE_PRIVATE)

    /** Finds the latest release: latest.json first, the GitHub API as fallback. */
    suspend fun fetchLatest(): ReleaseInfo = withContext(Dispatchers.IO) {
        try {
            fetchManifest()
        } catch (e: java.net.UnknownHostException) {
            throw e // offline: the API won't answer either
        } catch (e: java.net.ConnectException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fetchFromApi()
        }
    }

    /** latest.json: {"version": "1.1.31", "notes": ["…"], "assets": [{"name", "size", "url", "abi"}]}. */
    private fun fetchManifest(): ReleaseInfo {
        val json = JSONObject(get(LATEST_MANIFEST_URL, accept = "application/json"))
        val version = UpdateLogic.cleanVersion(json.getString("version"))
        val notesJson = json.optJSONArray("notes")
        val notes = (0 until (notesJson?.length() ?: 0)).map { notesJson!!.getString(it) }
        val assetsJson = json.getJSONArray("assets")
        val assets = (0 until assetsJson.length()).map { i ->
            val a = assetsJson.getJSONObject(i)
            ReleaseAsset(a.getString("name"), a.getString("url"), a.optLong("size"), a.optString("abi").ifEmpty { null })
        }
        return ReleaseInfo(version, notes, UpdateLogic.pickApk(assets, Build.SUPPORTED_ABIS.toList()), json.optString("page").ifEmpty { RELEASES_URL })
    }

    /** The GitHub API (60 requests per hour per address without a login): for releases without latest.json. */
    private fun fetchFromApi(): ReleaseInfo {
        val json = JSONObject(get(LATEST_RELEASE_API, accept = "application/vnd.github+json"))
        val assetsJson = json.optJSONArray("assets")
        val assets = (0 until (assetsJson?.length() ?: 0)).map { i ->
            val a = assetsJson!!.getJSONObject(i)
            ReleaseAsset(a.getString("name"), a.getString("browser_download_url"), a.optLong("size"))
        }
        // Tags look like "v1.1.31", the same as the app's versionName "1.1.31".
        val version = UpdateLogic.cleanVersion(json.getString("tag_name"))
        return ReleaseInfo(version, emptyList(), UpdateLogic.pickApk(assets, Build.SUPPORTED_ABIS.toList()), json.optString("html_url").ifEmpty { RELEASES_URL })
    }

    /** GET [url] (following redirects) and return the body as text. */
    private fun get(url: String, accept: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", accept)
            setRequestProperty("User-Agent", "AKAvpn/$currentVersion")
        }
        try {
            when (val code = conn.responseCode) {
                HttpURLConnection.HTTP_OK -> Unit
                HttpURLConnection.HTTP_NOT_FOUND -> throw UpdateException(UpdateException.Reason.NOT_FOUND)
                403, 429 -> throw UpdateException(UpdateException.Reason.RATE_LIMITED)
                else -> throw UpdateException(UpdateException.Reason.SERVER, code)
            }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    fun isNewer(release: ReleaseInfo): Boolean = UpdateLogic.compareVersions(release.version, currentVersion) > 0

    /**
     * Downloads the release's APK into the cache, reporting 0..1 to [onProgress]. Cancelling the
     * coroutine stops the download and deletes the partial file. Returns the checked APK.
     */
    suspend fun download(release: ReleaseInfo, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val asset = release.apk ?: throw UpdateException(UpdateException.Reason.NO_APK)
        if (!asset.url.startsWith("https://", ignoreCase = true)) throw UpdateException(UpdateException.Reason.NOT_AKAVPN)
        updatesDir.mkdirs()
        val target = File(updatesDir, "AKAvpn-update-${release.version}.apk")
        val partial = File(updatesDir, target.name + ".part")
        partial.delete()
        val conn = (URL(asset.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "AKAvpn/$currentVersion")
        }
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) throw UpdateException(UpdateException.Reason.SERVER, conn.responseCode)
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: asset.sizeBytes
            var written = 0L
            var lastReported = -1
            conn.inputStream.use { input ->
                partial.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        written += n
                        if (total > 0) {
                            val percent = (written * 100 / total).toInt()
                            if (percent != lastReported) {
                                lastReported = percent
                                onProgress((written.toFloat() / total).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
            }
            if (asset.sizeBytes > 0 && written != asset.sizeBytes) throw UpdateException(UpdateException.Reason.INCOMPLETE)
            // Make sure it really is AKAvpn before handing it to the installer.
            @Suppress("DEPRECATION")
            val info = context.packageManager.getPackageArchiveInfo(partial.path, 0)
                ?: throw UpdateException(UpdateException.Reason.NOT_AKAVPN)
            if (info.packageName != context.packageName) throw UpdateException(UpdateException.Reason.NOT_AKAVPN)
            target.delete()
            if (!partial.renameTo(target)) throw IOException("Could not save the download")
            onProgress(1f)
            target
        } catch (e: Throwable) {
            partial.delete()
            throw e
        } finally {
            conn.disconnect()
        }
    }

    /** False until the user allows AKAvpn under Android's "Install unknown apps". */
    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    /** Opens Android's "Install unknown apps" switch for AKAvpn. */
    fun openInstallPermission(): Boolean =
        start(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))

    /** Opens Android's installer for [apk] ("Do you want to update this app?"). */
    fun install(apk: File): Boolean {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        return start(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }

    fun autoCheckDue(): Boolean = UpdateLogic.isCheckDue(System.currentTimeMillis(), prefs.getLong(KEY_LAST_AUTO_CHECK, 0))
    fun rememberAutoCheck() = prefs.edit().putLong(KEY_LAST_AUTO_CHECK, System.currentTimeMillis()).apply()

    /**
     * A copy of the installed app file with a readable name, to send to someone. It is in the updates folder, which
     * the FileProvider may share a file from, and which is emptied after the next update.
     */
    suspend fun appFile(): File = withContext(Dispatchers.IO) {
        val installed = File(context.applicationInfo.sourceDir)
        val copy = File(updatesDir, "send/AKAvpn-${UpdateLogic.cleanVersion(currentVersion)}.apk")
        if (copy.length() != installed.length() || copy.lastModified() < installed.lastModified()) {
            copy.parentFile!!.mkdirs()
            // Under another name until it is complete, so half a file is never sent.
            val partial = File(copy.path + ".part")
            try {
                installed.copyTo(partial, overwrite = true)
                copy.delete()
                if (!partial.renameTo(copy)) throw IOException("Could not save the copy")
            } finally {
                partial.delete()
            }
        }
        copy
    }

    /** Android's Share sheet (WhatsApp, Bluetooth, Quick Share…) with [apk]. */
    fun send(apk: File): Boolean {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        val intent = Intent(Intent.ACTION_SEND)
            .setType("application/vnd.android.package-archive")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return start(Intent.createChooser(intent, context.localized().getString(R.string.send_app)))
    }

    /** Opens the releases page in the browser (when a release has no APK). Web addresses only. */
    fun openReleasePage(url: String): Boolean =
        start(Intent(Intent.ACTION_VIEW, Uri.parse(url.takeIf { it.startsWith("https://", ignoreCase = true) } ?: RELEASES_URL)))

    /**
     * Called once at start. If this version is newer than the one that ran last time, deletes the
     * downloaded update and returns the notes to show ("AKAvpn was updated"). Null otherwise,
     * also on the first run that records the version (new install, or the update adding this).
     */
    fun checkWhetherUpdated(): VersionNotes? {
        val current = currentVersion
        val last = prefs.getString(KEY_LAST_RUN_VERSION, "").orEmpty()
        if (last == current) return null
        updatesDir.deleteRecursively()
        prefs.edit().putString(KEY_LAST_RUN_VERSION, current).apply()
        if (last.isEmpty() || UpdateLogic.compareVersions(current, last) <= 0) return null
        val marketing = UpdateLogic.marketingVersion(current)
        val items = versionHistory().firstOrNull { it.version == marketing }?.items.orEmpty()
        return VersionNotes(current, items)
    }

    /** Version history bundled with the app (assets/whats_new.md), newest first. */
    fun versionHistory(): List<VersionNotes> = try {
        UpdateLogic.parseWhatsNew(context.assets.open(WHATS_NEW_ASSET).bufferedReader().use { it.readText() })
    } catch (e: IOException) {
        emptyList()
    }

    private fun start(intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }

    companion object {
        /** Public repository holding only the published APKs, so the code repository can be private. */
        const val GITHUB_REPO = "abukaiser/AKAvpn-releases"
        const val RELEASES_URL = "https://github.com/$GITHUB_REPO/releases"
        const val LATEST_MANIFEST_URL = "https://github.com/$GITHUB_REPO/releases/latest/download/latest.json"
        const val LATEST_RELEASE_API = "https://api.github.com/repos/$GITHUB_REPO/releases/latest"
        private const val WHATS_NEW_ASSET = "whats_new.md"
        const val KEY_LAST_AUTO_CHECK = "last_auto_check"
        private const val KEY_LAST_RUN_VERSION = "last_run_version"
    }
}

/** A failed check or download; the UI turns [reason] into a translated message. */
class UpdateException(val reason: Reason, val code: Int = 0) : IOException(reason.name) {
    enum class Reason { NOT_FOUND, RATE_LIMITED, SERVER, NO_APK, INCOMPLETE, NOT_AKAVPN }
}
