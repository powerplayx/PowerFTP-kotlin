package com.powerftp.kotlin.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.powerftp.kotlin.core.SecretCipher
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypts saved passwords with an AES-GCM key held by Android Keystore. If Keystore
 * key generation is unavailable on a device (or in an emulator image without a
 * working keystore), an app-private AES key file is used as a fallback so the app
 * remains usable; the fallback is still encrypted at rest but has no hardware backing.
 */
class AndroidSecretCipher(context: Context) : SecretCipher {
    private val delegate: SecretCipher = try {
        KeystoreCipher()
    } catch (_: Exception) {
        FileKeyCipher(File(context.filesDir, "password-fallback.key"))
    }

    override fun protect(plainText: String): String = delegate.protect(plainText)
    override fun unprotect(protectedText: String): String = delegate.unprotect(protectedText)
}

private class KeystoreCipher : SecretCipher {
    private val keyStore: KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun getOrCreateKey(): SecretKey {
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    override fun protect(plainText: String): String {
        if (plainText.isEmpty()) return ""
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val combined = cipher.iv + encrypted
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    override fun unprotect(protectedText: String): String {
        if (protectedText.isEmpty()) return ""
        val combined = try {
            Base64.decode(protectedText, Base64.DEFAULT)
        } catch (_: Exception) {
            return ""
        }
        if (combined.size <= IV_SIZE) return ""
        val iv = combined.copyOfRange(0, IV_SIZE)
        val encrypted = combined.copyOfRange(IV_SIZE, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, iv))
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }

    companion object {
        private const val ALIAS = "powerftp.site-passwords.v1"
        private const val IV_SIZE = 12
        private const val TAG_BITS = 128
    }
}

private class FileKeyCipher(private val keyFile: File) : SecretCipher {
    private fun loadKey(): SecretKey {
        if (keyFile.isFile) {
            val bytes = keyFile.readBytes()
            if (bytes.size == 32) return SecretKeySpec(bytes, "AES")
        }
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        keyFile.parentFile?.mkdirs()
        keyFile.writeBytes(bytes)
        return SecretKeySpec(bytes, "AES")
    }

    override fun protect(plainText: String): String {
        if (plainText.isEmpty()) return ""
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, loadKey())
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
    }

    override fun unprotect(protectedText: String): String {
        if (protectedText.isEmpty()) return ""
        val combined = try {
            Base64.decode(protectedText, Base64.DEFAULT)
        } catch (_: Exception) {
            return ""
        }
        if (combined.size <= 12) return ""
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, loadKey(), GCMParameterSpec(128, combined.copyOfRange(0, 12)))
            String(cipher.doFinal(combined.copyOfRange(12, combined.size)), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }
}
