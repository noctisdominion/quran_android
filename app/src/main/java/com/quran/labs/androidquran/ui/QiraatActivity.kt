package com.quran.labs.androidquran.ui

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import android.preference.PreferenceManager
import android.text.InputType
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import androidx.viewpager.widget.ViewPager
import com.quran.labs.androidquran.HelpActivity
import com.quran.labs.androidquran.QuranDataActivity
import com.quran.labs.androidquran.R
import com.quran.labs.androidquran.data.Constants
import com.quran.labs.androidquran.service.QuranDownloadService
import com.quran.labs.androidquran.service.download.QalunFile
import com.quran.labs.androidquran.service.util.DefaultDownloadReceiver
import com.quran.labs.androidquran.service.util.QuranDownloadNotifier.ProgressIntent
import com.quran.labs.androidquran.service.util.ServiceIntentHelper
import com.quran.labs.androidquran.util.OrientationLockUtils
import com.quran.labs.androidquran.util.QuranSettings
import com.quran.labs.androidquran.view.SlidingTabLayout
import com.quran.mobile.feature.pagetheme.PageThemeConstants
import kotlinx.coroutines.launch

class QiraatActivity : AppCompatActivity(), DefaultDownloadReceiver.SimpleDownloadListener {
  private val prefs by lazy { getSharedPreferences(QalunEdition.KEY, MODE_PRIVATE) }
  private val book by lazy { ViewModelProvider(this)[QiraatBook::class.java] }
  private val receiver by lazy {
    DefaultDownloadReceiver(this, QuranDownloadService.DOWNLOAD_TYPE_QALUN)
  }
  private var awaitingDownload = false
  private lateinit var pager: ViewPager
  private lateinit var controls: QiraatReaderControls
  private val settings by lazy { QuranSettings.getInstance(this) }
  private val themeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
    if (key == Constants.PREF_DUAL_PAGE_ENABLED) syncLayout()
    refreshTheme()
  }
  private lateinit var index: View
  private var document: StudyDocument? = null
  private var reading = false
  private var online = false
  private var page = 1
  private val bookmarks by lazy { prefs.getStringSet("marks", null).orEmpty().toMutableSet() }

  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)
    val root = layoutInflater.inflate(R.layout.qiraat_reader, null)
    setContentView(root)
    pager = findViewById(R.id.qiraat_pages)
    index = findViewById(R.id.qiraat_index)
    setSupportActionBar(findViewById<Toolbar>(R.id.toolbar))
    controls = QiraatReaderControls(this)
    ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
      controls.insets(insets)
      insets
    }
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
    val restoring = prefs.getString(MODE, null) == QalunEdition.KEY
    page = prefs.getInt("last", 1).coerceIn(1, QalunEdition.COUNT)
    reading = restoring && prefs.getBoolean("reading", false)
    if (!restoring) prefs.edit().putString(MODE, PICKER).apply()
    if (book.state.value is StudyState.Choose) {
      when {
        book.installed && (restoring || awaitingDownload) -> book.open()
        restoring && prefs.getBoolean("online", false) -> book.open(online = true)
      }
    }
    pager.addOnPageChangeListener(object : ViewPager.SimpleOnPageChangeListener() {
      override fun onPageSelected(position: Int) {
        val layout = (pager.adapter as? QiraatPages)?.layout ?: return
        if (reading) updatePage(layout.focusedPage(position, page))
      }
    })
    onBackPressedDispatcher.addCallback(this) {
      when {
        document == null -> regularMode()
        reading -> showIndex()
        else -> moveTaskToBack(true)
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
          is StudyState.Reading -> showEdition(state.document)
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
    if (document != null) Toast.makeText(this, error, Toast.LENGTH_LONG).show()
    else findViewById<TextView>(R.id.qiraat_hint).setText(error)
  }

  override fun onResume() {
    super.onResume()
    settings.registerPreferencesListener(themeListener)
    syncLayout()
    refreshTheme()
  }

  override fun onPause() {
    settings.unregisterPreferencesListener(themeListener)
    super.onPause()
  }

  // Read the same preference as the regular reader, including its tablet default.
  private fun dualPages(): Boolean =
    resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
      PreferenceManager.getDefaultSharedPreferences(this).getBoolean(
        Constants.PREF_DUAL_PAGE_ENABLED, resources.getBoolean(R.bool.use_tablet_interface_by_default)
      )

  private fun syncLayout() {
    if (!reading || document == null) return
    val config = resources.configuration
    if (OrientationLockUtils.isOrientationLockSupported(config)) {
      val orientation = when {
        !settings.isLockOrientation -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        settings.isLandscapeOrientation -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
      }
      if (requestedOrientation != orientation) requestedOrientation = orientation
    }
    val dual = dualPages()
    if ((pager.adapter as? QiraatPages)?.layout?.dual == dual) return
    val target = page
    pager.adapter = QiraatPages(checkNotNull(document), lifecycleScope, this, QalunLayout(dual),
      onFocusPage = { selected ->
        if (reading && page != selected) updatePage(selected)
      },
      toggleToolbar = controls::toggle
    )
    goToPage(target)
  }

  private fun goToPage(target: Int) {
    val layout = (pager.adapter as? QiraatPages)?.layout ?: return
    page = target
    pager.setCurrentItem(layout.position(target), false)
    updatePage(target)
  }

  private fun refreshTheme() {
    pager.setBackgroundColor(settings.pageThemeBackgroundColor)
    (pager.adapter as? QiraatPages)?.refreshTheme()
    if (reading) invalidateOptionsMenu()
  }

  override fun onWindowFocusChanged(hasFocus: Boolean) {
    super.onWindowFocusChanged(hasFocus)
    if (::controls.isInitialized) controls.focusChanged(hasFocus)
  }

  private fun useVolumeKey(keyCode: Int) =
    (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) &&
      reading && document != null && settings.navigateWithVolumeKeys()

  override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
    if (!useVolumeKey(keyCode)) return super.onKeyDown(keyCode, event)
    pager.currentItem += if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) -1 else 1
    return true
  }

  override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
    useVolumeKey(keyCode) || super.onKeyUp(keyCode, event)

  override fun onDestroy() {
    LocalBroadcastManager.getInstance(this).unregisterReceiver(receiver)
    receiver.setListener(null)
    super.onDestroy()
  }

  override fun onSaveInstanceState(outState: Bundle) {
    outState.putBoolean("downloading", awaitingDownload)
    super.onSaveInstanceState(outState)
  }

  private fun regularMode() {
    prefs.edit().remove(MODE).apply()
    // A restored session may have no regular activity underneath it.
    if (isTaskRoot) startActivity(Intent(this, QuranDataActivity::class.java))
    finish()
  }

  private fun showEdition(book: StudyDocument) {
    val switching = document != null
    online = book is QalunStream
    document = book
    prefs.edit().putString(MODE, QalunEdition.KEY).putBoolean("online", online).apply()
    findViewById<View>(R.id.qiraat_picker).visibility = View.GONE
    supportActionBar?.setTitle(R.string.qiraat_edition)
    pager.adapter = null
    if (reading) openPage(page) else showIndex()
    if (switching) {
      val message = if (online) R.string.qiraat_failed else R.string.qiraat_ready
      Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
  }

  private fun showIndex() {
    reading = false
    prefs.edit().putBoolean("reading", false).apply()
    controls.showHome()
    if (requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
      requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    supportActionBar?.setTitle(R.string.qiraat_edition)
    pager.visibility = View.GONE
    pager.keepScreenOn = false
    supportActionBar?.apply {
      setHomeActionContentDescription(R.string.qiraat_regular)
      setSubtitle(R.string.qiraat_mode)
    }
    index.visibility = View.VISIBLE
    val lists = findViewById<ViewPager>(R.id.qiraat_lists)
    if (lists.adapter == null) {
      val adapter = QalunIndexAdapter(this, page, ::openPage)
      lists.adapter = adapter
      val tabs = findViewById<SlidingTabLayout>(R.id.qiraat_tabs)
      tabs.setViewPager(lists)
      lists.setCurrentItem(adapter.mirror(prefs.getInt("tab", 0).coerceIn(0, 1)), false)
      tabs.setOnPageChangeListener(object : ViewPager.SimpleOnPageChangeListener() {
        override fun onPageSelected(position: Int) {
          prefs.edit().putInt("tab", adapter.mirror(position)).apply()
        }
      })
    }
    invalidateOptionsMenu()
  }

  private fun openPage(target: Int) {
    if (document == null) return
    reading = true
    index.visibility = View.GONE
    pager.visibility = View.VISIBLE
    pager.keepScreenOn = true
    controls.showReader()
    supportActionBar?.setHomeActionContentDescription(R.string.qiraat_index)
    page = target
    syncLayout()
    goToPage(target)
    if (!prefs.getBoolean("tip", false)) {
      Toast.makeText(this, R.string.qiraat_pilot, Toast.LENGTH_LONG).show()
      prefs.edit().putBoolean("tip", true).apply()
    }
  }

  private fun updatePage(target: Int) {
    page = target
    prefs.edit().putBoolean("reading", true).putInt("last", page).apply()
    supportActionBar?.title = controls.title(page)
    supportActionBar?.subtitle = controls.subtitle(page)
    invalidateOptionsMenu()
  }

  private fun Menu.action(id: Int, order: Int, label: Int, drawable: Int, always: Boolean = false) {
    val icon = ContextCompat.getDrawable(this@QiraatActivity, drawable)?.mutate()
    icon?.setTint(ContextCompat.getColor(this@QiraatActivity, R.color.toolbar_icon_tint))
    add(0, id, order, label).setIcon(icon)
      .setShowAsAction(if (always) MenuItem.SHOW_AS_ACTION_ALWAYS else MenuItem.SHOW_AS_ACTION_IF_ROOM)
  }

  override fun onCreateOptionsMenu(menu: Menu): Boolean {
    menu.add(0, REGULAR, 0, R.string.qiraat_regular)
    if (document == null) return true
    if (reading) {
      val marked = page.toString() in bookmarks
      menu.action(MARK, 1, if (marked) R.string.qiraat_remove else R.string.qiraat_save,
        if (marked) R.drawable.ic_bookmark_filled_24 else R.drawable.ic_bookmark_outline_24, always = true)
      menu.action(R.id.goto_translation, 2, R.string.menu_translation, R.drawable.ic_translation)
      menu.add(0, R.id.search, 3, R.string.menu_search)
      menu.add(0, NIGHT, 4, R.string.qiraat_night).apply {
        isCheckable = true
        isChecked = settings.isNightMode
      }
      menu.add(0, JUMP, 5, R.string.menu_jump)
    } else {
      menu.action(RESUME, 1, R.string.menu_jump_last_page, R.drawable.ic_goto_quran)
      menu.action(R.id.search, 2, R.string.qiraat_search, R.drawable.ic_ab_search)
      menu.add(0, JUMP, 3, R.string.menu_jump)
    }
    menu.add(0, R.id.settings, 6, R.string.menu_settings)
    menu.add(0, R.id.help, 7, R.string.menu_help)
    menu.add(0, R.id.page_theme, 8, com.quran.mobile.feature.pagetheme.R.string.prefs_page_theme_title)
    menu.add(0, SAVED, 9, R.string.menu_bookmarks)
    if (online) menu.add(0, DOWNLOAD, 10, R.string.qiraat_download_offline)
    return true
  }

  override fun onOptionsItemSelected(item: MenuItem): Boolean {
    when (item.itemId) {
      REGULAR -> regularMode()
      R.id.search -> controls.findSurah(::openPage)
      R.id.goto_translation -> AlertDialog.Builder(this)
        .setTitle(R.string.menu_translation)
        .setMessage(R.string.qiraat_no_translation)
        .setPositiveButton(android.R.string.ok, null).show()
      NIGHT -> {
        val dark = !settings.isNightMode
        settings.setPageAppearance(if (dark) PageThemeConstants.PAGE_APPEARANCE_DARK
          else PageThemeConstants.PAGE_APPEARANCE_LIGHT)
        item.isChecked = dark
      }
      R.id.page_theme -> controls.theme()
      R.id.settings -> controls.settings()
      R.id.help -> startActivity(Intent(this, HelpActivity::class.java))
      android.R.id.home -> if (document != null && reading) showIndex() else regularMode()
      RESUME -> openPage(page)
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
          val labels = pages.map { controls.title(it) + "\n" + controls.subtitle(it) }
          AlertDialog.Builder(this).setTitle(R.string.menu_bookmarks)
            .setItems(labels.toTypedArray()) { _, i ->
              openPage(pages[i])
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
        openPage(target)
        dialog.dismiss()
      }
    }
  }

  internal companion object {
    private const val MODE = "active_riwayah"
    private const val PICKER = "picker"

    fun shouldRestore(context: Context): Boolean {
      val mode = context.getSharedPreferences(QalunEdition.KEY, Context.MODE_PRIVATE).getString(MODE, null)
      return mode == PICKER || mode == QalunEdition.KEY
    }

    const val NIGHT = 6
    const val RESUME = 7
    const val JUMP = 1
    const val MARK = 2
    const val SAVED = 3
    const val REGULAR = 4
    const val DOWNLOAD = 5
  }
}
