package com.akavpn.app.update

/** One APK of a release. [abi] is the Android CPU type it is built for (e.g. "arm64-v8a"), if known. */
data class ReleaseAsset(val name: String, val url: String, val sizeBytes: Long, val abi: String? = null)

/** What changed in one version (from assets/whats_new.md or a release's latest.json). */
data class VersionNotes(val version: String, val items: List<String>)

/**
 * Rules for "Check for updates", free of Android types so they are unit-tested on the JVM.
 * The network, download and installer parts are in [AppUpdater].
 */
object UpdateLogic {

    /** Negative if [a] is older than [b], 0 if equal, positive if newer. "1.1.31" > "1.1.9", "1.1.2" > "1.0.40". */
    fun compareVersions(a: String, b: String): Int {
        val pa = parts(a)
        val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val d = pa.getOrElse(i) { 0 }.compareTo(pb.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    /** "v1.1.31" -> "1.1.31". */
    fun cleanVersion(tag: String): String = tag.trim().removePrefix("v").removePrefix("V")

    /** "1.1.31" (versionName = app version + CI build number) -> "1.1". */
    fun marketingVersion(versionName: String): String {
        val v = cleanVersion(versionName).substringBefore('-')
        val p = v.split('.')
        return if (p.size >= 3) p.dropLast(1).joinToString(".") else v
    }

    private fun parts(v: String): List<Int> =
        cleanVersion(v).substringBefore('-').split('.').map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }

    /** File-name endings of per-CPU APKs, if AKAvpn ever publishes them. Today there is one APK for every phone. */
    private val NAME_SUFFIX = mapOf("arm64-v8a" to "-arm64-v8a.apk", "armeabi-v7a" to "-armeabi-v7a.apk")

    /** The manifest's abi value for the APK that runs on every phone. */
    const val UNIVERSAL = "universal"

    /**
     * The APK for this phone: the first of [abis] (Build.SUPPORTED_ABIS, preferred first) that has
     * an APK, matched by the asset's abi field or else its file-name ending; otherwise the universal
     * APK (abi "universal", or the APK whose name has no CPU ending). Null if there is none.
     */
    fun pickApk(assets: List<ReleaseAsset>, abis: List<String>): ReleaseAsset? {
        val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        for (abi in abis) {
            apks.firstOrNull { it.abi == abi }?.let { return it }
            val suffix = NAME_SUFFIX[abi] ?: continue
            apks.firstOrNull { it.abi == null && it.name.endsWith(suffix, ignoreCase = true) }?.let { return it }
        }
        return apks.firstOrNull { it.abi == UNIVERSAL }
            ?: apks.firstOrNull { a -> a.abi == null && NAME_SUFFIX.values.none { a.name.endsWith(it, ignoreCase = true) } }
    }

    /** Sections of whats_new.md: "## 1.1" starts a version, "- text" is one change. */
    fun parseWhatsNew(text: String): List<VersionNotes> {
        val result = mutableListOf<VersionNotes>()
        var version: String? = null
        var items = mutableListOf<String>()
        fun flush() {
            version?.let { result += VersionNotes(it, items.toList()) }
        }
        text.lineSequence().map { it.trim() }.forEach { line ->
            when {
                line.startsWith("## ") -> {
                    flush()
                    version = cleanVersion(line.removePrefix("## "))
                    items = mutableListOf()
                }
                line.startsWith("- ") && version != null -> items += line.removePrefix("- ").trim()
            }
        }
        flush()
        return result
    }

    /** The automatic check runs once a day; also when the phone's clock was set back. */
    fun isCheckDue(now: Long, last: Long): Boolean = last <= 0 || last > now || now - last >= 24 * 60 * 60 * 1000L

    /**
     * The password for "Send the App", kept as a hash so it can't simply be read in the app or the code. It only stops
     * someone holding the phone from sending the app; it is not strong protection.
     */
    private const val SEND_PASSWORD_HASH = "8f771c35f42db53047ddb2bac8895ba27f812929dfb9cfe68a07e2ae38ffb730"

    fun isSendPassword(typed: String, hash: String = SEND_PASSWORD_HASH): Boolean =
        java.security.MessageDigest.getInstance("SHA-256").digest("AKAvpn:${typed.trim()}".toByteArray())
            .joinToString("") { "%02x".format(it) } == hash

    /** "45.3 MB". */
    fun formatSize(bytes: Long): String =
        if (bytes >= 1_048_576) String.format(java.util.Locale.US, "%.1f MB", bytes / 1_048_576.0)
        else String.format(java.util.Locale.US, "%d KB", (bytes / 1024).coerceAtLeast(1))
}
