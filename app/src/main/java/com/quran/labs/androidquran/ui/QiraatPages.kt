package com.quran.labs.androidquran.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ProgressBar
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.viewpager.widget.PagerAdapter
import com.quran.labs.androidquran.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class QiraatPages(
  private val book: StudyDocument,
  private val scope: CoroutineScope,
  context: Context,
  private val toggleToolbar: () -> Unit
) : PagerAdapter() {
  private val regions = context.resources.openRawResource(R.raw.qiraat_pilot).bufferedReader().useLines { lines ->
    lines.map { line -> line.split(' ').map { it.toInt() } }
      .groupBy({ it[0] }, { StudyRegion(it[1], it[2], it[3], it[4], it[5]) })
  }

  override fun getCount() = QalunEdition.COUNT
  override fun isViewFromObject(view: View, item: Any) = view === item

  override fun instantiateItem(container: ViewGroup, position: Int): Any {
    val number = QalunEdition.page(position)
    val frame = FrameLayout(container.context)
    val progress = ProgressBar(container.context)
    val image = StudyImage(container.context, regions[number].orEmpty())
    image.contentDescription = container.context.getString(R.string.qiraat_page, number, count)
    image.setOnClickListener { if (!image.clearHighlight()) toggleToolbar() }
    val retry = AppCompatTextView(container.context).apply {
      setText(R.string.qiraat_retry)
      gravity = Gravity.CENTER
      visibility = View.GONE
    }
    frame.addView(image, -1, -1)
    frame.addView(progress, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
    frame.addView(retry, -1, -1)
    container.addView(frame)
    fun load() {
      retry.visibility = View.GONE
      progress.visibility = View.VISIBLE
      frame.tag = scope.launch {
        try {
          val width = container.width.takeIf { it > 0 } ?: container.resources.displayMetrics.widthPixels
          val bitmap = withContext(Dispatchers.IO) {
            ensureActive()
            book.render(number, width)
          }
          image.display(bitmap)
        } catch (e: CancellationException) {
          throw e
        } catch (_: Exception) {
          retry.visibility = View.VISIBLE
        } finally {
          progress.visibility = View.GONE
        }
      }
    }
    retry.setOnClickListener { load() }
    load()
    return frame
  }

  override fun destroyItem(container: ViewGroup, position: Int, item: Any) {
    val frame = item as FrameLayout
    (frame.tag as? Job)?.cancel()
    container.removeView(frame)
  }
}

private class StudyImage(context: Context, private val regions: List<StudyRegion>) :
  AppCompatImageView(context) {
  private val tint = Paint().apply { color = 0x4024b75b }
  private var group: Int? = null
  private var xDown = 0f
  private var yDown = 0f

  init {
    scaleType = ScaleType.FIT_CENTER
    if (regions.isNotEmpty()) setOnLongClickListener {
      val d = drawable ?: return@setOnLongClickListener false
      val inverse = android.graphics.Matrix()
      if (!imageMatrix.invert(inverse)) return@setOnLongClickListener false
      val point = floatArrayOf(xDown, yDown)
      inverse.mapPoints(point)
      val x = point[0] * 750f / d.intrinsicWidth
      val y = point[1] * 1061f / d.intrinsicHeight
      val hit = regions.firstOrNull { it.contains(x, y) } ?: return@setOnLongClickListener false
      group = hit.group
      invalidate()
      true
    }
  }

  fun display(bitmap: Bitmap) {
    setImageBitmap(bitmap)
  }

  override fun onTouchEvent(event: MotionEvent): Boolean {
    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
      xDown = event.x
      yDown = event.y
    }
    return super.onTouchEvent(event)
  }

  fun clearHighlight(): Boolean {
    if (group == null) return false
    group = null
    invalidate()
    return true
  }

  override fun onDraw(canvas: Canvas) {
    super.onDraw(canvas)
    val d = drawable ?: return
    val selected = group ?: return
    val save = canvas.save()
    canvas.concat(imageMatrix)
    canvas.scale(d.intrinsicWidth / 750f, d.intrinsicHeight / 1061f)
    for (r in regions) if (r.group == selected) {
      canvas.drawRoundRect(r.x.toFloat(), r.y.toFloat(), (r.x + r.width).toFloat(),
        (r.y + r.height).toFloat(), 4f, 4f, tint)
    }
    canvas.restoreToCount(save)
  }
}
