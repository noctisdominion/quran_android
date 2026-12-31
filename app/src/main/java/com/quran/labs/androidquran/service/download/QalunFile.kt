package com.quran.labs.androidquran.service.download

import java.io.File
import java.security.MessageDigest

internal object QalunFile {
  const val KEY = "qalun_tayyiba_v1"
  const val NAME = "$KEY.pdf"
  const val URL = "https://github.com/noctisdominion/quran_android/releases/download/qalun-v1/qalun.pdf"
  const val STREAM_URL = "https://github.com/noctisdominion/quran_android/releases/download/qalun-v1/qalun-pages.zip"
  const val BYTES = 204832864L
  const val SHA256 = "8515ca0a612e3837170d8e5825abd2887fddd0021ad7ab5a93948f37d289567f"

  // A server can ignore Range and return 200. In that case restart at byte zero.
  fun writeOffset(code: Int, offset: Long, length: Long, range: String?): Long? {
    val start = when {
      code == 200 -> 0L
      code == 206 && offset in 0 until BYTES &&
        range == "bytes $offset-${BYTES - 1}/$BYTES" -> offset
      else -> return null
    }
    return start.takeIf { length == -1L || length == BYTES - start }
  }

  fun matches(file: File): Boolean {
    if (file.length() != BYTES) return false
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
      val buffer = ByteArray(65536)
      while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        digest.update(buffer, 0, n)
      }
    }
    return digest.digest().joinToString("") { "%02x".format(it) } == SHA256
  }
}
