package com.quran.labs.androidquran.ui.fragment

import android.content.Context
import android.content.IntentFilter
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceScreen
import com.quran.labs.androidquran.R
import com.quran.labs.androidquran.data.Constants
import com.quran.labs.androidquran.service.QuranDownloadService
import com.quran.labs.androidquran.service.util.DefaultDownloadReceiver
import com.quran.labs.androidquran.service.util.QuranDownloadNotifier.ProgressIntent
import com.quran.labs.androidquran.ui.MushafSource
import com.quran.labs.androidquran.ui.QalunAccess

/** Label the title so that switch summaries, dynamic summaries and list values still work. */
internal fun labelReaderSettings(group: PreferenceGroup) {
  val shared = setOf(
    "useArabicNames", Constants.PREF_APP_THEME, Constants.PREF_PAGE_THEME,
    Constants.PREF_LOCK_ORIENTATION, Constants.PREF_LANDSCAPE_ORIENTATION,
    Constants.PREF_USE_VOLUME_KEY_NAV, Constants.PREF_DUAL_PAGE_ENABLED
  )
  fun visit(parent: PreferenceGroup) {
    for (i in 0 until parent.preferenceCount) {
      val pref = parent.getPreference(i)
      if (pref is PreferenceGroup) {
        visit(pref)
      } else {
        if (pref.key == Constants.PREF_PREFER_STREAMING) pref.setTitle(R.string.qiraat_audio_stream)
        pref.showScope(if (pref.key in shared) R.string.qiraat_shared else R.string.qiraat_regular_only)
      }
    }
  }
  visit(group)
}

private fun Preference.showScope(scope: Int) {
  val label = SpannableStringBuilder(title ?: return)
  val start = label.length
  label.append("  ·  ").append(context.getString(scope))
  label.setSpan(RelativeSizeSpan(0.8f), start, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
  setSingleLineTitle(false)
  title = label
}

/** The PDF source is edition-specific. Never change PREF_PREFER_STREAMING, which controls audio. */
internal class QiraatPreferences(
  private val context: Context,
  screen: PreferenceScreen
) : DefaultLifecycleObserver, DefaultDownloadReceiver.SimpleDownloadListener {
  private val access = QalunAccess(context)
  private val receiver = DefaultDownloadReceiver(context, QuranDownloadService.DOWNLOAD_TYPE_QALUN)
  private val broadcasts = LocalBroadcastManager.getInstance(context)
  private val method = row("qalun_method", R.string.qiraat_source)
  private val copy = row("qalun_copy", R.string.qiraat_file)

  init {
    val category = PreferenceCategory(context).apply {
      key = "qiraat_qalun_settings"
      setTitle(R.string.qiraat_settings_title)
      isIconSpaceReserved = false
    }
    // Insert before Regular mode's translation and audio options.
    val dual = screen.findPreference<Preference>(context.getString(R.string.prefs_category_dual_screen_key))
    if (dual != null) {
      val after = dual.order + 1
      for (i in screen.preferenceCount - 1 downTo 0) {
        val other = screen.getPreference(i)
        if (other.order >= after && other.order < Int.MAX_VALUE) other.order += 1
      }
      category.order = after
    }
    screen.addPreference(category)
    category.addPreference(method)
    category.addPreference(copy)
    method.setOnPreferenceClickListener {
      chooseSource()
      true
    }
    copy.setOnPreferenceClickListener {
      if (access.installed) confirmRemoval() else confirmDownload()
      true
    }
    refresh()
  }

  private fun row(id: String, label: Int) = Preference(context).apply {
    key = id
    isPersistent = false
    isIconSpaceReserved = false
    setTitle(label)
    showScope(R.string.qiraat_qalun_only)
  }

  override fun onStart(owner: LifecycleOwner) {
    receiver.setCanCancelDownload(true)
    receiver.setListener(this)
    broadcasts.registerReceiver(receiver, IntentFilter(ProgressIntent.INTENT_NAME))
    refresh()
  }

  override fun onStop(owner: LifecycleOwner) {
    broadcasts.unregisterReceiver(receiver)
    receiver.setListener(null)
  }

  private fun refresh() {
    val selected = when (access.source) {
      MushafSource.ASK -> R.string.qiraat_choose_source
      MushafSource.ONLINE -> R.string.qiraat_online
      MushafSource.OFFLINE -> R.string.qiraat_offline
      MushafSource.NEEDS_FILE -> R.string.qiraat_needs_file
    }
    method.summary = context.getString(selected) + "\n" + context.getString(R.string.qiraat_source_note)
    val percent = access.partialPercent
    copy.summary = when {
      access.installed -> context.getString(R.string.qiraat_copy_ready)
      percent > 0 -> context.getString(R.string.qiraat_resume_copy, percent)
      else -> context.getString(R.string.qiraat_download_offline)
    }
  }

  private fun chooseSource() {
    val checked = when (access.source) {
      MushafSource.ASK -> -1
      MushafSource.ONLINE -> 0
      else -> 1
    }
    val labels = arrayOf(context.getString(R.string.qiraat_online), context.getString(R.string.qiraat_offline))
    AlertDialog.Builder(context).setTitle(R.string.qiraat_source)
      .setSingleChoiceItems(labels, checked) { dialog, which ->
        dialog.dismiss()
        if (which == 1 && !access.installed) {
          confirmDownload()
        } else {
          access.useOnline(which == 0)
          refresh()
        }
      }
      .setNegativeButton(android.R.string.cancel, null).show()
  }

  private fun confirmDownload() {
    AlertDialog.Builder(context).setTitle(R.string.qiraat_edition).setMessage(R.string.qiraat_copy_prompt)
      .setPositiveButton(R.string.qiraat_download) { _, _ ->
        if (access.installed) handleDownloadSuccess()
        else access.download()?.let { handleDownloadFailure(it) }
      }
      .setNegativeButton(android.R.string.cancel, null).show()
  }

  private fun confirmRemoval() {
    AlertDialog.Builder(context).setTitle(R.string.qiraat_delete).setMessage(R.string.qiraat_delete_message)
      .setPositiveButton(R.string.qiraat_delete) { _, _ ->
        if (!access.removeCopy()) Toast.makeText(context, R.string.download_error_disk, Toast.LENGTH_LONG).show()
        refresh()
      }
      .setNegativeButton(android.R.string.cancel, null).show()
  }

  override fun handleDownloadSuccess() {
    if (access.installed) {
      access.useOnline(false)
      Toast.makeText(context, R.string.qiraat_ready, Toast.LENGTH_SHORT).show()
    }
    refresh()
  }

  override fun handleDownloadFailure(errId: Int) {
    Toast.makeText(context, errId, Toast.LENGTH_LONG).show()
    refresh()
  }
}
