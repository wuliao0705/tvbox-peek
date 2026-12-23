package dev.yingzhou.app.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * AndroidKeyStore AES-256-GCM 密钥获取共用口径（优化56-路B 合并：网盘凭据、
 * TG 授权、TMDB Token、书源账号此前各写一份，规格逐字一致）。
 * 各存储仍用自己的 alias，互不串台；已生成的旧密钥按 alias 原样取回，
 * 密文格式与解密路径不变。规格不同的存储（如音乐变量）不走这里。
 */
object KeystoreKeys {

    /** 取 alias 对应密钥，没有则按 AES-256-GCM 规格新建。 */
    fun aesGcmKey(alias: String): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build())
        }.generateKey()
    }
}
