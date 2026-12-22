package com.example.audio

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Lightweight, zero-dependency End-to-End (E2E) AES-256-GCM voice frame cipher.
 *
 * Key is derived locally from the active room passcode (never sent to or derived by the relay
 * for decrypting audio), so the server only forwards opaque encrypted packets.
 *
 * Wire format (even total byte length for backward compatibility):
 *   [0]      = 'E' (0x45)
 *   [1]      = 'N' (0x4E)
 *   [2..13]  = 12-byte random GCM IV
 *   [14..]   = AES-256-GCM ciphertext + 16-byte auth tag
 */
class E2eAudioCipher {
  private val rng = SecureRandom()
  @Volatile private var secretKey: SecretKeySpec? = null

  private val encryptCipher = ThreadLocal.withInitial {
    Cipher.getInstance(TRANSFORMATION)
  }
  private val decryptCipher = ThreadLocal.withInitial {
    Cipher.getInstance(TRANSFORMATION)
  }

  fun setRoomPasscode(passcode: String?) {
    val clean = passcode?.trim().orEmpty()
    if (clean.isEmpty()) {
      secretKey = null
      return
    }
    val digest = MessageDigest.getInstance("SHA-256")
      .digest("$KEY_DOMAIN$clean".toByteArray(Charsets.UTF_8))
    secretKey = SecretKeySpec(digest, "AES")
  }

  fun hasKey(): Boolean = secretKey != null

  fun encrypt(plaintext: ByteArray): ByteArray {
    val key = secretKey ?: return plaintext
    return try {
      val iv = ByteArray(IV_BYTES)
      rng.nextBytes(iv)
      val cipher = encryptCipher.get() ?: Cipher.getInstance(TRANSFORMATION)
      cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
      val ct = cipher.doFinal(plaintext)
      val out = ByteArray(HEADER_BYTES + ct.size)
      out[0] = MAGIC_0
      out[1] = MAGIC_1
      System.arraycopy(iv, 0, out, 2, IV_BYTES)
      System.arraycopy(ct, 0, out, HEADER_BYTES, ct.size)
      out
    } catch (_: Exception) {
      plaintext
    }
  }

  fun decrypt(bytes: ByteArray, offset: Int, length: Int): ByteArray? {
    if (!isEncryptedFrame(bytes, offset, length)) return null
    val key = secretKey ?: return null
    return try {
      val iv = bytes.copyOfRange(offset + 2, offset + HEADER_BYTES)
      val ctLen = length - HEADER_BYTES
      if (ctLen <= GCM_TAG_BYTES) return null
      val cipher = decryptCipher.get() ?: Cipher.getInstance(TRANSFORMATION)
      cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
      cipher.doFinal(bytes, offset + HEADER_BYTES, ctLen)
    } catch (_: Exception) {
      null
    }
  }

  companion object {
    private const val MAGIC_0: Byte = 0x45 // 'E'
    private const val MAGIC_1: Byte = 0x4E // 'N'
    private const val IV_BYTES = 12
    private const val HEADER_BYTES = 2 + IV_BYTES // 14 bytes
    private const val GCM_TAG_BITS = 128
    private const val GCM_TAG_BYTES = 16
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val KEY_DOMAIN = "daftarche-ptt-e2e-v1:"

    fun isEncryptedFrame(bytes: ByteArray, offset: Int, length: Int): Boolean {
      return length > HEADER_BYTES + GCM_TAG_BYTES &&
        bytes[offset] == MAGIC_0 &&
        bytes[offset + 1] == MAGIC_1
    }
  }
}
