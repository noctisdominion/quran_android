package com.quran.labs.androidquran.ui

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doAfterTextChanged
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.quran.labs.androidquran.QuranPreferenceActivity
import com.quran.labs.androidquran.R
import com.quran.labs.androidquran.util.QuranSettings
import com.quran.labs.androidquran.util.QuranUtils
import com.quran.mobile.common.ui.core.R as CoreR
import com.quran.mobile.feature.audiobar.QiraatAudioBar
import com.quran.mobile.feature.pagetheme.PageThemeSheetWrapper
import java.util.Locale

/** The toolbars overlay the page so taps never move the printed text or selection. */
internal class QiraatReaderControls(private val activity: QiraatActivity) {
  private val top = activity.findViewById<FrameLayout>(R.id.toolbar_area)
  private val bottom = activity.findViewById<FrameLayout>(R.id.audio_area)
  private val overlay = activity.findViewById<FrameLayout>(R.id.overlay)
  private val home = activity.findViewById<FrameLayout>(R.id.qiraat_home)
  private val bars = WindowCompat.getInsetsController(activity.window, top)
  private val accessibility = activity.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
  private val names = activity.resources.getStringArray(CoreR.array.sura_names)
  private var visible = true
  private var inReader = false
  private val hide = Runnable {
    if (inReader && activity.hasWindowFocus() && !accessibility.isTouchExplorationEnabled) setVisible(false)
  }

  init {
    bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    bottom.addView(QiraatAudioBar(
      activity, activity.getString(R.string.qiraat_qalun_short), activity.getString(R.string.qiraat_no_audio),
      showReciters = {
        AlertDialog.Builder(activity).setTitle(R.string.qiraat_recitation)
          .setMessage(R.string.qiraat_no_audio).setPositiveButton(android.R.string.ok, null).show()
      }
    ))
  }

  fun insets(insets: WindowInsetsCompat) {
    val safe = insets.getInsetsIgnoringVisibility(
      WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
    )
    top.setPadding(safe.left, safe.top, safe.right, 0)
    home.setPadding(safe.left, safe.top, safe.right, safe.bottom)
  }

  fun showReader() {
    inReader = true
    home.visibility = View.GONE
    bottom.visibility = View.VISIBLE
    setVisible(true, animate = false)
    focusChanged(activity.hasWindowFocus())
  }

  fun showHome() {
    inReader = false
    home.visibility = View.VISIBLE
    bottom.visibility = View.GONE
    setVisible(true, animate = false)
  }

  fun focusChanged(focused: Boolean) {
    top.removeCallbacks(hide)
    if (focused && inReader && visible && overlay.visibility != View.VISIBLE) {
      top.postDelayed(hide, 2000)
    }
  }

  fun toggle() = setVisible(!visible)

  private fun setVisible(show: Boolean, animate: Boolean = true) {
    top.removeCallbacks(hide)
    visible = show
    if (show) bars.show(WindowInsetsCompat.Type.systemBars())
    else bars.hide(WindowInsetsCompat.Type.systemBars())
    for (view in listOf(top, bottom)) {
      val y = if (show) 0f else view.height.toFloat() * (if (view === top) -1 else 1)
      view.animate().cancel()
      if (animate) view.animate().translationY(y).setDuration(250).start() else view.translationY = y
      view.importantForAccessibility = if (show) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }
  }

  fun settings() {
    activity.startActivity(Intent(activity, QuranPreferenceActivity::class.java))
  }

  fun theme() {
    if (overlay.childCount != 0) return
    setVisible(false)
    overlay.visibility = View.VISIBLE
    overlay.addView(PageThemeSheetWrapper(activity, QuranSettings.getInstance(activity)) {
      overlay.removeAllViews()
      overlay.visibility = View.GONE
      setVisible(true)
    })
  }

  fun title(page: Int): String {
    val sep = activity.getString(R.string.comma) + " "
    val label = QalunIndex.surahsForPage(page).joinToString(sep) { names[it - 1] }
    return activity.getString(R.string.quran_sura_title, label)
  }

  fun subtitle(page: Int): String = activity.getString(
    R.string.page_description, QuranUtils.getLocalizedNumber(page),
    QuranUtils.getLocalizedNumber(QalunIndex.juzForPage(page))
  )

  // The app's regular text search uses a different ayah database. Restrict results to
  // names and numbers that can be resolved using this edition's own destinations.
  fun findSurah(openPage: (Int) -> Unit) {
    val config = Configuration(activity.resources.configuration).apply { setLocale(Locale("ar")) }
    val arabic = activity.createConfigurationContext(config).resources.getStringArray(CoreR.array.sura_names)
    val keys = names.indices.map { QalunIndex.searchKey(names[it]) to QalunIndex.searchKey(arabic[it]) }
    val input = EditText(activity).apply {
      setHint(R.string.qiraat_query)
      setSingleLine()
    }
    val empty = TextView(activity).apply { setText(R.string.qiraat_no_surah) }
    val list = ListView(activity)
    val body = LinearLayout(activity).apply {
      orientation = LinearLayout.VERTICAL
      val pad = (16 * resources.displayMetrics.density).toInt()
      setPadding(pad, 0, pad, pad)
      addView(input)
      addView(empty)
      addView(list)
    }
    list.emptyView = empty
    val results = ArrayAdapter<String>(activity, android.R.layout.simple_list_item_1)
    list.adapter = results
    var hits = names.indices.toList()
    fun filter(query: String) {
      val key = QalunIndex.searchKey(query)
      val number = key.toIntOrNull()
      hits = keys.indices.filter { i ->
        if (number != null) number == i + 1 else keys[i].first.contains(key) || keys[i].second.contains(key)
      }
      results.setNotifyOnChange(false)
      results.clear()
      results.addAll(hits.map { i ->
        val label = QuranUtils.getLocalizedNumber(i + 1) + ". " + names[i]
        val page = activity.getString(R.string.qiraat_page_short, QuranUtils.getLocalizedNumber(QalunIndex.surahs[i]))
        activity.getString(R.string.qiraat_pair, label, page)
      })
      results.notifyDataSetChanged()
      list.setSelection(0)
    }
    filter("")
    input.doAfterTextChanged { filter(it.toString()) }
    val dialog = AlertDialog.Builder(activity).setTitle(R.string.qiraat_search).setView(body)
      .setNegativeButton(android.R.string.cancel, null).create()
    list.setOnItemClickListener { _, _, position, _ ->
      dialog.dismiss()
      openPage(QalunIndex.surahs[hits[position]])
    }
    dialog.show()
  }
}
