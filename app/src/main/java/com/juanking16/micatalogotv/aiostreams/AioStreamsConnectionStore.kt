package com.juanking16.micatalogotv.aiostreams

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores one AIOStreams connection per local MiCatalogo profile.
 *
 * The AES-256 key is generated and retained by Android Keystore. Only the
 * authenticated ciphertext is written to private SharedPreferences.
 * This class never logs credentials or decrypted payloads.
 */
class AioStreamsConnectionStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    @Synchronized
    fun save(profileId: String, connection: AioStreamsConnection) {
        validateProfileId(profileId)
        validateConnection(connection)

        val payload = JSONObject()
            .put("instanceUrl", connection.instanceUrl.trim().trimEnd('/'))
            .put("uuid", connection.uuid)
            .put("password", connection.password)
            .toString()
            .toByteArray(Charsets.UTF_8)

        val encrypted = encrypt(keyFor(profileId), payload)
        val encoded = Base64.encodeToString(encrypted, Base64.NO_WRAP)

        check(preferences.edit().putString(storageKey(profileId), encoded).commit()) {
            "No se pudo guardar la conexión cifrada."
        }
    }

    @Synchronized
    fun load(profileId: String): AioStreamsConnection? {
        validateProfileId(profileId)
        val encoded = preferences.getString(storageKey(profileId), null) ?: return null

        return try {
            val encrypted = Base64.decode(encoded, Base64.NO_WRAP)
            val plain = decrypt(keyFor(profileId), encrypted)
            val json = JSONObject(String(plain, Charsets.UTF_8))
            AioStreamsConnection(
                instanceUrl = json.getString("instanceUrl"),
                uuid = json.getString("uuid"),
                password = json.getString("password")
            )
        } catch (error: Exception) {
            throw SecurityException(
                "No se pudo descifrar la conexión de AIOStreams para este perfil.",
                error
            )
        }
    }

    @Synchronized
    fun hasConnection(profileId: String): Boolean {
        validateProfileId(profileId)
        return preferences.contains(storageKey(profileId))
    }

    @Synchronized
    fun remove(profileId: String) {
        validateProfileId(profileId)
        check(preferences.edit().remove(storageKey(profileId)).commit()) {
            "No se pudo eliminar la conexión guardada."
        }
        keyStore().deleteEntry(keyAlias(profileId))
    }

    private fun validateConnection(connection: AioStreamsConnection) {
        val parsed = Uri.parse(connection.instanceUrl.trim())
        require(parsed.scheme.equals("https", ignoreCase = true) &&
            !parsed.host.isNullOrBlank() &&
            parsed.userInfo == null &&
            parsed.query == null &&
            parsed.fragment == null) {
            "Usa una URL HTTPS válida de la instancia, sin usuario, contraseña ni parámetros."
        }
        require(connection.uuid.isNotBlank() && connection.password.isNotBlank()) {
            "El UUID y la contraseña de AIOStreams son obligatorios."
        }
    }

    private fun validateProfileId(profileId: String) {
        require(profileId.isNotBlank()) { "El identificador del perfil es obligatorio." }
    }

    private fun encrypt(key: SecretKey, plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val encrypted = cipher.doFinal(plain)
        val iv = cipher.iv
        return ByteBuffer.allocate(1 + iv.size + encrypted.size)
            .put(iv.size.toByte())
            .put(iv)
            .put(encrypted)
            .array()
    }

    private fun decrypt(key: SecretKey, payload: ByteArray): ByteArray {
        require(payload.isNotEmpty()) { "Datos cifrados vacíos." }
        val buffer = ByteBuffer.wrap(payload)
        val ivLength = buffer.get().toInt() and 0xff
        require(ivLength in 12..16 && buffer.remaining() > ivLength) {
            "Formato de conexión cifrada no válido."
        }
        val iv = ByteArray(ivLength)
        buffer.get(iv)
        val ciphertext = ByteArray(buffer.remaining())
        buffer.get(ciphertext)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }

    private fun keyFor(profileId: String): SecretKey {
        val store = keyStore()
        val alias = keyAlias(profileId)
        val existing = store.getKey(alias, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun keyStore(): KeyStore =
        KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun storageKey(profileId: String): String =
        "profile_" + digest(profileId)

    private fun keyAlias(profileId: String): String =
        KEY_ALIAS_PREFIX + digest(profileId)

    private fun digest(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }

    private companion object {
        const val PREFS_NAME = "aiostreams_connections_v1"
        const val KEY_ALIAS_PREFIX = "micatalogo_aiostreams_"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
