package com.quran.labs.androidquran.ui

import android.content.IntentFilter
import android.os.Bundle
import android.text.InputType
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import androidx.viewpager.widget.ViewPager
import com.quran.labs.androidquran.R
import com.quran.labs.androidquran.service.QuranDownloadService
import com.quran.labs.androidquran.service.download.QalunFile
import com.quran.labs.androidquran.service.util.DefaultDownloadReceiver
import com.quran.labs.androidquran.service.util.QuranDownloadNotifier.ProgressIntent
import com.quran.labs.androidquran.service.util.ServiceIntentHelper
import kotlinx.coroutines.launch

class QiraatActivity : AppCompatActivity(), DefaultDownloadReceiver.SimpleDownloadListener {
  private val prefs by lazy { getSharedPreferences(QalunEdition.KEY, MODE_PRIVATE) }
  private val book by lazy { ViewModelProvider(this)[QiraatBook::class.java] }
  private val receiver by lazy {
    DefaultDownloadReceiver(this, QuranDownloadService.DOWNLOAD_TYPE_QALUN)
  }
  private var awaitingDownload = false
  private lateinit var pager: ViewPager
  private lateinit var toolbar: Toolbar
  private var reading = false
  private var online = false
  private var page = 1
  private val bookmarks by lazy { prefs.getStringSet("marks", null).orEmpty().toMutableSet() }

  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)
    val root = layoutInflater.inflate(R.layout.qiraat_reader, null)
    setContentView(root)
    ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
      val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
      view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
      insets
    }
    toolbar = findViewById(R.id.toolbar)
    pager = findViewById(R.id.qiraat_pages)
    setSupportActionBar(toolbar)
    supportActionBar?.apply {
      setDisplayHomeAsUpEnabled(true)
      setHomeActionContentDescription(R.string.qiraat_regular)
      setTitle(R.string.qiraat_mode)
      setSubtitle(R.string.qiraat_choose)
    }

    awaitingDownload = savedInstanceState?.getBoolean("downloading") == true
    receiver.setCanCancelDownload(true)
    receiver.setListener(this)
    LocalBroadcastManager.getInstance(this)
      .registerReceiver(receiver, IntentFilter(ProgressIntent.INTENT_NAME))
    val hint = findViewById<TextView>(R.id.qiraat_hint)
    val edition = findViewById<View>(R.id.qiraat_qalun)
    val progress = findViewById<View>(R.id.qiraat_progress)
    if (book.state.value is StudyState.Choose) {
      if (book.installed && (savedInstanceState?.getBoolean("reading") == true || awaitingDownload)) {
        book.open()
      } else if (!book.installed && savedInstanceState?.getBoolean("online") == true) {
        book.open(online = true)
      }
    }
    lifecycleScope.launch {
      book.state.collect { state ->
        edition.isEnabled = state is StudyState.Choose
        progress.visibility = if (state is StudyState.Loading) View.VISIBLE else View.GONE
        when (state) {
          is StudyState.Choose -> {
            hint.setText(state.error ?: if (book.installed) R.string.qiraat_pilot else R.string.qiraat_download_hint)
            edition.setOnClickListener {
              if (book.installed && state.error == null) book.open()
              else chooseReadingMode(replace = state.error != null)
            }
          }
          StudyState.Loading -> hint.setText(R.string.qiraat_check)
          is StudyState.Reading -> showPages(state.document)
        }
      }
    }
  }

  private fun chooseReadingMode(replace: Boolean) {
    AlertDialog.Builder(this)
      .setTitle(R.string.qiraat_edition)
      .setMessage(R.string.qiraat_download_prompt)
      .setPositiveButton(R.string.qiraat_download) { _, _ -> download(replace) }
      .setNegativeButton(R.string.qiraat_online) { _, _ -> book.open(online = true) }
      .show()
  }

  private fun download(replace: Boolean) {
    val directory = noBackupFilesDir
    if (replace || !book.installed) {
      val target = java.io.File(directory, QalunFile.NAME)
      if (target.exists() && !target.delete()) {
        handleDownloadFailure(R.string.download_error_disk)
        return
      }
      val request = ServiceIntentHelper.getDownloadIntent(
        this, QalunFile.URL, directory.absolutePath, getString(R.string.qiraat_edition),
        QalunFile.KEY, QuranDownloadService.DOWNLOAD_TYPE_QALUN
      ).putExtra(QuranDownloadService.EXTRA_OUTPUT_FILE_NAME, QalunFile.NAME)
      awaitingDownload = true
      try {
        startService(request)
      } catch (_: IllegalStateException) {
        handleDownloadFailure(R.string.download_error_general)
      }
    } else book.open()
  }

  override fun handleDownloadSuccess() {
    awaitingDownload = false
    if (!isFinishing && book.installed) book.open()
  }

  override fun handleDownloadFailure(errId: Int) {
    awaitingDownload = false
    if (isFinishing) return
    val error = when (errId) {
      R.string.download_error_invalid_download_retry -> R.string.qiraat_wrong
      R.string.download_error_network_retry -> R.string.qiraat_unavailable
      else -> errId
    }
    if (reading) Toast.makeText(this, error, Toast.LENGTH_LONG).show()
    else findViewById<TextView>(R.id.qiraat_hint).setText(error)
  }

  override fun onDestroy() {
    LocalBroadcastManager.getInstance(this).unregisterReceiver(receiver)
    receiver.setListener(null)
    super.onDestroy()
  }

  override fun onSaveInstanceState(outState: Bundle) {
    outState.putBoolean("downloading", awaitingDownload)
    outState.putBoolean("reading", reading)
    outState.putBoolean("online", online)
    super.onSaveInstanceState(outState)
  }

  private fun showPages(document: StudyDocument) {
    online = document is QalunStream
    val alreadyReading = reading
    reading = true
    findViewById<View>(R.id.qiraat_picker).visibility = View.GONE
    supportActionBar?.setTitle(R.string.qiraat_edition)
    pager.visibility = View.VISIBLE
    pager.keepScreenOn = true
    val resumePage = prefs.getInt("last", 1).coerceIn(1, QalunEdition.COUNT)
    pager.adapter = QiraatPages(document, lifecycleScope, this) {
      toolbar.visibility = if (toolbar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    }
    page = resumePage
    pager.setCurrentItem(QalunEdition.position(resumePage), false)
    if (alreadyReading) {
      updatePage()
      val message = if (online) R.string.qiraat_failed else R.string.qiraat_ready
      Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
      return
    }
    pager.addOnPageChangeListener(object : ViewPager.SimpleOnPageChangeListener() {
      override fun onPageSelected(position: Int) {
        page = QalunEdition.page(position)
        prefs.edit().putInt("last", page).apply()
        updatePage()
      }
    })
    updatePage()
    if (!prefs.getBoolean("tip", false)) {
      Toast.makeText(this, R.string.qiraat_pilot, Toast.LENGTH_LONG).show()
      prefs.edit().putBoolean("tip", true).apply()
    }
  }

  private fun updatePage() {
    supportActionBar?.subtitle = getString(R.string.qiraat_page, page, QalunEdition.COUNT)
    invalidateOptionsMenu()
  }

  override fun onCreateOptionsMenu(menu: Menu): Boolean {
    if (reading) {
      menu.add(0, JUMP, 0, R.string.menu_jump).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
      menu.add(0, MARK, 1, if (page.toString() in bookmarks) R.string.qiraat_remove else R.string.qiraat_save)
      menu.add(0, SAVED, 2, R.string.menu_bookmarks)
      if (online) menu.add(0, DOWNLOAD, 3, R.string.qiraat_download_offline)
    }
    menu.add(0, REGULAR, 3, R.string.qiraat_regular)
    return true
  }

  override fun onOptionsItemSelected(item: MenuItem): Boolean {
    when (item.itemId) {
      REGULAR, android.R.id.home -> finish()
      JUMP -> jump()
      DOWNLOAD -> download(replace = false)
      MARK -> {
        val key = page.toString()
        if (!bookmarks.add(key)) bookmarks.remove(key)
        prefs.edit().putStringSet("marks", bookmarks.toSet()).apply()
        invalidateOptionsMenu()
      }
      SAVED -> {
        val pages = bookmarks.mapNotNull { it.toIntOrNull() }.filter { it in 1..QalunEdition.COUNT }.sorted()
        if (pages.isEmpty()) {
          Toast.makeText(this, R.string.qiraat_none, Toast.LENGTH_SHORT).show()
        } else {
          val labels = pages.map { getString(R.string.qiraat_page, it, QalunEdition.COUNT) }
          AlertDialog.Builder(this).setTitle(R.string.menu_bookmarks)
            .setItems(labels.toTypedArray()) { _, i ->
              pager.setCurrentItem(QalunEdition.position(pages[i]), false)
            }.show()
        }
      }
      else -> return super.onOptionsItemSelected(item)
    }
    return true
  }

  private fun jump() {
    val prompt = getString(R.string.qiraat_range, QalunEdition.COUNT)
    val input = EditText(this).apply {
      inputType = InputType.TYPE_CLASS_NUMBER
      hint = prompt
      setText(page.toString())
      selectAll()
    }
    val dialog = AlertDialog.Builder(this).setTitle(R.string.menu_jump)
      .setView(input).setPositiveButton(android.R.string.ok, null)
      .setNegativeButton(android.R.string.cancel, null).show()
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
      val target = input.text.toString().toIntOrNull()
      if (target == null || target !in 1..QalunEdition.COUNT) {
        input.error = prompt
      } else {
        pager.setCurrentItem(QalunEdition.position(target), false)
        dialog.dismiss()
      }
    }
  }

  private companion object {
    const val JUMP = 1
    const val MARK = 2
    const val SAVED = 3
    const val REGULAR = 4
    const val DOWNLOAD = 5
  }
}
