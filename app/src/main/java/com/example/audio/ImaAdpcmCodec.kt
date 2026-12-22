package com.example.audio

/**
 * Compact, zero-dependency IMA/DVI 4-bit ADPCM codec.
 *
 * Compresses a 20ms 16kHz mono PCM16 frame (320 samples / 640 bytes) down to 166 bytes (~4x smaller),
 * cutting required bandwidth from 256 kbps to ~66 kbps so live voice flies cleanly across slow,
 * high-latency, or congested mobile networks with crisp 16kHz clarity.
 *
 * Wire format:
 *   [0] = 'A' (0x41)
 *   [1] = 'D' (0x44)
 *   [2..3] = initial predictor (int16 LE)
 *   [4] = initial step index (0..88)
 *   [5] = reserved (0x00)
 *   [6..] = packed 4-bit ADPCM nibbles (low nibble = first sample, high nibble = second sample)
 */
object ImaAdpcmCodec {
  private const val MAGIC_0: Byte = 0x41 // 'A'
  private const val MAGIC_1: Byte = 0x44 // 'D'
  const val HEADER_BYTES = 6

  private val INDEX_TABLE = intArrayOf(
    -1, -1, -1, -1, 2, 4, 6, 8,
    -1, -1, -1, -1, 2, 4, 6, 8,
  )

  private val STEP_TABLE = intArrayOf(
    7, 8, 9, 10, 11, 12, 13, 14, 16, 17,
    19, 21, 23, 25, 28, 31, 34, 37, 41, 45,
    50, 55, 60, 66, 73, 80, 88, 97, 107, 118,
    130, 143, 157, 173, 190, 209, 230, 253, 279, 307,
    337, 371, 408, 449, 494, 544, 598, 658, 724, 796,
    876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066,
    2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358,
    5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899,
    15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767,
  )

  fun isAdpcmFrame(bytes: ByteArray, offset: Int, length: Int): Boolean {
    return length > HEADER_BYTES &&
      bytes[offset] == MAGIC_0 &&
      bytes[offset + 1] == MAGIC_1
  }

  /**
   * Encodes an even-length array of PCM16 mono samples into a self-contained ADPCM packet.
   */
  fun encode(samples: ShortArray, count: Int = samples.size): ByteArray {
    val pairCount = (count + 1) / 2
    val out = ByteArray(HEADER_BYTES + pairCount)

    var predictor = if (count > 0) samples[0].toInt() else 0
    var stepIndex = 0

    out[0] = MAGIC_0
    out[1] = MAGIC_1
    out[2] = (predictor and 0xFF).toByte()
    out[3] = ((predictor shr 8) and 0xFF).toByte()
    out[4] = stepIndex.toByte()
    out[5] = 0

    var outPos = HEADER_BYTES
    var i = 0
    while (i < count) {
      val step1 = STEP_TABLE[stepIndex]
      val n1 = encodeSample(samples[i].toInt(), predictor, step1)
      predictor = n1.second
      stepIndex = (stepIndex + INDEX_TABLE[n1.first]).coerceIn(0, 88)

      var nibbleHigh = 0
      if (i + 1 < count) {
        val step2 = STEP_TABLE[stepIndex]
        val n2 = encodeSample(samples[i + 1].toInt(), predictor, step2)
        predictor = n2.second
        stepIndex = (stepIndex + INDEX_TABLE[n2.first]).coerceIn(0, 88)
        nibbleHigh = n2.first
      }

      out[outPos++] = ((nibbleHigh shl 4) or (n1.first and 0x0F)).toByte()
      i += 2
    }

    return out
  }

  /**
   * Decodes a self-contained ADPCM packet back into PCM16 mono samples.
   */
  fun decode(bytes: ByteArray, offset: Int, length: Int): ShortArray {
    val dataLen = length - HEADER_BYTES
    if (dataLen <= 0) return ShortArray(0)

    val predLow = bytes[offset + 2].toInt() and 0xFF
    val predHigh = bytes[offset + 3].toInt()
    var predictor = ((predHigh shl 8) or predLow).toShort().toInt()
    var stepIndex = (bytes[offset + 4].toInt() and 0xFF).coerceIn(0, 88)

    val out = ShortArray(dataLen * 2)
    var outIdx = 0
    val end = offset + length
    var p = offset + HEADER_BYTES

    while (p < end) {
      val packed = bytes[p++].toInt() and 0xFF

      val n1 = packed and 0x0F
      val res1 = decodeNibble(n1, predictor, stepIndex)
      predictor = res1.first
      stepIndex = res1.second
      out[outIdx++] = predictor.toShort()

      val n2 = (packed shr 4) and 0x0F
      val res2 = decodeNibble(n2, predictor, stepIndex)
      predictor = res2.first
      stepIndex = res2.second
      out[outIdx++] = predictor.toShort()
    }

    return out
  }

  private fun encodeSample(sample: Int, predictor: Int, step: Int): Pair<Int, Int> {
    var diff = sample - predictor
    var code = 0
    if (diff < 0) {
      code = 8
      diff = -diff
    }

    var vpDiff = step shr 3
    if (diff >= step) {
      code = code or 4
      diff -= step
      vpDiff += step
    }
    val stepHalf = step shr 1
    if (diff >= stepHalf) {
      code = code or 2
      diff -= stepHalf
      vpDiff += stepHalf
    }
    val stepQuarter = step shr 2
    if (diff >= stepQuarter) {
      code = code or 1
      vpDiff += stepQuarter
    }

    var nextPred = if ((code and 8) != 0) predictor - vpDiff else predictor + vpDiff
    nextPred = nextPred.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
    return Pair(code, nextPred)
  }

  private fun decodeNibble(nibble: Int, predictor: Int, stepIndex: Int): Pair<Int, Int> {
    val step = STEP_TABLE[stepIndex]
    var vpDiff = step shr 3
    if ((nibble and 4) != 0) vpDiff += step
    if ((nibble and 2) != 0) vpDiff += step shr 1
    if ((nibble and 1) != 0) vpDiff += step shr 2

    var nextPred = if ((nibble and 8) != 0) predictor - vpDiff else predictor + vpDiff
    nextPred = nextPred.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
    val nextIndex = (stepIndex + INDEX_TABLE[nibble]).coerceIn(0, 88)
    return Pair(nextPred, nextIndex)
  }
}
