package com.example.audio

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Plays crisp tactical audio feedback cues via [ToneGenerator] for PTT start,
 * PTT release (roger beep), and disconnect/error alerts.
 */
class TacticalTonePlayer {
  private val lock = Any()
  private val mainHandler = Handler(Looper.getMainLooper())
  private var toneGenerator: ToneGenerator? = null

  private fun ensureGenerator(): ToneGenerator? {
    synchronized(lock) {
      if (toneGenerator == null) {
        toneGenerator = try {
          ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85)
        } catch (e: RuntimeException) {
          Log.w(TAG, "Unable to initialize ToneGenerator", e)
          null
        }
      }
      return toneGenerator
    }
  }

  fun playTxStart() {
    playTone(ToneGenerator.TONE_PROP_BEEP, 85)
  }

  fun playTxStop() {
    val gen = ensureGenerator() ?: return
    try {
      gen.startTone(ToneGenerator.TONE_PROP_ACK, 90)
      mainHandler.postDelayed({
        synchronized(lock) {
          try {
            toneGenerator?.startTone(ToneGenerator.TONE_SUP_PIP, 60)
          } catch (_: RuntimeException) {
          }
        }
      }, 100L)
    } catch (e: RuntimeException) {
      Log.w(TAG, "Failed to play TX stop tone", e)
    }
  }

  fun playDisconnectError() {
    val gen = ensureGenerator() ?: return
    try {
      gen.startTone(ToneGenerator.TONE_PROP_NACK, 180)
      mainHandler.postDelayed({
        synchronized(lock) {
          try {
            toneGenerator?.startTone(ToneGenerator.TONE_PROP_NACK, 200)
          } catch (_: RuntimeException) {
          }
        }
      }, 240L)
    } catch (e: RuntimeException) {
      Log.w(TAG, "Failed to play disconnect alarm", e)
    }
  }

  private fun playTone(toneType: Int, durationMs: Int) {
    val gen = ensureGenerator() ?: return
    try {
      gen.startTone(toneType, durationMs)
    } catch (e: RuntimeException) {
      Log.w(TAG, "Failed to play tone $toneType", e)
    }
  }

  fun release() {
    mainHandler.removeCallbacksAndMessages(null)
    synchronized(lock) {
      try {
        toneGenerator?.release()
      } catch (_: RuntimeException) {
      } finally {
        toneGenerator = null
      }
    }
  }

  companion object {
    private const val TAG = "TacticalTonePlayer"
  }
}
