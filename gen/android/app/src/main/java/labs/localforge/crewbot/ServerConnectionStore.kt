package labs.localforge.crewbot

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.net.URI
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class ServerConnection(
    val url: String = "",
    val token: String = "",
)

internal class ServerConnectionStore(context: Context) {
    private val preferences = context.getSharedPreferences("crewbot_server_connection", Context.MODE_PRIVATE)

    fun load(): ServerConnection = ServerConnection(
        url = preferences.getString("url", "").orEmpty(),
        token = decryptToken(preferences.getString("token", null)),
    )

    fun save(url: String, token: String) {
        val editor = preferences.edit().putString("url", url)
        if (token.isBlank()) {
            editor.remove("token")
        } else {
            editor.putString("token", encryptToken(token.trim()))
        }
        editor.apply()
    }

    private fun encryptToken(token: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val ciphertext = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv + ciphertext, Base64.NO_WRAP)
    }

    private fun decryptToken(encoded: String?): String {
        if (encoded.isNullOrBlank()) return ""
        return runCatching {
            val payload = Base64.decode(encoded, Base64.NO_WRAP)
            require(payload.size > GCM_IV_BYTES)
            val iv = payload.copyOfRange(0, GCM_IV_BYTES)
            val ciphertext = payload.copyOfRange(GCM_IV_BYTES, payload.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrDefault("")
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEY_ALIAS = "crewbot_server_token_v1"
        const val GCM_IV_BYTES = 12
        const val GCM_TAG_BITS = 128
    }
}

internal fun normalizeServerBaseUrl(value: String): String {
    val trimmed = value.trim().trimEnd('/')
    require(trimmed.isNotEmpty()) { "Enter the Loom server address." }
    val uri = try {
        URI(trimmed)
    } catch (_: Exception) {
        throw IllegalArgumentException("Enter an address such as http://12.0.0.5:8787.")
    }
    require(uri.scheme.equals("http", ignoreCase = true) || uri.scheme.equals("https", ignoreCase = true)) {
        "Use an http:// or https:// server address."
    }
    require(!uri.host.isNullOrBlank() && uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null) {
        "Enter only the server address, without a username, password, query, or fragment."
    }
    require(uri.path.isNullOrEmpty() || uri.path == "/") {
        "Enter the server address without a path."
    }
    return "${uri.scheme.lowercase()}://${uri.rawAuthority}"
}
