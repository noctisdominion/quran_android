package com.quran.labs.androidquran.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.quran.labs.androidquran.R
import com.quran.labs.androidquran.service.download.QalunFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

/** One specific study edition. Pages and highlights are independent of the active Madani data. */
internal object QalunEdition {
  const val KEY = QalunFile.KEY
  const val COUNT = 604
  const val PDF_COUNT = 623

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

internal interface StudyDocument : AutoCloseable {
  suspend fun render(number: Int, targetWidth: Int): Bitmap
}

internal class LocalStudyDocument(file: File, private val singlePage: Boolean = false) : StudyDocument {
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
    if (renderer.pageCount != (if (singlePage) 1 else QalunEdition.PDF_COUNT)) {
      renderer.close()
      throw IOException("Unexpected PDF page count")
    }
  }

  // PdfRenderer allows only one open page. Serialize work away from the UI thread.
  override suspend fun render(number: Int, targetWidth: Int): Bitmap = renderLocal(number, targetWidth)

  @Synchronized
  private fun renderLocal(number: Int, targetWidth: Int): Bitmap {
    check(!closed)
    renderer.openPage(if (singlePage) 0 else QalunEdition.pdfIndex(number)).use { page ->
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
  private val file = File(application.noBackupFilesDir, QalunFile.NAME)
  private val current = MutableStateFlow<StudyState>(StudyState.Choose())
  internal val state = current.asStateFlow()
  private var active: StudyDocument? = null

  internal fun open(online: Boolean = false) {
    if (current.value is StudyState.Loading) return
    if (active != null && (active is QalunStream) == online) return
    current.value = StudyState.Loading
    viewModelScope.launch {
      var pending: StudyDocument? = null
      try {
        withContext(Dispatchers.IO) {
          pending = if (online) QalunStream(getApplication<Application>()) else LocalStudyDocument(file)
        }
        val book = checkNotNull(pending)
        val old = active
        active = book
        pending = null
        current.value = StudyState.Reading(book)
        if (old != null) {
          Dispatchers.IO.dispatch(kotlin.coroutines.EmptyCoroutineContext, Runnable { old.close() })
        }
      } catch (e: CancellationException) {
        throw e
      } catch (_: Exception) {
        current.value = active?.let { StudyState.Reading(it) } ?: StudyState.Choose(R.string.qiraat_failed)
      } finally {
        pending?.close()
      }
    }
  }

  override fun onCleared() {
    val old = active ?: return
    Dispatchers.IO.dispatch(kotlin.coroutines.EmptyCoroutineContext, Runnable { old.close() })
  }
}
