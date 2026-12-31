package com.nexofiles.app.core

import android.app.Application
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class Server(val id: String, val name: String, val host: String, val port: Int, val share: String, val domain: String, val user: String) {
    val path: String get() = NetworkPlaces.PREFIX + id
}

/**
 * Shared folders saved by the user. Tabs, favorites and the clipboard refer to their items with
 * virtual paths, "/nexo-smb/<server>/<path in the share>", which never exist on the device.
 */
class NetworkPlaces(app: Application) {
    private val file = File(app.filesDir, "network.json")
    private val secrets = HashMap<String, String>() // Encrypted, by server.
    private val session = HashMap<String, String>() // Only when this device cannot encrypt them.
    private val open = HashMap<String, SmbShare>()
    var servers by mutableStateOf(load()); private set

    private fun load(): List<Server> = runCatching {
        val rows = JSONArray(file.readText())
        List(rows.length()) { i ->
            val r = rows.getJSONObject(i)
            r.optString("secret").takeIf { it.isNotEmpty() }?.let { secrets[r.getString("id")] = it }
            Server(r.getString("id"), r.getString("name"), r.getString("host"), r.getInt("port"), r.getString("share"), r.getString("domain"), r.getString("user"))
        }
    }.getOrDefault(emptyList())

    private fun store(next: List<Server>) {
        val rows = JSONArray()
        next.forEach {
            rows.put(JSONObject().put("id", it.id).put("name", it.name).put("host", it.host).put("port", it.port).put("share", it.share)
                .put("domain", it.domain).put("user", it.user).put("secret", secrets[it.id].orEmpty()))
        }
        val temp = File(file.path + ".tmp")
        temp.writeText(rows.toString())
        if (!temp.renameTo(file)) throw IOException("No se pudo guardar el servidor")
        servers = next
    }

    /** Connects first, so that a server is saved only if it works. A null password keeps the saved one. */
    @Synchronized fun save(server: Server, password: String?) {
        val secret = password ?: password(server.id).orEmpty()
        val connection = SmbShare.open(server.host, server.port, server.share, server.domain, server.user, secret)
        open.put(server.id, connection)?.close()
        secrets.remove(server.id); session.remove(server.id)
        if (server.user.isNotEmpty()) runCatching { encrypt(secret) }.onSuccess { secrets[server.id] = it }.onFailure { session[server.id] = secret }
        store(if (servers.any { it.id == server.id }) servers.map { if (it.id == server.id) server else it } else servers + server)
    }
    @Synchronized fun remove(server: Server) {
        open.remove(server.id)?.close(); secrets.remove(server.id); session.remove(server.id)
        store(servers.filterNot { it.id == server.id })
    }
    @Synchronized fun close() { open.values.forEach { it.close() }; open.clear() }

    private fun password(id: String): String? = session[id] ?: secrets[id]?.let { runCatching { decrypt(it) }.getOrNull() }

    /** The connection that holds [path], opened again if it was lost, and the path inside it. */
    @Synchronized fun resolve(path: String): Pair<SmbShare, String> {
        val rest = path.removePrefix(PREFIX)
        val id = rest.substringBefore('/')
        val server = servers.firstOrNull { it.id == id } ?: throw IOException("Ese servidor ya no está guardado")
        val share = open[id]?.takeIf { it.isConnected } ?: run {
            open.remove(id)?.close()
            val secret = if (server.user.isEmpty()) "" else password(id) ?: throw IOException("Edita el servidor y vuelve a escribir la contraseña")
            SmbShare.open(server.host, server.port, server.share, server.domain, server.user, secret).also { open[id] = it }
        }
        return share to rest.substringAfter('/', "")
    }
    fun list(path: String): List<FileItem> {
        val (share, inner) = resolve(path)
        val items = try { share.list(inner) } catch (e: IOException) {
            if (share.isConnected) throw e
            // The server closes idle connections; reading again is safe.
            resolve(path).first.list(inner)
        }
        return items.map { FileItem("$path/${it.name()}", it.name(), it.directory(), it.size(), it.modified()) }
    }
    /** Copy or move between the device and servers, or between servers. */
    fun transfer(from: String, to: String, move: Boolean, p: FileEngine.Progress) {
        if (!isRemote(from)) {
            val (share, folder) = resolve(to)
            share.upload(File(from), folder, p)
            if (move) deleteSource { FileEngine.delete(File(from), FileEngine.NONE) }
            return
        }
        val (source, inner) = resolve(from)
        val target = if (isRemote(to)) resolve(to) else null
        if (move && target?.first === source) { source.moveInside(inner, target.second); return }
        if (move && source.hasSkipped(inner)) throw IOException("Contiene enlaces o nombres que Android no admite; cópialo en vez de moverlo")
        if (target != null) source.copyTo(inner, target.first, target.second, p) else source.download(inner, File(to), p)
        if (move) deleteSource { source.delete(inner, FileEngine.NONE) }
    }
    private fun deleteSource(action: () -> Unit) {
        try { action() } catch (e: IOException) { throw IOException("La copia se completó, pero el origen no se eliminó por completo: ${e.message}", e) }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    private fun encrypt(text: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val body = cipher.doFinal(text.toByteArray())
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + "." + Base64.encodeToString(body, Base64.NO_WRAP)
    }
    private fun decrypt(text: String): String {
        val (iv, body) = text.split('.').map { Base64.decode(it, Base64.NO_WRAP) }
        return String(Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }.doFinal(body))
    }

    companion object {
        const val PREFIX = "/nexo-smb/"
        private const val KEY = "nexo-network"
        fun isRemote(path: String) = path.startsWith(PREFIX)
        fun newId(): String = UUID.randomUUID().toString()
    }
}
