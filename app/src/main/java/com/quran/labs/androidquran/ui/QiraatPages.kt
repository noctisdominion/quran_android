package com.quran.labs.androidquran.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ProgressBar
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.viewpager.widget.PagerAdapter
import com.quran.labs.androidquran.R
import com.quran.labs.androidquran.util.QuranSettings
import com.quran.labs.androidquran.view.NightModeColorMatrix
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
  private val activeImages = mutableSetOf<StudyImage>()

  fun refreshTheme() {
    activeImages.forEach { it.applyTheme() }
  }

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
    image.applyTheme()
    activeImages.add(image)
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
            book.render(number, (width * 1.5f).toInt().coerceAtMost(1600))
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
    activeImages.remove(frame.getChildAt(0) as StudyImage)
    container.removeView(frame)
  }
}

private class StudyImage(context: Context, private val regions: List<StudyRegion>) :
  AppCompatImageView(context) {
  private val tint = Paint().apply { color = 0x4024b75b }
  private var group: Int? = null
  private var zoom = 1f
  private var offsetX = 0f
  private var offsetY = 0f
  private val transform = Matrix()
  private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
    override fun onScale(detector: ScaleGestureDetector): Boolean {
      zoomTo(zoom * detector.scaleFactor, detector.focusX, detector.focusY)
      return true
    }
  }).apply { isQuickScaleEnabled = false }

  private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
    override fun onDown(e: MotionEvent) = true

    override fun onSingleTapConfirmed(e: MotionEvent) = performClick()

    override fun onDoubleTap(e: MotionEvent): Boolean {
      zoomTo(if (zoom > 1f) 1f else 2f, e.x, e.y)
      return true
    }

    override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
      if (pinch.isInProgress || zoom <= 1f) return false
      offsetX -= distanceX
      offsetY -= distanceY
      updateMatrix()
      return true
    }

    override fun onLongPress(e: MotionEvent) {
      val d = drawable ?: return
      val inverse = Matrix()
      if (!imageMatrix.invert(inverse)) return
      val point = floatArrayOf(e.x, e.y)
      inverse.mapPoints(point)
      val x = point[0] * 750f / d.intrinsicWidth
      val y = point[1] * 1061f / d.intrinsicHeight
      val hit = regions.firstOrNull { it.contains(x, y) } ?: return
      group = hit.group
      performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
      invalidate()
    }
  })

  init {
    scaleType = ScaleType.MATRIX
  }

  fun applyTheme() {
    val settings = QuranSettings.getInstance(context)
    when {
      settings.isNightMode -> {
        val matrix = NightModeColorMatrix.create(settings.pageTextBrightness, settings.nightModeBackgroundBrightness)
        colorFilter = ColorMatrixColorFilter(matrix)
      }
      settings.isLightPage -> clearColorFilter()
      else -> setColorFilter(settings.pageThemeBackgroundColor, PorterDuff.Mode.MULTIPLY)
    }
  }

  fun display(bitmap: Bitmap) {
    setImageBitmap(bitmap)
    resetZoom()
  }

  override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
    super.onSizeChanged(w, h, oldw, oldh)
    resetZoom()
  }

  private fun resetZoom() {
    val d = drawable ?: return
    if (width == 0 || height == 0) return
    zoom = if (width > height) {
      (width.toFloat() * d.intrinsicHeight / (height * d.intrinsicWidth)).coerceIn(1f, 4f)
    } else 1f
    offsetX = 0f
    offsetY = 0f
    updateMatrix()
  }

  private fun zoomTo(target: Float, x: Float, y: Float) {
    val next = target.coerceIn(1f, 4f)
    offsetX = x - (x - offsetX) * next / zoom
    offsetY = y - (y - offsetY) * next / zoom
    zoom = next
    updateMatrix()
  }

  private fun updateMatrix() {
    val d = drawable ?: return
    val scale = minOf(width.toFloat() / d.intrinsicWidth, height.toFloat() / d.intrinsicHeight) * zoom
    fun position(offset: Float, space: Float) = if (space >= 0) space * 0.5f else offset.coerceIn(space, 0f)
    offsetX = position(offsetX, width - scale * d.intrinsicWidth)
    offsetY = position(offsetY, height - scale * d.intrinsicHeight)
    transform.setScale(scale, scale)
    transform.postTranslate(offsetX, offsetY)
    imageMatrix = transform
  }

  // Let the parent pager turn a page only when there is no more image to pan.
  override fun canScrollHorizontally(direction: Int): Boolean {
    val d = drawable ?: return false
    val scale = minOf(width.toFloat() / d.intrinsicWidth, height.toFloat() / d.intrinsicHeight) * zoom
    return if (direction < 0) offsetX < -1f else offsetX + d.intrinsicWidth * scale > width + 1f
  }

  override fun onTouchEvent(event: MotionEvent): Boolean {
    if (event.pointerCount > 1) parent?.requestDisallowInterceptTouchEvent(true)
    pinch.onTouchEvent(event)
    gestures.onTouchEvent(event)
    return true
  }

  override fun performClick(): Boolean = super.performClick()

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
