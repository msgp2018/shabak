package com.example.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Process
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.sqrt

/**
 * Low-latency live streaming walkie-talkie voice engine:
 * - Capture: AudioRecord 16kHz mono PCM16, 40ms frames (1280 bytes, 25 pkt/s) streamed
 *   immediately while PTT is held — never records-then-sends.
 * - Playback: USAGE_MEDIA loudspeaker AudioTrack for loud, crystal-clear output on every
 *   Android device with per-sender jitter buffers, real-time multi-speaker mixing, and soft clipping.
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

  private val isRecording = AtomicBoolean(false)
  private val isPlaybackRunning = AtomicBoolean(false)
  private val isMuted = AtomicBoolean(false)

  private var recordThread: Thread? = null
  private var playbackThread: Thread? = null

  private var audioRecord: AudioRecord? = null
  private var echoCanceler: AcousticEchoCanceler? = null
  private var noiseSuppressor: NoiseSuppressor? = null
  private var gainControl: AutomaticGainControl? = null

  private var audioTrack: AudioTrack? = null

  private class SenderStream {
    val queue = ConcurrentLinkedQueue<ShortArray>()
    val queuedFrames = AtomicInteger(0)
    @Volatile var lastFrameTimeMs: Long = System.currentTimeMillis()
    @Volatile var startedPlaying: Boolean = false
    @Volatile var missedFrames: Int = 0
  }

  private val senderStreams = ConcurrentHashMap<Int, SenderStream>()

  fun setMuted(muted: Boolean) {
    isMuted.set(muted)
  }

  fun startPlayback() {
    if (isPlaybackRunning.getAndSet(true)) return

    // Ensure standard loud media routing so voice never gets stuck in quiet earpiece mode
    try {
      audioManager.mode = AudioManager.MODE_NORMAL
    } catch (_: SecurityException) {
    } catch (_: IllegalStateException) {
    }

    senderStreams.clear()

    val minBufBytes = AudioTrack.getMinBufferSize(
      SAMPLE_RATE_HZ,
      AudioFormat.CHANNEL_OUT_MONO,
      AudioFormat.ENCODING_PCM_16BIT,
    ).coerceAtLeast(FRAME_BYTES * 3)

    val bufferBytes = maxOf(minBufBytes, FRAME_BYTES * 6)

    val attrs = AudioAttributes.Builder()
      .setUsage(AudioAttributes.USAGE_MEDIA)
      .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
      .build()

    val format = AudioFormat.Builder()
      .setSampleRate(SAMPLE_RATE_HZ)
      .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
      .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
      .build()

    val trackBuilder = AudioTrack.Builder()
      .setAudioAttributes(attrs)
      .setAudioFormat(format)
      .setBufferSizeInBytes(bufferBytes)
      .setTransferMode(AudioTrack.MODE_STREAM)

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      trackBuilder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
    }

    val track = try {
      trackBuilder.build()
    } catch (e: Exception) {
      Log.e(TAG, "Failed to create AudioTrack", e)
      isPlaybackRunning.set(false)
      onAudioError("خطا در راه‌اندازی خروجی صدا")
      return
    }

    audioTrack = track

    playbackThread = Thread({
      Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
      val mixAccum = IntArray(FRAME_SAMPLES)
      val outSamples = ShortArray(FRAME_SAMPLES)
      val silenceSamples = ShortArray(FRAME_SAMPLES)
      var lastReportedSpeakers = -1
      var lastReportMs = 0L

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
              if (stream.queuedFrames.get() >= JITTER_START_FRAMES ||
                (stream.queuedFrames.get() > 0 && nowMs - stream.lastFrameTimeMs > JITTER_FORCE_PLAY_MS)
              ) {
                stream.startedPlaying = true
                stream.missedFrames = 0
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
              for (i in 0 until len) {
                mixAccum[i] += frame[i].toInt()
              }
            } else {
              // Hold burst open briefly across tiny mobile jitter gaps instead of chopping
              stream.missedFrames++
              if (stream.missedFrames > MAX_MISSED_FRAMES) {
                stream.startedPlaying = false
              }
            }
          }

          if (activeCount > 0 && !isMuted.get()) {
            var sumSq = 0.0
            val speakerScale = if (activeCount > 1) 0.72f else 1.0f
            for (i in 0 until FRAME_SAMPLES) {
              val boosted = (mixAccum[i] * RX_PREAMP_GAIN * speakerScale).toInt()
              val clamped = softClip(boosted)
              val s = clamped.toShort()
              outSamples[i] = s
              val norm = clamped / 32768.0
              sumSq += norm * norm
            }
            val rms = sqrt(sumSq / FRAME_SAMPLES).toFloat().coerceIn(0f, 1f)
            track.write(outSamples, 0, FRAME_SAMPLES, AudioTrack.WRITE_BLOCKING)

            if (activeCount != lastReportedSpeakers || nowMs - lastReportMs >= LEVEL_REPORT_MS) {
              lastReportedSpeakers = activeCount
              lastReportMs = nowMs
              onRxStateChanged(activeCount, (rms * 3.4f).coerceIn(0f, 1f))
            }
          } else if (activeCount > 0) {
            track.write(silenceSamples, 0, FRAME_SAMPLES, AudioTrack.WRITE_BLOCKING)
          } else {
            if (lastReportedSpeakers != 0) {
              lastReportedSpeakers = 0
              onRxStateChanged(0, 0f)
            }
            val elapsedMs = (System.nanoTime() - cycleStartNs) / 1_000_000L
            val sleepMs = (IDLE_POLL_MS - elapsedMs).coerceAtLeast(4L)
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
        } catch (_: IllegalStateException) {
        }
        track.release()
        if (audioTrack === track) {
          audioTrack = null
        }
        onRxStateChanged(0, 0f)
      }
    }, "PTT-AudioMixer").apply {
      isDaemon = true
      start()
    }
  }

  /**
   * Lock-free enqueue called directly from the WebSocket reader thread so incoming
   * speech never waits on Android's main UI thread.
   */
  fun enqueueIncomingAudio(senderId: Int, pcmBytes: ByteArray, offset: Int, length: Int) {
    if (!isPlaybackRunning.get() || length <= 0 || length % 2 != 0) return

    val totalSamples = length / 2
    val stream = senderStreams.getOrPut(senderId) { SenderStream() }
    stream.lastFrameTimeMs = System.currentTimeMillis()

    // Support arbitrary incoming chunk sizes cleanly by slicing into FRAME_SAMPLES
    var sampleIdx = 0
    while (sampleIdx < totalSamples) {
      val chunkSamples = minOf(FRAME_SAMPLES, totalSamples - sampleIdx)
      val samples = ShortArray(chunkSamples)
      var bytePos = offset + sampleIdx * 2
      for (i in 0 until chunkSamples) {
        val low = pcmBytes[bytePos].toInt() and 0xFF
        val high = pcmBytes[bytePos + 1].toInt()
        samples[i] = ((high shl 8) or low).toShort()
        bytePos += 2
      }
      stream.queue.add(samples)
      stream.queuedFrames.incrementAndGet()
      sampleIdx += chunkSamples
    }

    // Bound queue depth so latency stays under ~250ms even on flaky networks
    while (stream.queuedFrames.get() > MAX_QUEUE_FRAMES) {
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

    val recordBufBytes = maxOf(minBufBytes, FRAME_BYTES * 3)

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
      Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
      val frameBuf = ByteArray(FRAME_BYTES)
      var lastLevelReportMs = 0L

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
            val boosted = applyTxGainAndCopy(frameBuf)
            onAudioFrameCaptured(boosted)

            val now = System.currentTimeMillis()
            if (now - lastLevelReportMs >= LEVEL_REPORT_MS) {
              lastLevelReportMs = now
              onTxLevelChanged(computeRmsLevel(boosted))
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
        thread.join(250)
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
        thread.join(300)
      } catch (_: InterruptedException) {
      }
    }
    senderStreams.clear()
  }

  private fun applyTxGainAndCopy(src: ByteArray): ByteArray {
    val out = ByteArray(src.size)
    var i = 0
    while (i + 1 < src.size) {
      val low = src[i].toInt() and 0xFF
      val high = src[i + 1].toInt()
      val sample = ((high shl 8) or low).toShort().toInt()
      val boosted = softClip((sample * TX_PREAMP_GAIN).toInt())
      out[i] = (boosted and 0xFF).toByte()
      out[i + 1] = ((boosted shr 8) and 0xFF).toByte()
      i += 2
    }
    return out
  }

  // Smooth saturation limiter preventing harsh digital distortion on loud speech
  private fun softClip(sample: Int): Int {
    val limit = 30000
    return when {
      sample > limit -> limit + ((sample - limit) / 6).coerceAtMost(2767)
      sample < -limit -> -limit + ((sample + limit) / 6).coerceAtLeast(-2768)
      else -> sample
    }
  }

  private fun attachAudioEffects(sessionId: Int) {
    try {
      if (AcousticEchoCanceler.isAvailable()) {
        echoCanceler = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
      }
      if (NoiseSuppressor.isAvailable()) {
        noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
      }
      if (AutomaticGainControl.isAvailable()) {
        gainControl = AutomaticGainControl.create(sessionId)?.apply { enabled = true }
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
    try {
      gainControl?.release()
    } catch (_: Exception) {
    }
    echoCanceler = null
    noiseSuppressor = null
    gainControl = null
  }

  private fun computeRmsLevel(pcmBytes: ByteArray): Float {
    var sumSq = 0.0
    val sampleCount = pcmBytes.size / 2
    var i = 0
    while (i + 1 < pcmBytes.size) {
      val low = pcmBytes[i].toInt() and 0xFF
      val high = pcmBytes[i + 1].toInt()
      val sample = ((high shl 8) or low).toShort() / 32768.0
      sumSq += sample * sample
      i += 2
    }
    if (sampleCount == 0) return 0f
    return (sqrt(sumSq / sampleCount).toFloat() * 3.8f).coerceIn(0f, 1f)
  }

  companion object {
    private const val TAG = "PttAudioEngine"

    const val SAMPLE_RATE_HZ = 16000
    const val FRAME_SAMPLES = 640 // 40ms @ 16kHz -> 25 packets/s (smooth on mobile networks)
    const val FRAME_BYTES = FRAME_SAMPLES * 2 // 1280 bytes (PCM 16-bit mono)

    private const val IDLE_POLL_MS = 12L
    private const val JITTER_START_FRAMES = 2 // 80ms initial cushion
    private const val JITTER_FORCE_PLAY_MS = 90L
    private const val MAX_MISSED_FRAMES = 2 // Hold burst across small network jitter
    private const val MAX_QUEUE_FRAMES = 7 // Max ~280ms cap so voice stays live
    private const val SENDER_TIMEOUT_MS = 550L
    private const val LEVEL_REPORT_MS = 35L

    private const val TX_PREAMP_GAIN = 1.45f
    private const val RX_PREAMP_GAIN = 1.35f
  }
}
