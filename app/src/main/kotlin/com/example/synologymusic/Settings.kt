package com.example.synologymusic

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Ajustes en almacenamiento privado de la app. La contraseña se cifra con una clave AES-GCM del Android Keystore. */
class Settings(ctx: Context) {
    private val p = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    var server: String get() = p.getString("server", "") ?: ""; set(v) = p.edit().putString("server", v).remove("resolved").apply()
    /** Dirección resuelta a partir de un ID de QuickConnect (se vuelve a resolver si falla). */
    var resolved: String get() = p.getString("resolved", "") ?: ""; set(v) = p.edit().putString("resolved", v).apply()
    val isQuickConnectId get() = server.trim().let { it.isNotEmpty() && '.' !in it && ':' !in it && '/' !in it }
    var user: String get() = p.getString("user", "") ?: ""; set(v) = p.edit().putString("user", v).apply()
    /** Token de dispositivo de DSM para no pedir el código de 2 pasos en cada inicio de sesión. */
    var deviceId: String get() = p.getString("device_id", "") ?: ""; set(v) = p.edit().putString("device_id", v).apply()

    var password: String
        get() {
            p.getString("pw", null)?.let { return runCatching { decrypt(it) }.getOrDefault("") }
            // Migración desde versiones de prueba que la guardaban sin cifrar
            return p.getString("password", "")?.also { if (it.isNotEmpty()) password = it }.orEmpty()
        }
        set(v) = p.edit().remove("password").putString("pw", if (v.isEmpty()) "" else encrypt(v)).apply()

    /** Modo demostración: biblioteca local de ejemplo, sin NAS. */
    var demo: Boolean get() = p.getBoolean("demo", false); set(v) = p.edit().putBoolean("demo", v).apply()
    /** Modo sin conexión: solo se usa la música descargada, sin hablar con el NAS. */
    var offline: Boolean get() = p.getBoolean("offline", false); set(v) = p.edit().putBoolean("offline", v).apply()
    val isConfigured get() = demo || offline || (server.isNotBlank() && user.isNotBlank())

    /** Acepta un ID de QuickConnect ("miNAS"), un host ("miNAS.fr2.quickconnect.to") o una URL completa. */
    val baseUrl: String get() {
        val s = server.trim()
        return when {
            s.startsWith("http://") || s.startsWith("https://") -> s
            isQuickConnectId -> resolved
            else -> "https://$s"
        }
    }
    fun clear() = p.edit().clear().apply()

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    private fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(c.iv + c.doFinal(plain.toByteArray()), Base64.NO_WRAP)
    }
    private fun decrypt(enc: String): String {
        if (enc.isEmpty()) return ""
        val b = Base64.decode(enc, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b.copyOfRange(0, 12))) }
        return String(c.doFinal(b.copyOfRange(12, b.size)))
    }
    private companion object { const val ALIAS = "nas_music_password" }
}
