package com.quran.labs.androidquran.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager.widget.PagerAdapter
import com.quran.labs.androidquran.R
import com.quran.labs.androidquran.ui.helpers.QuranListAdapter
import com.quran.labs.androidquran.ui.helpers.QuranRow
import com.quran.labs.androidquran.util.QuranUtils
import com.quran.labs.androidquran.view.JuzView
import com.quran.mobile.common.ui.core.R as CoreR

/** Share the regular index layout and names. All destinations belong to the Qalun edition. */
internal class QalunIndexAdapter(
  private val context: Context,
  private val initialPage: Int,
  private val openPage: (Int) -> Unit
) : PagerAdapter(), QuranListAdapter.QuranTouchListener {
  private val rtl = context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
  private val names = context.resources.getStringArray(CoreR.array.sura_names)
  private val labels = intArrayOf(
    R.string.qiraat_hizb, R.string.qiraat_quarter, R.string.qiraat_half, R.string.qiraat_three_quarters
  )
  private val types = intArrayOf(
    JuzView.TYPE_JUZ, JuzView.TYPE_QUARTER, JuzView.TYPE_HALF, JuzView.TYPE_THREE_QUARTERS
  )

  fun mirror(tab: Int) = if (rtl) 1 - tab else tab

  override fun getCount() = 2
  override fun getPageTitle(position: Int): String =
    context.getString(if (mirror(position) == 0) R.string.quran_sura else R.string.quran_juz2)

  override fun instantiateItem(container: ViewGroup, position: Int): Any {
    val rows = rowsForTab(mirror(position))
    val list = RecyclerView(context)
    list.layoutManager = LinearLayoutManager(context)
    list.adapter = QuranListAdapter(context, list, rows, false).apply {
      setQuranTouchListener(this@QalunIndexAdapter)
    }
    container.addView(list)
    val start = rows.indexOfFirst { it.page == initialPage }.takeIf { it >= 0 }
      ?: rows.indexOfLast { it.page < initialPage }
    list.scrollToPosition(start.coerceAtLeast(0))
    return list
  }

  private fun rowsForTab(tab: Int): Array<QuranRow> {
    val rows = mutableListOf<QuranRow>()
    var surah = 0
    QalunIndex.ajza.forEachIndexed { index, start ->
      val title = context.getString(R.string.juz2_description, QuranUtils.getLocalizedNumber(index + 1))
      rows.add(QuranRow.Builder().withType(QuranRow.HEADER).withText(title).withPage(start).build())
      if (tab == 0) {
        val next = QalunIndex.ajza.getOrNull(index + 1) ?: QalunEdition.COUNT + 1
        while (surah < QalunIndex.surahs.size && QalunIndex.surahs[surah] < next) {
          rows.add(QuranRow.Builder().withSura(surah + 1).withText(names[surah])
            .withMetadata(title).withPage(QalunIndex.surahs[surah]).build())
          surah++
        }
      } else {
        for (i in index * 8 until (index + 1) * 8) {
          val hizb = QuranUtils.getLocalizedNumber(i / 4 + 1)
          val builder = QuranRow.Builder()
            .withText(context.getString(labels[i % 4], hizb))
            .withMetadata(title).withPage(QalunIndex.quarters[i]).withJuzType(types[i % 4])
          if (i % 4 == 0) builder.withJuzOverlayText(hizb)
          rows.add(builder.build())
        }
      }
    }
    return rows.toTypedArray()
  }

  override fun isViewFromObject(view: View, item: Any) = view === item
  override fun destroyItem(container: ViewGroup, position: Int, item: Any) {
    container.removeView(item as View)
  }

  override fun onClick(row: QuranRow, position: Int) = openPage(row.page)
  override fun onLongClick(row: QuranRow, position: Int) = false
}
