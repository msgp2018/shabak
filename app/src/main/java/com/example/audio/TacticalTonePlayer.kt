package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.ToneGenerator
import android.os.Build
import android.os.Process
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Deterministic, ultra-loud walkie-talkie sound & haptic engine.
 *
 * Uses direct in-memory 44.1 kHz PCM16 [AudioTrack.MODE_STREAM] (zero SoundPool, zero disk I/O,
 * zero MODE_STATIC truncation bugs) so every chirp, Roger Beep, and alarm rings out clearly on
 * every Android device.
 */
class TacticalTonePlayer(context: Context) {
  private val appContext = context.applicationContext
  private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

  private val executor = Executors.newSingleThreadExecutor { r ->
    Thread(r, "PTT-TonePlayer").apply {
      isDaemon = true
      priority = Thread.MAX_PRIORITY
    }
  }

  private val playSeq = AtomicInteger(0)
  @Volatile private var released = false
  @Volatile private var alarmMuted = false

  // Pre-rendered in memory for instant zero-lag playback
  private val txStartPcm = buildTxStartChirp()
  private val txStopPcm = buildRogerBeep()
  private val rxStartPcm = buildRxIncomingChime()
  private val errorAlarmPcm = buildDisconnectAlarm()
  private val busyAlarmPcm = buildChannelBusyTone()
  private val confirmPcm = buildConfirmChime()
  private val incomingCallRingPcm = buildIncomingCallRingtone()
  @Volatile private var callAlertActive = false
  @Volatile private var callRingtoneAllowed = false
  private var callRingThread: Thread? = null

