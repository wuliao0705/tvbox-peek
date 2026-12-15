package dev.yingzhou.app.reader.legado.account

import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** No process-local credential cache. Every transaction reloads under a cross-process file lock. */
internal class SourceAccountDisk(
    private val directory: File,
    private val key: () -> SecretKey,
    private val legacyRead: (String) -> ByteArray? = { null },
    private val legacyRemove: (String) -> Unit = {}
) {
    companion object {
        private val gate = Any()
        private const val LIMIT = 1024 * 1024
        internal fun digest(source: String) = MessageDigest.getInstance("SHA-256")
            .digest(source.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
    }
    private fun decrypt(source: String, bytes: ByteArray): JSONObject {
        require(bytes.size in 29..(LIMIT + 28)) { "书源账号文件大小无效" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        cipher.updateAAD(source.toByteArray(Charsets.UTF_8))
        return JSONObject(String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8))
    }
    private fun write(source: String, file: AtomicFile, root: JSONObject) {
        val plain = root.toString().toByteArray(Charsets.UTF_8)
        require(plain.size <= LIMIT) { "书源状态超过保存上限" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(source.toByteArray(Charsets.UTF_8))
        val encrypted = cipher.iv + cipher.doFinal(plain)
        val output = file.startWrite()
        try {
            output.write(encrypted)
            output.fd.sync()
            file.finishWrite(output)
            // AtomicFile logs some rename errors instead of throwing; never report a failed save as success.
            check(file.readFully().contentEquals(encrypted)) { "书源账号保存校验失败" }
        } catch (e: Exception) {
            file.failWrite(output)
            throw e
        }
    }
    fun <T> transaction(source: String, update: Boolean = false, block: (JSONObject) -> T): T = synchronized(gate) {
        require(source.isNotBlank() && source.length <= 4096) { "书源标识无效" }
        check(directory.isDirectory || directory.mkdirs() || directory.isDirectory) { "书源账号目录不可写" }
        val name = digest(source)
        RandomAccessFile(File(directory, "$name.lock"), "rw").use { lock ->
            lock.channel.lock().use {
                val file = AtomicFile(File(directory, "$name.enc"))
                val root = if (file.baseFile.exists() || File(directory, "$name.enc.bak").exists()) {
                    decrypt(source, file.readFully()).also {
                        // A previous migration may have committed the file but failed prefs cleanup.
                        if (legacyRead(name) != null) legacyRemove(name)
                    }
                } else {
                    legacyRead(name)?.let { bytes ->
                        decrypt(source, bytes).also { migrated ->
                            write(source, file, migrated)
                            legacyRemove(name)
                        }
                    } ?: JSONObject()
                }
                val result = block(root)
                if (update) write(source, file, root)
                result
            }
        }
    }
}
