package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Synthesizes authentic tactical handheld walkie-talkie audio cues (MDC-style TX chirp,
 * classic dual-tone roger beep with subtle squelch tail, RX carrier-open tick, and
 * descending error alert) using PCM16 [AudioTrack] on USAGE_MEDIA so sounds are crisp
 * and unmistakable on every Android device.
 */
class TacticalTonePlayer {
  private val executor = Executors.newSingleThreadExecutor { r ->
    Thread(r, "PTT-TonePlayer").apply { isDaemon = true }
  }

  @Volatile private var released = false

  private val txStartPcm: ShortArray by lazy { buildTxStartChirp() }
  private val txStopPcm: ShortArray by lazy { buildRogerBeepWithSquelch() }
  private val rxStartPcm: ShortArray by lazy { buildRxOpenChirp() }
  private val disconnectPcm: ShortArray by lazy { buildDisconnectAlarm() }
  private val confirmPcm: ShortArray by lazy { buildConfirmChime() }

  fun playTxStart() {
    playPcm(txStartPcm)
  }

  fun playTxStop() {
    playPcm(txStopPcm)
  }

  fun playRxStart() {
    playPcm(rxStartPcm)
  }

  fun playDisconnectError() {
    playPcm(disconnectPcm)
  }

  fun playConfirm() {
    playPcm(confirmPcm)
  }

  private fun playPcm(samples: ShortArray) {
    if (released || samples.isEmpty()) return
    try {
      executor.execute {
        if (released) return@execute
        var track: AudioTrack? = null
        try {
          val byteSize = samples.size * 2
          val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

          val format = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

          track = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(format)
            .setBufferSizeInBytes(byteSize)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

          if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            return@execute
          }

          track.write(samples, 0, samples.size)
          track.play()

          val durationMs = (samples.size * 1000L / SAMPLE_RATE) + 45L
          Thread.sleep(durationMs)
        } catch (e: Exception) {
          Log.w(TAG, "Tone playback failed", e)
        } finally {
          try {
            track?.stop()
          } catch (_: Exception) {
          }
          try {
            track?.release()
          } catch (_: Exception) {
          }
        }
      }
    } catch (_: Exception) {
    }
  }

  // Iconic rapid ascending tactical handheld PTT chirp ("permit-to-talk")
  private fun buildTxStartChirp(): ShortArray {
    val parts = listOf(
      toneSegment(freqHz = 980.0, durationMs = 26, gain = 0.50),
      silenceSegment(8),
      toneSegment(freqHz = 1480.0, durationMs = 26, gain = 0.56),
      silenceSegment(8),
      toneSegment(freqHz = 1975.0, durationMs = 36, gain = 0.62),
      squelchSegment(durationMs = 24, gain = 0.14),
    )
    return concat(parts)
  }

  // Classic dual-tone walkie-talkie Roger Beep + soft radio squelch tail
  private fun buildRogerBeepWithSquelch(): ShortArray {
    val parts = listOf(
      squelchSegment(durationMs = 18, gain = 0.12),
      toneSegment(freqHz = 1520.0, durationMs = 46, gain = 0.52),
      silenceSegment(16),
      toneSegment(freqHz = 1040.0, durationMs = 82, gain = 0.50),
      squelchSegment(durationMs = 95, gain = 0.18, decay = true),
    )
    return concat(parts)
  }

  // Subtle carrier-open radio chirp so everyone immediately knows someone started talking
  private fun buildRxOpenChirp(): ShortArray {
    val parts = listOf(
      squelchSegment(durationMs = 22, gain = 0.14),
      toneSegment(freqHz = 1160.0, durationMs = 32, gain = 0.36),
    )
    return concat(parts)
  }

  // Unmistakable descending triple tactical disconnect / kicked alert
  private fun buildDisconnectAlarm(): ShortArray {
    val parts = listOf(
      toneSegment(freqHz = 880.0, durationMs = 105, gain = 0.58),
      silenceSegment(35),
      toneSegment(freqHz = 659.0, durationMs = 105, gain = 0.58),
      silenceSegment(35),
      toneSegment(freqHz = 466.0, durationMs = 175, gain = 0.60),
    )
    return concat(parts)
  }

  // Crisp ascending confirmation chime for admin passcode save
  private fun buildConfirmChime(): ShortArray {
    val parts = listOf(
      toneSegment(freqHz = 1046.5, durationMs = 55, gain = 0.45),
      silenceSegment(22),
      toneSegment(freqHz = 1396.9, durationMs = 85, gain = 0.48),
    )
    return concat(parts)
  }

  private fun toneSegment(freqHz: Double, durationMs: Int, gain: Double): ShortArray {
    val count = SAMPLE_RATE * durationMs / 1000
    val out = ShortArray(count)
    val fadeSamples = (SAMPLE_RATE * 0.004).toInt().coerceAtLeast(1) // 4ms click-free fade

    for (i in 0 until count) {
      val t = i.toDouble() / SAMPLE_RATE
      val fundamental = sin(2.0 * PI * freqHz * t)
      // Touch of 2nd harmonic for crisp radio speaker presence
      val harmonic = 0.16 * sin(2.0 * PI * freqHz * 2.0 * t)
      val env = when {
        i < fadeSamples -> i.toDouble() / fadeSamples
        i > count - fadeSamples -> (count - i).toDouble() / fadeSamples
        else -> 1.0
      }
      val v = (fundamental + harmonic) * gain * env * 32767.0
      out[i] = v.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
    }
    return out
  }

  private fun squelchSegment(durationMs: Int, gain: Double, decay: Boolean = false): ShortArray {
    val count = SAMPLE_RATE * durationMs / 1000
    val out = ShortArray(count)
    val rng = Random(42)
    var prev = 0.0
    for (i in 0 until count) {
      val raw = rng.nextDouble(-1.0, 1.0)
      // Simple band-limiting filter so static sounds like authentic VHF squelch, not harsh hiss
      val filtered = (raw * 0.42) + (prev * 0.58)
      prev = filtered
      val progress = i.toDouble() / count.coerceAtLeast(1)
      val env = if (decay) exp(-3.5 * progress) else (1.0 - progress * 0.35)
      val v = filtered * gain * env * 32767.0
      out[i] = v.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
    }
    return out
  }

  private fun silenceSegment(durationMs: Int): ShortArray {
    return ShortArray(SAMPLE_RATE * durationMs / 1000)
  }

  private fun concat(parts: List<ShortArray>): ShortArray {
    val total = parts.sumOf { it.size }
    val out = ShortArray(total)
    var offset = 0
    for (p in parts) {
      System.arraycopy(p, 0, out, offset, p.size)
      offset += p.size
    }
    return out
  }

  fun release() {
    released = true
    executor.shutdownNow()
  }

  companion object {
    private const val TAG = "TacticalTonePlayer"
    private const val SAMPLE_RATE = 16000
  }
}