  private val vibrator: Vibrator? = run {
    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        appContext.getSystemService(VibratorManager::class.java)?.defaultVibrator
      } else {
        @Suppress("DEPRECATION")
        appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
      }
    } catch (e: Exception) {
      Log.w(TAG, "Vibrator service unavailable", e)
      null
    }
  }

  fun setAlarmMuted(muted: Boolean) {
    alarmMuted = muted
    if (muted) {
      playSeq.incrementAndGet()
    }
  }

  fun playTxStart() {
    enqueueCue(txStartPcm, isAlarm = false, fallbackTone = ToneGenerator.TONE_PROP_BEEP, fallbackMs = 110)
  }

  fun playTxStop() {
    enqueueCue(txStopPcm, isAlarm = false, fallbackTone = ToneGenerator.TONE_PROP_ACK, fallbackMs = 140)
  }

  fun playRxStart() {
    enqueueCue(rxStartPcm, isAlarm = false, fallbackTone = ToneGenerator.TONE_SUP_PIP, fallbackMs = 95)
  }

  fun playDisconnectError() {
    enqueueCue(errorAlarmPcm, isAlarm = true, fallbackTone = ToneGenerator.TONE_PROP_NACK, fallbackMs = 300)
  }

  fun playChannelBusy() {
    enqueueCue(busyAlarmPcm, isAlarm = false, fallbackTone = ToneGenerator.TONE_SUP_BUSY, fallbackMs = 260)
  }

  fun playConfirm() {
    enqueueCue(confirmPcm, isAlarm = false, fallbackTone = ToneGenerator.TONE_PROP_ACK, fallbackMs = 110)
  }

  fun startIncomingCallAlert(vibrate: Boolean, playRingtone: Boolean) {
    stopIncomingCallAlert()
    if (released) return
    callAlertActive = true
    callRingtoneAllowed = playRingtone && !alarmMuted

    if (vibrate) {
      startRepeatingCallVibration()
    }

    if (callRingtoneAllowed) {
      val ringThread = Thread({
        while (callAlertActive && callRingtoneAllowed && !released) {
          val seq = playSeq.incrementAndGet()
          try {
            playPcmBlocking(incomingCallRingPcm, isAlarm = false, seq = seq)
          } catch (_: Exception) {
          }
          var waited = 0L
          while (waited < 1_450L && callAlertActive && callRingtoneAllowed && !released) {
            try {
              Thread.sleep(80L)
            } catch (_: InterruptedException) {
              return@Thread
            }
            waited += 80L
          }
        }
      }, "PTT-CallRing").apply {
        isDaemon = true
        start()
      }
      callRingThread = ringThread
    }
  }

  fun silenceIncomingCallRingtone() {
    callRingtoneAllowed = false
    playSeq.incrementAndGet()
    try {
      callRingThread?.interrupt()
    } catch (_: Exception) {
    }
    callRingThread = null
  }

  fun stopIncomingCallAlert() {
    callAlertActive = false
    callRingtoneAllowed = false
    try {
      callRingThread?.interrupt()
    } catch (_: Exception) {
    }
    callRingThread = null
    try {
      vibrator?.cancel()
    } catch (_: Exception) {
    }
  }

  private fun startRepeatingCallVibration() {
    val v = vibrator ?: return
    if (released || !v.hasVibrator()) return
    val timings = longArrayOf(0L, 650L, 420L, 650L, 1200L)
    val amplitudes = intArrayOf(0, 255, 0, 255, 0)
    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val effect = if (v.hasAmplitudeControl()) {
          VibrationEffect.createWaveform(timings, amplitudes, 0)
        } else {
          VibrationEffect.createWaveform(timings, 0)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
          v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_RINGTONE))
        } else {
          val attrs = AudioAttributes.Builder()
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
            .build()
          @Suppress("DEPRECATION")
          v.vibrate(effect, attrs)
        }
      } else {
        @Suppress("DEPRECATION")
        v.vibrate(timings, 0)
      }
    } catch (e: Exception) {
      Log.w(TAG, "Repeating call vibration failed", e)
    }
  }

  private fun enqueueCue(
    samples: ShortArray,
    isAlarm: Boolean,
    fallbackTone: Int,
    fallbackMs: Int,
  ) {
    if (released || alarmMuted) return
    val seq = playSeq.incrementAndGet()
    try {
      executor.execute {
        if (released || seq != playSeq.get()) return@execute
        val played = playPcmBlocking(samples, isAlarm, seq)
        if (!played && !released && seq == playSeq.get()) {
          playFallback(fallbackTone, fallbackMs)
        }
      }
    } catch (_: Exception) {
    }
  }

  private fun playPcmBlocking(samples: ShortArray, isAlarm: Boolean, seq: Int): Boolean {
    val pcmBytes = samples.size * 2
    val minBuf = AudioTrack.getMinBufferSize(
      SAMPLE_RATE,
      AudioFormat.CHANNEL_OUT_MONO,
      AudioFormat.ENCODING_PCM_16BIT,
    ).coerceAtLeast(2048)

    // Use STREAM_MEDIA by default so cues share the radio volume slider.
    // If media volume is 0 and this is a disconnect alarm, escalate to USAGE_ALARM so it's audible.
    val musicVol = try {
      audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
    } catch (_: Exception) {
      1
    }
    val usage = if (isAlarm && musicVol == 0) {
      AudioAttributes.USAGE_ALARM
    } else {
      AudioAttributes.USAGE_MEDIA
    }

    val attrs = AudioAttributes.Builder()
      .setUsage(usage)
      .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
      .build()

    val format = AudioFormat.Builder()
      .setSampleRate(SAMPLE_RATE)
      .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
      .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
      .build()

    val bufferSize = maxOf(minBuf, pcmBytes)
    val track = try {
      AudioTrack.Builder()
        .setAudioAttributes(attrs)
        .setAudioFormat(format)
        .setBufferSizeInBytes(bufferSize)
        .setTransferMode(AudioTrack.MODE_STREAM)
        .build()
    } catch (e: Exception) {
      Log.w(TAG, "AudioTrack init failed for tone", e)
      return false
    }

    if (track.state != AudioTrack.STATE_INITIALIZED) {
      try {
        track.release()
      } catch (_: Exception) {
      }
      return false
    }

    return try {
      try {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
      } catch (_: Exception) {
      }
      track.setVolume(1.0f)
      track.play()

      var offset = 0
      val chunkSize = 2048
      while (offset < samples.size && !released && seq == playSeq.get()) {
        val count = minOf(chunkSize, samples.size - offset)
        val written = track.write(samples, offset, count, AudioTrack.WRITE_BLOCKING)
        if (written <= 0) break
        offset += written
      }

      // Wait until the hardware DAC actually finishes playing the full cue (or is superseded)
      val durationMs = (samples.size * 1000L) / SAMPLE_RATE
      val deadlineMs = System.currentTimeMillis() + durationMs + 150L
      while (!released && seq == playSeq.get() && System.currentTimeMillis() < deadlineMs) {
        val playedFrames = try {
          track.playbackHeadPosition
        } catch (_: IllegalStateException) {
          break
        }
        if (playedFrames >= samples.size) break
        try {
          Thread.sleep(20L)
        } catch (_: InterruptedException) {
          break
        }
      }
      true
    } catch (e: Exception) {
      Log.w(TAG, "Tone playback error", e)
      false
    } finally {
      try {
        track.stop()
      } catch (_: IllegalStateException) {
      }
      try {
        track.release()
      } catch (_: Exception) {
      }
    }
  }

  private fun playFallback(toneType: Int, durationMs: Int) {
    var tg: ToneGenerator? = null
    try {
      tg = ToneGenerator(AudioManager.STREAM_MUSIC, 100)
      tg.startTone(toneType, durationMs)
      Thread.sleep((durationMs + 40).toLong())
    } catch (e: Exception) {
      Log.w(TAG, "Fallback ToneGenerator failed", e)
    } finally {
      try {
        tg?.release()
      } catch (_: Exception) {
      }
    }
  }

  fun vibrateTxStart() {
    vibrateOneShot(durationMs = 55L, amplitude = 220, isIncoming = false)
  }

  fun vibrateTxStop() {
    vibrateOneShot(durationMs = 30L, amplitude = 140, isIncoming = false)
  }

  fun vibrateRxStart() {
    val timings = longArrayOf(0L, 45L, 50L, 75L)
    val amplitudes = intArrayOf(0, 185, 0, 235)
    vibrateWaveform(timings = timings, amplitudes = amplitudes)
  }

  fun vibrateBusy() {
    val timings = longArrayOf(0L, 70L, 60L, 70L)
    val amplitudes = intArrayOf(0, 210, 0, 210)
    vibrateWaveform(timings = timings, amplitudes = amplitudes)
  }

  private fun vibrateOneShot(durationMs: Long, amplitude: Int, isIncoming: Boolean) {
    val v = vibrator ?: return
    if (released || !v.hasVibrator()) return
    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val amp = if (v.hasAmplitudeControl()) amplitude else VibrationEffect.DEFAULT_AMPLITUDE
        val effect = VibrationEffect.createOneShot(durationMs, amp)
        dispatchVibration(v, effect, isIncoming)
      } else {
        @Suppress("DEPRECATION")
        v.vibrate(durationMs)
      }
    } catch (e: Exception) {
      Log.w(TAG, "One-shot vibration failed", e)
    }
  }

  private fun vibrateWaveform(timings: LongArray, amplitudes: IntArray) {
    val v = vibrator ?: return
    if (released || !v.hasVibrator()) return
    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val effect = if (v.hasAmplitudeControl()) {
          VibrationEffect.createWaveform(timings, amplitudes, -1)
        } else {
          VibrationEffect.createWaveform(timings, -1)
        }
        dispatchVibration(v, effect, isIncoming = true)
      } else {
        @Suppress("DEPRECATION")
        v.vibrate(timings, -1)
      }
    } catch (e: Exception) {
      Log.w(TAG, "Waveform vibration failed", e)
    }
  }

  private fun dispatchVibration(v: Vibrator, effect: VibrationEffect, isIncoming: Boolean) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val usage = if (isIncoming) {
        VibrationAttributes.USAGE_COMMUNICATION_REQUEST
      } else {
        VibrationAttributes.USAGE_TOUCH
      }
      v.vibrate(effect, VibrationAttributes.createForUsage(usage))
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val usage = if (isIncoming) {
        AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT
      } else {
        AudioAttributes.USAGE_ASSISTANCE_SONIFICATION
      }
      val attrs = AudioAttributes.Builder()
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .setUsage(usage)
        .build()
      @Suppress("DEPRECATION")
      v.vibrate(effect, attrs)
    }
  }

  // Polished classic ascending triple tactical PTT chirp (crisp, melodic, unmistakable)
  private fun buildTxStartChirp(): ShortArray {
    return concat(
      listOf(
        toneSegment(freqHz = 1318.5, durationMs = 40, gain = 0.88),
        silenceSegment(14),
        toneSegment(freqHz = 1760.0, durationMs = 40, gain = 0.92),
        silenceSegment(14),
        toneSegment(freqHz = 2093.0, durationMs = 68, gain = 0.94, bellDecay = true),
        silenceSegment(55),
      )
    )
  }

  // Iconic melodic two-tone walkie-talkie Roger Beep + silky short squelch tail
  private fun buildRogerBeep(): ShortArray {
    return concat(
      listOf(
        toneSegment(freqHz = 1760.0, durationMs = 62, gain = 0.92),
        silenceSegment(18),
        toneSegment(freqHz = 1318.5, durationMs = 110, gain = 0.90, bellDecay = true),
        squelchSegment(durationMs = 58, gain = 0.22, decay = true),
        silenceSegment(55),
      )
    )
  }

  // Pretty crystal double-pip alert whenever another person starts transmitting
  private fun buildRxIncomingChime(): ShortArray {
    return concat(
      listOf(
        toneSegment(freqHz = 1174.7, durationMs = 52, gain = 0.88),
        silenceSegment(20),
        toneSegment(freqHz = 1568.0, durationMs = 82, gain = 0.92, bellDecay = true),
        silenceSegment(45),
      )
    )
  }

  // Distinct melodic triple descending tactical disconnect / error alarm
  private fun buildDisconnectAlarm(): ShortArray {
    return concat(
      listOf(
        toneSegment(freqHz = 987.8, durationMs = 120, gain = 0.94),
        silenceSegment(36),
        toneSegment(freqHz = 659.3, durationMs = 120, gain = 0.94),
        silenceSegment(36),
        toneSegment(freqHz = 493.9, durationMs = 210, gain = 0.94, bellDecay = true),
        silenceSegment(70),
      )
    )
  }

  // Distinct classic busy-line double tone (channel occupied)
  private fun buildChannelBusyTone(): ShortArray {
    return concat(
      listOf(
        toneSegment(freqHz = 480.0, durationMs = 110, gain = 0.88),
        silenceSegment(60),
        toneSegment(freqHz = 480.0, durationMs = 110, gain = 0.88, bellDecay = true),
        silenceSegment(40),
      )
    )
  }

  // Uplifting crystal double chime for connected / saved confirmation
  private fun buildConfirmChime(): ShortArray {
    return concat(
      listOf(
        toneSegment(freqHz = 1046.5, durationMs = 65, gain = 0.86),
        silenceSegment(24),
        toneSegment(freqHz = 1568.0, durationMs = 115, gain = 0.90, bellDecay = true),
        silenceSegment(55),
      )
    )
  }

  // Distinct melodic incoming direct-call ringtone
  private fun buildIncomingCallRingtone(): ShortArray {
    return concat(
      listOf(
        toneSegment(freqHz = 880.0, durationMs = 180, gain = 0.85),
        silenceSegment(40),
        toneSegment(freqHz = 1174.7, durationMs = 180, gain = 0.90),
        silenceSegment(40),
        toneSegment(freqHz = 1318.5, durationMs = 240, gain = 0.92, bellDecay = true),
        silenceSegment(120),
        toneSegment(freqHz = 1174.7, durationMs = 160, gain = 0.86),
        silenceSegment(40),
        toneSegment(freqHz = 1568.0, durationMs = 280, gain = 0.92, bellDecay = true),
      )
    )
  }

  private fun toneSegment(
    freqHz: Double,
    durationMs: Int,
    gain: Double,
    bellDecay: Boolean = false,
  ): ShortArray {
    val count = SAMPLE_RATE * durationMs / 1000
    val out = ShortArray(count)
    val attackSamples = (SAMPLE_RATE * 0.004).toInt().coerceAtLeast(1)
    val releaseSamples = (SAMPLE_RATE * 0.012).toInt().coerceAtLeast(1)

    for (i in 0 until count) {
      val t = i.toDouble() / SAMPLE_RATE
      val progress = i.toDouble() / count.coerceAtLeast(1)
      // Rich bell-like harmonic stack makes the chirp sound crisp & loud on phone speakers
      val fundamental = sin(2.0 * PI * freqHz * t)
      val h2 = 0.28 * sin(2.0 * PI * freqHz * 2.0 * t)
      val h3 = 0.12 * sin(2.0 * PI * freqHz * 3.0 * t)
      val edgeEnv = when {
        i < attackSamples -> i.toDouble() / attackSamples
        i > count - releaseSamples -> (count - i).toDouble() / releaseSamples
        else -> 1.0
      }
      val decayEnv = if (bellDecay) exp(-2.2 * progress) else 1.0
      val v = (fundamental + h2 + h3) * 0.72 * gain * edgeEnv * decayEnv * 32767.0
      out[i] = v.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
    }
    return out
  }

  private fun squelchSegment(durationMs: Int, gain: Double, decay: Boolean = false): ShortArray {
    val count = SAMPLE_RATE * durationMs / 1000
    val out = ShortArray(count)
    val rng = Random(2026)
    var prev = 0.0
    for (i in 0 until count) {
      val raw = rng.nextDouble(-1.0, 1.0)
      val filtered = (raw * 0.34) + (prev * 0.66)
      prev = filtered
      val progress = i.toDouble() / count.coerceAtLeast(1)
      val env = if (decay) exp(-3.8 * progress) else (1.0 - progress * 0.3)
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
    stopIncomingCallAlert()
    playSeq.incrementAndGet()
    executor.shutdownNow()
  }

  companion object {
    private const val TAG = "TacticalTonePlayer"
    private const val SAMPLE_RATE = 44100
  }
}
