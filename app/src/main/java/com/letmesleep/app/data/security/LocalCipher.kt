package com.letmesleep.app.data.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface TextCipher {
    fun encrypt(plainText: String): String
    fun decrypt(cipherText: String): String?

    fun encryptResult(plainText: String): Result<String> = runCatching { encrypt(plainText) }

    fun decryptResult(cipherText: String): Result<String> =
        decrypt(cipherText)?.let { Result.success(it) }
            ?: Result.failure(IllegalStateException("密钥不可用或密文损坏"))
}

class LocalCipher(
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) : TextCipher {

    @Volatile
    private var cachedKey: SecretKey? = null
    private val keyLock = Any()

    override fun encrypt(plainText: String): String {
        return encryptResult(plainText).getOrDefault("")
    }

    override fun encryptResult(plainText: String): Result<String> {
        if (plainText.isEmpty()) return Result.success("")
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
            val dataB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
            "$PREFIX$ivB64:$dataB64"
        }
    }

    override fun decrypt(cipherText: String): String? {
        return decryptResult(cipherText).getOrNull()
    }

    override fun decryptResult(cipherText: String): Result<String> {
        if (cipherText.isEmpty()) return Result.success("")
        if (!cipherText.startsWith(PREFIX)) {
            return Result.failure(IllegalArgumentException("未知密文格式"))
        }
        val payload = cipherText.removePrefix(PREFIX)
        val parts = payload.split(':', limit = 2)
        if (parts.size != 2) {
            return Result.failure(IllegalArgumentException("密文载荷不完整"))
        }

        return runCatching {
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val encrypted = Base64.decode(parts[1], Base64.NO_WRAP)
            val key = getExistingKey() ?: error("Keystore 密钥不存在或已失效")
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        }
    }

    private fun getExistingKey(): SecretKey? {
        cachedKey?.let { return it }
        return synchronized(keyLock) {
            cachedKey?.let { return@synchronized it }
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            (ks.getKey(keyAlias, null) as? SecretKey)?.also { cachedKey = it }
        }
    }

    private fun getOrCreateKey(): SecretKey {
        getExistingKey()?.let { return it }
        return synchronized(keyLock) {
            getExistingKey()?.let { return@synchronized it }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            generator.init(spec)
            generator.generateKey().also { cachedKey = it }
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEFAULT_KEY_ALIAS = "letmesleep_aes_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val PREFIX = "v1:"
    }
}
