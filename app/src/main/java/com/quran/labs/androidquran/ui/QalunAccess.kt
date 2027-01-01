package com.quran.labs.androidquran.ui

import android.content.Context
import com.quran.labs.androidquran.R
import com.quran.labs.androidquran.service.QuranDownloadService
import com.quran.labs.androidquran.service.download.QalunFile
import com.quran.labs.androidquran.service.util.ServiceIntentHelper
import java.io.File

/** A missing preference means the reader has never made a choice for this edition. */
internal enum class MushafSource {
  ASK, ONLINE, OFFLINE, NEEDS_FILE;

  companion object {
    fun resolve(online: Boolean?, installed: Boolean) = when {
      online == true -> ONLINE
      installed -> OFFLINE
      online == false -> NEEDS_FILE
      else -> ASK
    }
  }
}

internal class QalunAccess(private val context: Context) {
  private val prefs = context.getSharedPreferences(QalunEdition.KEY, Context.MODE_PRIVATE)
  private val file = File(context.noBackupFilesDir, QalunFile.NAME)
  private val partial = File(context.noBackupFilesDir, QalunFile.NAME + ".part")
  val installed get() = file.length() == QalunFile.BYTES
  val partialPercent get() = (100L * partial.length() / QalunFile.BYTES).coerceIn(0L, 99L).toInt()
  val source: MushafSource
    get() {
      // Preserve the previous pilot's choice even after returning to Regular mode.
      if (installed && prefs.getBoolean("pendingOffline", false)) useOnline(false)
      val online = if (prefs.contains("online")) prefs.getBoolean("online", false) else null
      return MushafSource.resolve(online, installed)
    }

  fun useOnline(online: Boolean) {
    prefs.edit().remove("pendingOffline").putBoolean("online", online).apply()
  }

  fun removeCopy(): Boolean {
    if (file.exists() && !file.delete()) return false
    useOnline(true)
    return true
  }

  /** Only called after an explicit request. Keep a partial file for the service to resume. */
  fun download(): Int? {
    if (installed) return null
    val request = ServiceIntentHelper.getDownloadIntent(
      context, QalunFile.URL, context.noBackupFilesDir.absolutePath,
      context.getString(R.string.qiraat_edition), QalunFile.KEY, QuranDownloadService.DOWNLOAD_TYPE_QALUN
    ).putExtra(QuranDownloadService.EXTRA_OUTPUT_FILE_NAME, QalunFile.NAME)
    return try {
      if (context.startService(request) == null) return R.string.download_error_general
      // The service may finish after Settings has closed. Until then the old source is usable.
      prefs.edit().putBoolean("pendingOffline", true).apply()
      null
    } catch (_: IllegalStateException) {
      R.string.download_error_general
    }
  }
}
