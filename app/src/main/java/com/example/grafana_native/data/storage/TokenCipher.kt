package com.example.grafana_native.data.storage

import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties

data class EncryptedToken(
    val ciphertext: ByteArray,
    val iv: ByteArray,
)

class TokenCipher(
    private val alias: String = "grafana_native_tokens",
) {
    fun encrypt(token: String): EncryptedToken {
        require(token.isNotBlank()) { "Token 不能为空" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        return EncryptedToken(cipher.doFinal(token.toByteArray(Charsets.UTF_8)), cipher.iv)
    }

    fun decrypt(encrypted: EncryptedToken): String {
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, encrypted.iv))
            return cipher.doFinal(encrypted.ciphertext).toString(Charsets.UTF_8)
        } catch (exception: GeneralSecurityException) {
            throw CredentialException("凭据无法解密，请重新输入 Token")
        }
    }

    fun deleteKey() {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        keyStore.deleteEntry(alias)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }
}

class CredentialException(message: String) : Exception(message)
