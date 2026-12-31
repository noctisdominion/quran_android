package com.quran.labs.androidquran.ui

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import com.quran.labs.androidquran.R
import com.quran.labs.androidquran.service.download.QalunFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

internal data class QalunRange(val page: Int, val start: Long, val size: Int, val sha256: String) {
  val end = start + size - 1
  val range = "bytes=$start-$end"

  fun accepts(code: Int, contentRange: String?, length: Long): Boolean {
    return code == 206 && contentRange?.substringBefore('/') == "bytes $start-$end" &&
      (length == -1L || length == size.toLong())
  }

  fun verify(bytes: ByteArray): Boolean = bytes.size == size &&
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) } == sha256

  companion object {
    fun parse(line: String): QalunRange {
      val (page, start, size, hash) = line.split(' ')
      val record = QalunRange(page.toInt(), start.toLong(), size.toInt(), hash)
      require(record.page in 1..QalunEdition.COUNT && record.start >= 0)
      require(record.size in 1..2_000_000 && hash.length == 64)
      return record
    }
  }
}

/** Read one standalone vector page per range. The archive is never downloaded in online mode. */
internal class QalunStream(context: Context) : StudyDocument {
  private val directory = context.cacheDir
  private val pages = context.resources.openRawResource(R.raw.qalun_stream).bufferedReader().useLines {
    it.map { line -> QalunRange.parse(line) }.toList()
  }
  private val recent = LruCache<Int, ByteArray>(8)

  override suspend fun render(number: Int, targetWidth: Int): Bitmap {
    val record = pages[number - 1]
    check(record.page == number)
    val data = recent.get(number) ?: fetch(record).also { recent.put(number, it) }
    currentCoroutineContext().ensureActive()
    val file = File.createTempFile("qalun-page-", ".tmp", directory)
    try {
      file.writeBytes(data)
      return LocalStudyDocument(file, singlePage = true).use { it.render(number, targetWidth) }
    } finally {
      file.delete()
    }
  }

  private suspend fun fetch(page: QalunRange): ByteArray = suspendCancellableCoroutine { result ->
    val request = Request.Builder().url(QalunFile.STREAM_URL)
      .header("Accept-Encoding", "identity")
      .header("Range", page.range)
      .build()
    val call = client.newCall(request)
    result.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
      override fun onFailure(call: Call, e: IOException) {
        result.resumeWith(Result.failure(e))
      }

      override fun onResponse(call: Call, response: Response) {
        val data = runCatching {
          response.use {
            val body = it.body
            if (!it.request.url.isHttps ||
              !page.accepts(it.code, it.header("Content-Range"), body.contentLength())) {
              throw IOException("Expected a page range")
            }
            val bytes = ByteArray(page.size)
            DataInputStream(body.byteStream()).readFully(bytes)
            if (!page.verify(bytes)) throw IOException("Unexpected page contents")
            bytes
          }
        }
        result.resumeWith(data)
      }
    })
  }

  override fun close() = recent.evictAll()

  private companion object {
    val client: OkHttpClient by lazy {
      OkHttpClient.Builder().followSslRedirects(false).callTimeout(40, TimeUnit.SECONDS).build()
    }
  }
}
