package com.akavpn.app.data

import android.content.Context
import androidx.core.content.edit
import com.akavpn.app.config.ImportResult
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Non-secret information shown in the app. The keys themselves live only in the encrypted file. */
data class Profile(
    val id: String,
    val name: String,
    val server: String,
    val ipv6Supported: Boolean,
    val importedAt: Long,
)

/**
 * Saves profiles. Each profile's WireGuard config (with the private key) is encrypted with
 * [SecureBox] and written to the app's private no-backup folder. Only the display name and
 * server address are kept unencrypted, in private app preferences.
 */
class ProfileStore(context: Context) {
    private val prefs = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)
    private val dir = File(context.noBackupFilesDir, "profiles").apply { mkdirs() }
    private val lock = Any()

    fun list(): List<Profile> = synchronized(lock) {
        val arr = JSONArray(prefs.getString(KEY_LIST, "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Profile(
                id = o.getString("id"),
                name = o.getString("name"),
                server = o.getString("server"),
                ipv6Supported = o.optBoolean("ipv6", false),
                importedAt = o.optLong("importedAt", 0),
            )
        }
    }

    fun get(id: String): Profile? = list().firstOrNull { it.id == id }

    var selectedId: String?
        get() = synchronized(lock) {
            val id = prefs.getString(KEY_SELECTED, null)
            val all = list()
            if (all.any { it.id == id }) id else all.firstOrNull()?.id
        }
        set(value) = synchronized(lock) { prefs.edit { putString(KEY_SELECTED, value) } }

    fun add(displayName: String, valid: ImportResult.Valid): Profile = synchronized(lock) {
        val existing = list()
        val name = uniqueName(displayName, existing)

        val profile = Profile(
            id = UUID.randomUUID().toString(),
            name = name,
            server = valid.summary.endpointHost,
            ipv6Supported = valid.summary.ipv6Supported,
            importedAt = System.currentTimeMillis(),
        )
        val tmp = File(dir, "${profile.id}.tmp")
        tmp.writeBytes(SecureBox.encrypt(valid.hardenedConfig.toByteArray(Charsets.UTF_8)))
        check(tmp.renameTo(File(dir, "${profile.id}.wg"))) { "Couldn't save the profile" }
        save(existing + profile)
        if (existing.isEmpty()) selectedId = profile.id
        profile
    }

    fun rename(id: String, displayName: String) = synchronized(lock) {
        val all = list()
        val name = uniqueName(displayName.trim(), all.filterNot { it.id == id })
        save(all.map { if (it.id == id) it.copy(name = name) else it })
    }

    private fun uniqueName(displayName: String, others: List<Profile>): String {
        val base = displayName.ifBlank { "VPN profile" }
        var name = base
        var n = 2
        while (others.any { it.name == name }) name = "$base (${n++})"
        return name
    }

    /** Decrypts the saved config. Only call when connecting. */
    fun loadConfig(id: String): String = synchronized(lock) {
        String(SecureBox.decrypt(File(dir, "$id.wg").readBytes()), Charsets.UTF_8)
    }

    /** Deletes a profile and its encrypted keys. When the last profile goes, the encryption key goes too. */
    fun delete(id: String) = synchronized(lock) {
        val remaining = list().filterNot { it.id == id }
        File(dir, "$id.wg").delete()
        save(remaining)
        if (prefs.getString(KEY_SELECTED, null) == id) {
            prefs.edit { putString(KEY_SELECTED, remaining.firstOrNull()?.id) }
        }
        if (remaining.isEmpty()) {
            dir.listFiles()?.forEach { it.delete() }
            SecureBox.deleteKey()
        }
    }

    private fun save(profiles: List<Profile>) {
        val arr = JSONArray()
        profiles.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("name", it.name)
                    .put("server", it.server)
                    .put("ipv6", it.ipv6Supported)
                    .put("importedAt", it.importedAt),
            )
        }
        prefs.edit { putString(KEY_LIST, arr.toString()) }
    }

    private companion object {
        const val KEY_LIST = "list"
        const val KEY_SELECTED = "selected"
    }
}
