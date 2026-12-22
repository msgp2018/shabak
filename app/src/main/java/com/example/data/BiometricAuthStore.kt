package com.example.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore (AES-256-GCM) store for optional fingerprint login.
 *
 * Stores the user's latest manually verified passcode encrypted on-device alongside a SHA-256
 * fingerprint so we can immediately detect when the user logs in with a different/new passcode
 * and re-offer biometric activation. Always cleared immediately if the server rejects the code.
 */
class BiometricAuthStore(context: Context) {
  private val appContext = context.applicationContext
  private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  fun isBiometricAvailable(): Boolean {
    return try {
      val manager = BiometricManager.from(appContext)
      manager.canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS
    } catch (_: Exception) {
      false
    }
  }

  fun hasSavedCode(): Boolean {
    return !prefs.getString(KEY_CIPHERTEXT, null).isNullOrEmpty() &&
      !prefs.getString(KEY_IV, null).isNullOrEmpty() &&
      !prefs.getString(KEY_CODE_HASH, null).isNullOrEmpty()
  }

  fun isSameAsSaved(code: String): Boolean {
    val savedHash = prefs.getString(KEY_CODE_HASH, null) ?: return false
    return savedHash == sha256Hex(code.trim())
  }

  fun saveCode(code: String): Boolean {
    val trimmed = code.trim()
    if (trimmed.isEmpty()) return false
    return try {
      val secretKey = getOrCreateKey()
      val cipher = Cipher.getInstance(TRANSFORMATION)
      cipher.init(Cipher.ENCRYPT_MODE, secretKey)
      val iv = cipher.iv
      val encrypted = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))

      prefs.edit()
        .putString(KEY_CIPHERTEXT, Base64.encodeToString(encrypted, Base64.NO_WRAP))
        .putString(KEY_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
        .putString(KEY_CODE_HASH, sha256Hex(trimmed))
        .apply()
      true
    } catch (_: Exception) {
      clear()
      false
    }
  }

  fun readSavedCode(): String? {
    val cipherB64 = prefs.getString(KEY_CIPHERTEXT, null) ?: return null
    val ivB64 = prefs.getString(KEY_IV, null) ?: return null
    return try {
      val secretKey = getOrCreateKey()
      val iv = Base64.decode(ivB64, Base64.NO_WRAP)
      val ciphertext = Base64.decode(cipherB64, Base64.NO_WRAP)
      val cipher = Cipher.getInstance(TRANSFORMATION)
      cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
      val plain = cipher.doFinal(ciphertext)
      String(plain, Charsets.UTF_8).takeIf { it.isNotBlank() }
    } catch (_: Exception) {
      clear()
      null
    }
  }

  fun clear() {
    prefs.edit().clear().apply()
  }

  private fun getOrCreateKey(): SecretKey {
    val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
    if (existing != null) return existing

    val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
    val spec = KeyGenParameterSpec.Builder(
      KEY_ALIAS,
      KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
    )
      .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
      .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
      .setKeySize(256)
      .build()
    keyGen.init(spec)
    return keyGen.generateKey()
  }

  private fun sha256Hex(value: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
  }

  companion object {
    const val AUTHENTICATORS =
      BiometricManager.Authenticators.BIOMETRIC_STRONG or
        BiometricManager.Authenticators.BIOMETRIC_WEAK

    private const val PREFS_NAME = "tactical_ptt_bio_prefs"
    private const val KEY_CIPHERTEXT = "enc_passcode"
    private const val KEY_IV = "enc_iv"
    private const val KEY_CODE_HASH = "passcode_sha256"
    private const val KEY_ALIAS = "daftarche_biometric_aes_key"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
  }
}
