package com.example.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.sqrt

/**
 * Ultra-low-latency, clean-voice walkie-talkie audio engine:
 * - 20ms frames (320 samples / 640 bytes @ 16kHz mono PCM16) for snappy real-time TX/RX.
 * - Clean voice DSP chain on capture: high-pass (~160Hz) removes rumble/DC hum,
 *   gentle low-pass (~3.8kHz) removes high-frequency hiss, and smooth noise gate
 *   silences idle background static so channels stay crisp and noise-free.
 * - Unity gain (no AGC/double-preamp clipping) with soft multi-speaker limiting only
 *   when multiple peers talk simultaneously.
 * - Single-frame jitter start (20ms) and tight queue cap (100ms) for minimum delay.
 */
class PttAudioEngine(
  context: Context,
  private val onAudioFrameCaptured: (ByteArray) -> Unit,
  private val onTxLevelChanged: (Float) -> Unit,
  private val onRxStateChanged: (activeSpeakers: Int, level: Float) -> Unit,
  private val onAudioError: (String) -> Unit,
) {
  private val audioManager =
    context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
  private val powerManager =
    context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
  private var proximityWakeLock: PowerManager.WakeLock? = null

  private val isRecording = AtomicBoolean(false)
  private val isPlaybackRunning = AtomicBoolean(false)
  private val isMuted = AtomicBoolean(false)

  private var recordThread: Thread? = null
  private var playbackThread: Thread? = null

  private var audioRecord: AudioRecord? = null
  private var echoCanceler: AcousticEchoCanceler? = null
  private var noiseSuppressor: NoiseSuppressor? = null

  private var audioTrack: AudioTrack? = null

  private class SenderStream {
    val queue = ConcurrentLinkedQueue<ShortArray>()
    val queuedFrames = AtomicInteger(0)
    @Volatile var lastFrameTimeMs: Long = System.currentTimeMillis()
    @Volatile var startedPlaying: Boolean = false
    @Volatile var missedFrames: Int = 0
    var needsFadeIn: Boolean = true
  }

  private val senderStreams = ConcurrentHashMap<Int, SenderStream>()
  private val audioCipher = E2eAudioCipher()
  @Volatile private var highLatencyMode: Boolean = false
  @Volatile private var isCallAudioMode: Boolean = false
  @Volatile private var callSpeakerEnabled: Boolean = false

  fun setEncryptionKey(passcode: String?) {
    audioCipher.setRoomPasscode(passcode)
  }

  fun setHighLatencyMode(enabled: Boolean) {
    highLatencyMode = enabled
  }

  fun setMuted(muted: Boolean) {
    isMuted.set(muted)
  }

  /**
   * Switches between normal media radio playback and real phone-call voice routing
   * (MODE_IN_COMMUNICATION + earpiece default + OS acoustic echo cancellation).
   */
  fun setCallAudioMode(active: Boolean, speakerphone: Boolean = false) {
    val changedMode = isCallAudioMode != active
    isCallAudioMode = active
    callSpeakerEnabled = if (active) speakerphone else false

    if (active) {
      applyCallAudioRouting(speakerphone)
    } else {
      restoreNormalAudioRouting()
    }

    if (changedMode && isPlaybackRunning.get()) {
      restartPlaybackForRouteChange()
    }
  }

  fun setCallSpeakerphone(speakerphone: Boolean) {
    callSpeakerEnabled = speakerphone
    if (isCallAudioMode) {
      applyCallAudioRouting(speakerphone)
    }
  }

  private fun applyCallAudioRouting(speakerphone: Boolean) {
    try {
      audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
    } catch (e: Exception) {
      Log.w(TAG, "Unable to enter MODE_IN_COMMUNICATION", e)
    }

    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val targetType = if (speakerphone) {
          AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        } else {
          AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
        }
        val device = audioManager.availableCommunicationDevices.firstOrNull { it.type == targetType }
        if (device != null) {
          audioManager.setCommunicationDevice(device)
        } else {
          @Suppress("DEPRECATION")
          audioManager.isSpeakerphoneOn = speakerphone
        }
      } else {
        @Suppress("DEPRECATION")
        audioManager.isSpeakerphoneOn = speakerphone
      }
    } catch (e: Exception) {
      Log.w(TAG, "Unable to switch call output route", e)
    }

    if (speakerphone) {
      releaseProximityWakeLock()
    } else {
      acquireProximityWakeLock()
    }
  }

  private fun restoreNormalAudioRouting() {
    releaseProximityWakeLock()
    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        audioManager.clearCommunicationDevice()
      }
      @Suppress("DEPRECATION")
      audioManager.isSpeakerphoneOn = false
    } catch (e: Exception) {
      Log.w(TAG, "Unable to clear communication device", e)
    }
    try {
      audioManager.mode = AudioManager.MODE_NORMAL
    } catch (e: Exception) {
      Log.w(TAG, "Unable to restore MODE_NORMAL", e)
    }
  }

  private fun acquireProximityWakeLock() {
    try {
      val pm = powerManager ?: return
      if (!pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) return
      val existing = proximityWakeLock
      if (existing != null && existing.isHeld) return
      val wl = existing ?: pm.newWakeLock(
        PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,
        "daftarche:call_proximity",
      ).apply {
        setReferenceCounted(false)
      }
      proximityWakeLock = wl
      wl.acquire(2 * 60 * 60 * 1000L)
    } catch (e: Exception) {
      Log.w(TAG, "Proximity wake lock unavailable", e)
    }
  }

  private fun releaseProximityWakeLock() {
    try {
      proximityWakeLock?.let { wl ->
        if (wl.isHeld) {
          wl.release()
        }
      }
    } catch (_: Exception) {
    }
  }

  private fun restartPlaybackForRouteChange() {
    isPlaybackRunning.set(false)
    val thread = playbackThread
    playbackThread = null
    if (thread != null && thread != Thread.currentThread()) {
      thread.interrupt()
      try {
        thread.join(250)
      } catch (_: InterruptedException) {
      }
    }
    startPlayback()
  }

  fun startPlayback() {
    if (isPlaybackRunning.getAndSet(true)) return

    try {
      audioManager.mode = if (isCallAudioMode) {
        AudioManager.MODE_IN_COMMUNICATION
      } else {
        AudioManager.MODE_NORMAL
      }
    } catch (_: Exception) {
    }

    senderStreams.clear()

    val minBufBytes = AudioTrack.getMinBufferSize(
      SAMPLE_RATE_HZ,
      AudioFormat.CHANNEL_OUT_MONO,
      AudioFormat.ENCODING_PCM_16BIT,
    ).coerceAtLeast(FRAME_BYTES * 2)

    // Ultra-tight streaming buffer (~40ms) for lowest mouth-to-ear latency
    val bufferBytes = maxOf(minBufBytes, FRAME_BYTES * 2)

    val attrs = AudioAttributes.Builder()
      .setUsage(
        if (isCallAudioMode) {
          AudioAttributes.USAGE_VOICE_COMMUNICATION
        } else {
          AudioAttributes.USAGE_MEDIA
        }
      )
      .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
      .build()

    val format = AudioFormat.Builder()
      .setSampleRate(SAMPLE_RATE_HZ)
      .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
      .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
      .build()

    val track = try {
      AudioTrack.Builder()
        .setAudioAttributes(attrs)
        .setAudioFormat(format)
        .setBufferSizeInBytes(bufferBytes)
        .setTransferMode(AudioTrack.MODE_STREAM)
        .build()
    } catch (e: Exception) {
      Log.e(TAG, "Failed to create AudioTrack", e)
      isPlaybackRunning.set(false)
      onAudioError("خطا در راه‌اندازی خروجی صدا")
      return
    }

    if (track.state != AudioTrack.STATE_INITIALIZED) {
      try {
        track.release()
      } catch (_: Exception) {
      }
      isPlaybackRunning.set(false)
      onAudioError("خروجی صدا آماده نیست")
      return
    }

    audioTrack = track

    playbackThread = Thread({
      try {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
      } catch (_: Exception) {
        try {
          Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        } catch (_: Exception) {
        }
      }
      val mixAccum = IntArray(FRAME_SAMPLES)
      val outSamples = ShortArray(FRAME_SAMPLES)
      val silenceSamples = ShortArray(FRAME_SAMPLES)
      var lastReportedSpeakers = -1
      var lastReportMs = 0L
      var prevOutSample = 0

      try {
        track.play()
        while (isPlaybackRunning.get()) {
          val cycleStartNs = System.nanoTime()
          val nowMs = System.currentTimeMillis()
          var activeCount = 0

          mixAccum.fill(0)

          val iterator = senderStreams.entries.iterator()
          while (iterator.hasNext()) {
            val (_, stream) = iterator.next()

            if (nowMs - stream.lastFrameTimeMs > SENDER_TIMEOUT_MS && stream.queue.isEmpty()) {
              iterator.remove()
              continue
            }

            if (!stream.startedPlaying) {
              val startThreshold = if (highLatencyMode) HIGH_LATENCY_START_FRAMES else JITTER_START_FRAMES
              val forceDelay = if (highLatencyMode) HIGH_LATENCY_FORCE_PLAY_MS else JITTER_FORCE_PLAY_MS
              if (stream.queuedFrames.get() >= startThreshold ||
                (stream.queuedFrames.get() > 0 && nowMs - stream.lastFrameTimeMs > forceDelay)
              ) {
                stream.startedPlaying = true
                stream.missedFrames = 0
                stream.needsFadeIn = true
              } else {
                continue
              }
            }

            val frame = stream.queue.poll()
            if (frame != null) {
              stream.queuedFrames.decrementAndGet()
              stream.missedFrames = 0
              activeCount++
              val len = minOf(frame.size, FRAME_SAMPLES)
              if (stream.needsFadeIn) {
                stream.needsFadeIn = false
                val fadeLen = minOf(FADE_SAMPLES, len)
                for (i in 0 until len) {
                  val gain = if (i < fadeLen) i.toFloat() / fadeLen else 1f
                  mixAccum[i] += (frame[i] * gain).toInt()
                }
              } else {
                for (i in 0 until len) {
                  mixAccum[i] += frame[i].toInt()
                }
              }
            } else {
              stream.missedFrames++
              if (stream.missedFrames > MAX_MISSED_FRAMES) {
                stream.startedPlaying = false
                stream.needsFadeIn = true
              }
            }
          }

          if (activeCount > 0 && !isMuted.get()) {
            var sumSq = 0.0
            val multiScale = if (activeCount > 1) (1f / sqrt(activeCount.toFloat())) else 1f
            for (i in 0 until FRAME_SAMPLES) {
              val scaled = (mixAccum[i] * multiScale).toInt()
              // Smooth single-pole output filter eliminates sharp digital quantization hiss
              val smoothed = ((scaled * 3) + prevOutSample) / 4
              prevOutSample = smoothed
              val clamped = softClip(smoothed)
              outSamples[i] = clamped.toShort()
              val norm = clamped / 32768.0
              sumSq += norm * norm
            }
            val rms = sqrt(sumSq / FRAME_SAMPLES).toFloat().coerceIn(0f, 1f)
            val written = track.write(outSamples, 0, FRAME_SAMPLES, AudioTrack.WRITE_BLOCKING)
            if (written < 0) {
              Log.w(TAG, "AudioTrack write error: $written")
              break
            }

            if (activeCount != lastReportedSpeakers || nowMs - lastReportMs >= LEVEL_REPORT_MS) {
              lastReportedSpeakers = activeCount
              lastReportMs = nowMs
              onRxStateChanged(activeCount, (rms * 3.5f).coerceIn(0f, 1f))
            }
          } else if (activeCount > 0) {
            prevOutSample = 0
            val written = track.write(silenceSamples, 0, FRAME_SAMPLES, AudioTrack.WRITE_BLOCKING)
            if (written < 0) {
              Log.w(TAG, "AudioTrack silence write error: $written")
              break
            }
          } else {
            prevOutSample = 0
            if (lastReportedSpeakers != 0) {
              lastReportedSpeakers = 0
              onRxStateChanged(0, 0f)
            }
            val elapsedMs = (System.nanoTime() - cycleStartNs) / 1_000_000L
            val sleepMs = (IDLE_POLL_MS - elapsedMs).coerceAtLeast(3L)
            try {
              Thread.sleep(sleepMs)
            } catch (_: InterruptedException) {
              break
            }
          }
        }
      } catch (e: Exception) {
        Log.w(TAG, "Playback loop ended with error", e)
      } finally {
        try {
          track.stop()
        } catch (_: Exception) {
        }
        try {
          track.release()
        } catch (_: Exception) {
        }
        if (audioTrack === track) {
          audioTrack = null
        }
        isPlaybackRunning.set(false)
        onRxStateChanged(0, 0f)
      }
    }, "PTT-AudioMixer").apply {
      isDaemon = true
      start()
    }
  }

  /**
   * Lock-free enqueue called directly from the WebSocket reader thread for minimum latency.
   */
  fun enqueueIncomingAudio(senderId: Int, pcmBytes: ByteArray, offset: Int, length: Int) {
    if (!isPlaybackRunning.get() || length <= 0 || length % 2 != 0) return

    val stream = senderStreams.getOrPut(senderId) { SenderStream() }
    stream.lastFrameTimeMs = System.currentTimeMillis()

    val payloadBytes: ByteArray
    val payloadOffset: Int
    val payloadLength: Int
    if (E2eAudioCipher.isEncryptedFrame(pcmBytes, offset, length)) {
      val decrypted = audioCipher.decrypt(pcmBytes, offset, length) ?: return
      payloadBytes = decrypted
      payloadOffset = 0
      payloadLength = decrypted.size
    } else {
      payloadBytes = pcmBytes
      payloadOffset = offset
      payloadLength = length
    }

    if (ImaAdpcmCodec.isAdpcmFrame(payloadBytes, payloadOffset, payloadLength)) {
      val decoded = ImaAdpcmCodec.decode(payloadBytes, payloadOffset, payloadLength)
      var sampleIdx = 0
      while (sampleIdx < decoded.size) {
        val chunkLen = minOf(FRAME_SAMPLES, decoded.size - sampleIdx)
        val chunk = if (sampleIdx == 0 && chunkLen == decoded.size) {
          decoded
        } else {
          decoded.copyOfRange(sampleIdx, sampleIdx + chunkLen)
        }
        stream.queue.add(chunk)
        stream.queuedFrames.incrementAndGet()
        sampleIdx += chunkLen
      }
    } else {
      val totalSamples = payloadLength / 2
      var sampleIdx = 0
      while (sampleIdx < totalSamples) {
        val chunkSamples = minOf(FRAME_SAMPLES, totalSamples - sampleIdx)
        val samples = ShortArray(chunkSamples)
        var bytePos = payloadOffset + sampleIdx * 2
        for (i in 0 until chunkSamples) {
          val low = payloadBytes[bytePos].toInt() and 0xFF
          val high = payloadBytes[bytePos + 1].toInt()
          samples[i] = ((high shl 8) or low).toShort()
          bytePos += 2
        }
        stream.queue.add(samples)
        stream.queuedFrames.incrementAndGet()
        sampleIdx += chunkSamples
      }
    }

    // Adaptive queue cap keeps speech ultra-live on fast links and unbroken on lossy mobile links
    val queueCap = if (highLatencyMode) HIGH_LATENCY_MAX_QUEUE_FRAMES else MAX_QUEUE_FRAMES
    while (stream.queuedFrames.get() > queueCap) {
      if (stream.queue.poll() != null) {
        stream.queuedFrames.decrementAndGet()
      } else {
        break
      }
    }
  }

  fun removeSender(senderId: Int) {
    senderStreams.remove(senderId)
  }

  @SuppressLint("MissingPermission")
  fun startRecording(): Boolean {
    if (isRecording.getAndSet(true)) return true

    val minBufBytes = AudioRecord.getMinBufferSize(
      SAMPLE_RATE_HZ,
      AudioFormat.CHANNEL_IN_MONO,
      AudioFormat.ENCODING_PCM_16BIT,
    )
    if (minBufBytes <= 0) {
      isRecording.set(false)
      onAudioError("خطا در تنظیم نرخ نمونه‌برداری میکروفون")
      return false
    }

    val recordBufBytes = minBufBytes

    val record = try {
      AudioRecord(
        MediaRecorder.AudioSource.VOICE_COMMUNICATION,
        SAMPLE_RATE_HZ,
        AudioFormat.CHANNEL_IN_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
        recordBufBytes,
      )
    } catch (e: Exception) {
      Log.e(TAG, "Failed to initialize AudioRecord", e)
      isRecording.set(false)
      onAudioError("خطا در دسترسی به میکروفون")
      return false
    }

    if (record.state != AudioRecord.STATE_INITIALIZED) {
      record.release()
      isRecording.set(false)
      onAudioError("میکروفون آماده نیست")
      return false
    }

    audioRecord = record
    attachAudioEffects(record.audioSessionId)

    recordThread = Thread({
      try {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
      } catch (_: Exception) {
        try {
          Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        } catch (_: Exception) {
        }
      }
      val frameBuf = ByteArray(FRAME_BYTES)
      val dspSamples = ShortArray(FRAME_SAMPLES)
      val filtered = DoubleArray(FRAME_SAMPLES)
      var lastLevelReportMs = 0L

      // Capture DSP filter state (removes DC hum, wind rumble, and high-frequency static)
      var hpPrevIn = 0.0
      var hpPrevOut = 0.0
      var lpPrev = 0.0
      var gateGain = 0.0
      var firstFrame = true

      try {
        record.startRecording()
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
          isRecording.set(false)
          onAudioError("شروع ضبط صدا ناموفق بود")
          return@Thread
        }

        while (isRecording.get()) {
          var bytesRead = 0
          while (bytesRead < FRAME_BYTES && isRecording.get()) {
            val read = record.read(frameBuf, bytesRead, FRAME_BYTES - bytesRead)
            if (read > 0) {
              bytesRead += read
            } else if (read == AudioRecord.ERROR_INVALID_OPERATION || read == AudioRecord.ERROR_BAD_VALUE) {
              isRecording.set(false)
              break
            } else {
              break
            }
          }

          if (bytesRead == FRAME_BYTES && isRecording.get()) {
            // Pass 1: compute filtered samples & frame energy
            var sumSq = 0.0
            for (s in 0 until FRAME_SAMPLES) {
              val byteIdx = s * 2
              val low = frameBuf[byteIdx].toInt() and 0xFF
              val high = frameBuf[byteIdx + 1].toInt()
              val raw = ((high shl 8) or low).toShort().toDouble()

              // High-pass (~160Hz) removes DC offset & handling/wind rumble
              val hp = HP_ALPHA * (hpPrevOut + raw - hpPrevIn)
              hpPrevIn = raw
              hpPrevOut = hp

              // Gentle low-pass (~3.8kHz) strips high-frequency mic static hiss
              val lp = lpPrev + LP_ALPHA * (hp - lpPrev)
              lpPrev = lp

              filtered[s] = lp
              val norm = lp / 32768.0
              sumSq += norm * norm
            }

            val rms = sqrt(sumSq / FRAME_SAMPLES).toFloat()
            val targetGate = if (rms >= NOISE_GATE_THRESHOLD) 1.0 else NOISE_GATE_FLOOR
            val fadeStep = if (targetGate > gateGain) GATE_ATTACK_STEP else GATE_RELEASE_STEP

            // Pass 2: apply smooth noise gate + click-free start fade
            for (s in 0 until FRAME_SAMPLES) {
              gateGain += (targetGate - gateGain) * fadeStep
              val startFade = if (firstFrame && s < FADE_SAMPLES) s.toDouble() / FADE_SAMPLES else 1.0
              val clean = softClip((filtered[s] * gateGain * startFade).toInt())
              dspSamples[s] = clean.toShort()
            }
            firstFrame = false

            // Compress 640 bytes -> 166 bytes, then encrypt end-to-end (196 bytes even!)
            val compressed = ImaAdpcmCodec.encode(dspSamples, FRAME_SAMPLES)
            val encrypted = audioCipher.encrypt(compressed)
            onAudioFrameCaptured(encrypted)

            val now = System.currentTimeMillis()
            if (now - lastLevelReportMs >= LEVEL_REPORT_MS) {
              lastLevelReportMs = now
              val displayLevel = if (rms >= NOISE_GATE_THRESHOLD) {
                (rms * 3.8f).coerceIn(0f, 1f)
              } else {
                0f
              }
              onTxLevelChanged(displayLevel)
            }
          }
        }
      } catch (e: Exception) {
        Log.w(TAG, "Recording loop stopped with error", e)
        onAudioError("خطا در ارسال صدا")
      } finally {
        releaseAudioEffects()
        try {
          record.stop()
        } catch (_: IllegalStateException) {
        }
        record.release()
        if (audioRecord === record) {
          audioRecord = null
        }
        onTxLevelChanged(0f)
      }
    }, "PTT-AudioCapture").apply {
      isDaemon = true
      start()
    }

    return true
  }

  fun stopRecording() {
    isRecording.set(false)
    val thread = recordThread
    recordThread = null
    if (thread != null && thread != Thread.currentThread()) {
      try {
        thread.join(200)
      } catch (_: InterruptedException) {
      }
    }
    onTxLevelChanged(0f)
  }

  fun stopAll() {
    stopRecording()
    isPlaybackRunning.set(false)
    val thread = playbackThread
    playbackThread = null
    if (thread != null && thread != Thread.currentThread()) {
      thread.interrupt()
      try {
        thread.join(250)
      } catch (_: InterruptedException) {
      }
    }
    isCallAudioMode = false
    callSpeakerEnabled = false
    restoreNormalAudioRouting()
    senderStreams.clear()
  }

  private fun softClip(sample: Int): Int {
    val limit = 29000
    return when {
      sample > limit -> limit + ((sample - limit) / 6).coerceAtMost(3767)
      sample < -limit -> -limit + ((sample + limit) / 6).coerceAtLeast(-3768)
      else -> sample
    }
  }

  private fun attachAudioEffects(sessionId: Int) {
    // Enable hardware AEC & NoiseSuppressor only; intentionally skip AGC to avoid hiss amplification
    try {
      if (AcousticEchoCanceler.isAvailable()) {
        echoCanceler = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
      }
      if (NoiseSuppressor.isAvailable()) {
        noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
      }
    } catch (e: Exception) {
      Log.w(TAG, "Optional audio effects unavailable", e)
    }
  }

  private fun releaseAudioEffects() {
    try {
      echoCanceler?.release()
    } catch (_: Exception) {
    }
    try {
      noiseSuppressor?.release()
    } catch (_: Exception) {
    }
    echoCanceler = null
    noiseSuppressor = null
  }

  companion object {
    private const val TAG = "PttAudioEngine"

    const val SAMPLE_RATE_HZ = 16000
    const val FRAME_SAMPLES = 320 // 20ms @ 16kHz -> ultra-fast real-time VoIP frame
    const val FRAME_BYTES = FRAME_SAMPLES * 2 // 640 bytes (PCM 16-bit mono)

    private const val FADE_SAMPLES = 48 // 3ms click-free fade-in
    private const val IDLE_POLL_MS = 2L
    private const val JITTER_START_FRAMES = 1 // Start playing after just 1 frame (20ms!)
    private const val JITTER_FORCE_PLAY_MS = 12L
    private const val HIGH_LATENCY_START_FRAMES = 2 // Smoother start on high-jitter cellular links
    private const val HIGH_LATENCY_FORCE_PLAY_MS = 45L
    private const val MAX_MISSED_FRAMES = 3 // 60ms holdover grace
    private const val MAX_QUEUE_FRAMES = 3 // Ultra-tight 60ms queue cap for minimal delay
    private const val HIGH_LATENCY_MAX_QUEUE_FRAMES = 6 // ~120ms cushion on weak connections
    private const val SENDER_TIMEOUT_MS = 380L
    private const val LEVEL_REPORT_MS = 35L

    // Voice-band DSP filter constants (16kHz sample rate)
    private const val HP_ALPHA = 0.94 // ~160 Hz high-pass (cuts hum/rumble/DC)
    private const val LP_ALPHA = 0.62 // ~3.8 kHz low-pass (cuts high-freq static hiss)
    private const val NOISE_GATE_THRESHOLD = 0.012f
    private const val NOISE_GATE_FLOOR = 0.08
    private const val GATE_ATTACK_STEP = 0.08
    private const val GATE_RELEASE_STEP = 0.008
  }
}
