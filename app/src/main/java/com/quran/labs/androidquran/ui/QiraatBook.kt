package com.quran.labs.androidquran.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.quran.labs.androidquran.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.math.roundToInt

/** One specific study edition. Pages and highlights are independent of the active Madani data. */
internal object QalunEdition {
  const val KEY = "qalun_tayyiba_v1"
  const val COUNT = 604
  const val PDF_COUNT = 623
  const val BYTES = 204832864L
  const val SHA256 = "8515ca0a612e3837170d8e5825abd2887fddd0021ad7ab5a93948f37d289567f"

  fun position(page: Int): Int {
    require(page in 1..COUNT)
    return COUNT - page
  }

  fun page(position: Int): Int {
    require(position in 0 until COUNT)
    return COUNT - position
  }

  fun pdfIndex(page: Int): Int {
    require(page in 1..COUNT)
    return page + 1 // Two front matter pages, zero-based PDF index.
  }
}

// Only a local group number is needed for each selection. Never infer a Hafs reference.
internal data class StudyRegion(
  val group: Int, val x: Int, val y: Int, val width: Int, val height: Int
) {
  fun contains(px: Float, py: Float) = px >= x && px < x + width && py >= y && py < y + height
}

internal class StudyDocument(file: File) : AutoCloseable {
  private val renderer: PdfRenderer
  private var closed = false

  init {
    val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    try {
      renderer = PdfRenderer(fd)
    } catch (failure: Exception) {
      fd.close()
      throw failure
    }
    if (renderer.pageCount != QalunEdition.PDF_COUNT) {
      renderer.close()
      throw IOException("Unexpected PDF page count")
    }
  }

  // PdfRenderer allows only one open page. Serialize work away from the UI thread.
  @Synchronized
  fun render(number: Int, targetWidth: Int): Bitmap {
    check(!closed)
    renderer.openPage(QalunEdition.pdfIndex(number)).use { page ->
      val w = targetWidth.coerceIn(640, 1600)
      val h = (w * page.height.toDouble() / page.width).roundToInt()
      val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
      bitmap.eraseColor(Color.WHITE)
      page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
      return bitmap
    }
  }

  @Synchronized
  override fun close() {
    if (!closed) {
      closed = true
      renderer.close()
    }
  }
}

internal sealed interface StudyState {
  data class Choose(val error: Int? = null) : StudyState
  object Loading : StudyState
  class Reading(val document: StudyDocument) : StudyState
}

class QiraatBook(application: Application) : AndroidViewModel(application) {
  private val file = File(application.noBackupFilesDir, QalunEdition.KEY + ".pdf")
  private val current = MutableStateFlow<StudyState>(StudyState.Choose())
  internal val state = current.asStateFlow()
  private var active: StudyDocument? = null
  internal val installed: Boolean get() = file.length() == QalunEdition.BYTES

  internal fun open(source: Uri? = null) {
    if (current.value !is StudyState.Choose) return
    current.value = StudyState.Loading
    viewModelScope.launch {
      var pending: StudyDocument? = null
      try {
        withContext(Dispatchers.IO) {
          if (source != null) importEdition(source)
          pending = StudyDocument(file)
        }
        val book = checkNotNull(pending)
        active = book
        pending = null
        current.value = StudyState.Reading(book)
      } catch (e: CancellationException) {
        throw e
      } catch (_: WrongEdition) {
        current.value = StudyState.Choose(R.string.qiraat_wrong)
      } catch (_: Exception) {
        current.value = StudyState.Choose(R.string.qiraat_failed)
      } finally {
        pending?.close()
      }
    }
  }

  private class WrongEdition : IOException()

  // Copy via the system picker. No persistent access grant, network or shared file path.
  private suspend fun importEdition(source: Uri) {
    val temp = File.createTempFile("import-", ".tmp", file.parentFile)
    try {
      val digest = MessageDigest.getInstance("SHA-256")
      var size = 0L
      val input = getApplication<Application>().contentResolver.openInputStream(source)
        ?: throw IOException("File unavailable")
      input.use {
        temp.outputStream().buffered().use { output ->
          val bytes = ByteArray(65536)
          while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(bytes)
            if (n < 0) break
            size += n
            if (size > QalunEdition.BYTES) throw WrongEdition()
            digest.update(bytes, 0, n)
            output.write(bytes, 0, n)
          }
        }
      }
      val hash = digest.digest().joinToString("") { "%02x".format(it) }
      if (size != QalunEdition.BYTES || hash != QalunEdition.SHA256) throw WrongEdition()
      if (!temp.renameTo(file)) throw IOException("Cannot save edition")
    } finally {
      temp.delete()
    }
  }

  override fun onCleared() {
    val old = active ?: return
    Dispatchers.IO.dispatch(kotlin.coroutines.EmptyCoroutineContext, Runnable { old.close() })
  }
}
