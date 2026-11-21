package com.dualseek.app.ui.settings

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.dualseek.app.network.ServiceProvider
import com.dualseek.app.network.builtInDeepSeek
import java.io.File
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class ApiKeyStore(context: Context) {
    private val directory = context.noBackupFilesDir

    private fun file(providerId: String): AtomicFile {
        val name = if (providerId == builtInDeepSeek.id) "deepseek_api_key" else "provider_key_$providerId"
        return AtomicFile(File(directory, name))
    }

    fun read(provider: ServiceProvider): String = try {
        val stored = file(provider.id).readFully()
        val key = loadKey() ?: throw IOException("Credential key is unavailable")
        val cipher = Cipher.getInstance(Transformation)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, stored.copyOfRange(0, IvLength)))
        if (provider.id != builtInDeepSeek.id) cipher.updateAAD(provider.baseUrl.toByteArray(Charsets.UTF_8))
        cipher.doFinal(stored, IvLength, stored.size - IvLength).toString(Charsets.UTF_8)
    } catch (_: Exception) {
        ""
    }

    fun save(provider: ServiceProvider, value: String) {
        val file = file(provider.id)
        if (value.isEmpty()) {
            file.delete()
            if (file.baseFile.exists()) throw IOException("Credential could not be removed")
            return
        }
        val cipher = Cipher.getInstance(Transformation)
        cipher.init(Cipher.ENCRYPT_MODE, loadKey() ?: createKey())
        check(cipher.iv.size == IvLength)
        if (provider.id != builtInDeepSeek.id) cipher.updateAAD(provider.baseUrl.toByteArray(Charsets.UTF_8))
        val bytes = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val out = file.startWrite()
        try {
            out.write(bytes)
            file.finishWrite(out)
        } catch (error: Exception) {
            file.failWrite(out)
            throw error
        }
    }

    private fun loadKey(): SecretKey? = KeyStore.getInstance(Provider).run {
        load(null)
        getKey(Alias, null) as? SecretKey
    }

    private fun createKey(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, Provider).run {
        init(KeyGenParameterSpec.Builder(Alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build())
        generateKey()
    }

    private companion object {
        const val Provider = "AndroidKeyStore"
        const val Transformation = "AES/GCM/NoPadding"
        const val Alias = "dualseek.deepseek.credentials"
        const val IvLength = 12
    }
}
