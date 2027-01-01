package com.quran.labs.androidquran.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.ContextCompat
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
  val layout: QalunLayout,
  private val onFocusPage: (Int) -> Unit,
  private val toggleToolbar: () -> Unit
) : PagerAdapter() {
  private val settings = QuranSettings.getInstance(context)
  private val margins = context.resources.openRawResource(R.raw.qalun_margins).bufferedReader()
    .use { QalunMargins.parse(it.readLines()) }

  private class Leaf(val frame: FrameLayout, val image: StudyImage) {
    var job: Job? = null
  }

  private class Spread(context: Context) : LinearLayout(context) {
    val leaves = mutableListOf<Leaf>()
    private val leftEdge = ImageView(context)
    private val rightEdge = ImageView(context)
    private val line = View(context)
    private val edge = (13 * resources.displayMetrics.density).toInt()

    init {
      orientation = HORIZONTAL
      // Physical book order must be the same in English and Arabic.
      layoutDirection = View.LAYOUT_DIRECTION_LTR
    }

    fun bind(edges: QalunEdges) {
      leftEdge.scaleType = ImageView.ScaleType.FIT_XY
      rightEdge.scaleType = ImageView.ScaleType.FIT_XY
      if (edges.leftCover) addView(leftEdge, edge, -1)
      leaves.forEachIndexed { index, leaf ->
        if (index == edges.foldBefore) addView(line, 1, -1)
        addView(leaf.frame, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
      }
      if (edges.rightCover) addView(rightEdge, edge, -1)
    }

    fun theme(settings: QuranSettings) {
      val night = settings.isNightMode
      leftEdge.setImageResource(if (night) R.drawable.night_left_border else R.drawable.border_left)
      rightEdge.setImageResource(if (night) R.drawable.night_right_border else R.drawable.border_right)
      line.setBackgroundColor(if (night) Color.argb(settings.pageTextBrightness, 255, 255, 255) else Color.BLACK)
      leaves.forEach { it.image.applyTheme() }
    }
  }

  private val active = mutableSetOf<Spread>()

  fun refreshTheme() {
    active.forEach { it.theme(settings) }
  }

  private val regions = context.resources.openRawResource(R.raw.qiraat_pilot).bufferedReader().useLines { lines ->
    lines.map { line -> line.split(' ').map { it.toInt() } }
      .groupBy({ it[0] }, { StudyRegion(it[1], it[2], it[3], it[4], it[5]) })
  }

  override fun getCount() = layout.count
  override fun isViewFromObject(view: View, item: Any) = view === item

  override fun instantiateItem(container: ViewGroup, position: Int): Any {
    val spread = Spread(container.context)
    for (number in layout.pagesFromLeft(position)) {
      spread.leaves.add(createLeaf(container, number))
    }
    spread.bind(layout.edges(position))
    spread.theme(settings)
    active.add(spread)
    container.addView(spread)
    return spread
  }

  private fun createLeaf(container: ViewGroup, number: Int): Leaf {
    val frame = FrameLayout(container.context)
    frame.layoutDirection = View.LAYOUT_DIRECTION_LOCALE
    val trim = if (layout.dual) QalunMargins.FULL else margins[number - 1]
    val image = StudyImage(container.context, regions[number].orEmpty(), trim, number % 2 == 1)
    val leaf = Leaf(frame, image)
    val progress = ProgressBar(container.context)
    image.contentDescription = container.context.getString(R.string.qiraat_page, number, QalunEdition.COUNT)
    image.setOnClickListener {
      onFocusPage(number)
      if (!image.clearHighlight()) toggleToolbar()
    }
    val retry = AppCompatTextView(container.context).apply {
      setText(R.string.qiraat_retry)
      gravity = Gravity.CENTER
      visibility = View.GONE
    }
    frame.addView(image, -1, -1)
    frame.addView(progress, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
    frame.addView(retry, -1, -1)
    fun load() {
      retry.visibility = View.GONE
      progress.visibility = View.VISIBLE
      leaf.job = scope.launch {
        try {
          val width = container.width.takeIf { it > 0 } ?: container.resources.displayMetrics.widthPixels
          val height = container.height.takeIf { it > 0 } ?: container.resources.displayMetrics.heightPixels
          val target = if (layout.dual) minOf(width / 2, (height * 0.71f).toInt()) else width
          val bitmap = withContext(Dispatchers.IO) {
            ensureActive()
            book.render(number, (target * 1.5f).toInt().coerceAtMost(1600))
          }
          ensureActive()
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
    return leaf
  }

  override fun destroyItem(container: ViewGroup, position: Int, item: Any) {
    val spread = item as Spread
    spread.leaves.forEach { it.job?.cancel() }
    active.remove(spread)
    container.removeView(spread)
  }
}

private class StudyImage(
  context: Context,
  private val regions: List<StudyRegion>,
  private val margins: QalunMargins,
  private val foldOnLeft: Boolean
) : AppCompatImageView(context) {
  private var fit = PageFit(1f, 0f, 0f)
  private val paper = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY) }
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
    paper.shader = null
    when {
      settings.isNightMode -> {
        setBackgroundColor(settings.pageThemeBackgroundColor)
        val matrix = NightModeColorMatrix.create(settings.pageTextBrightness, settings.nightModeBackgroundBrightness)
        colorFilter = ColorMatrixColorFilter(matrix)
      }
      settings.isLightPage && !settings.useOldBackground() -> {
        clearColorFilter()
        setBackgroundColor(Color.WHITE)
        // Same stops and direction as QuranDisplayHelper, multiplied into the PDF's white paper.
        if (width > 0) {
          val fold = if (foldOnLeft) 0f else width.toFloat()
          paper.shader = LinearGradient(fold, 0f, width - fold, 0f,
            intArrayOf(0xffdcdad5.toInt(), 0xfffdfdf4.toInt(), Color.WHITE, 0xfffdfbef.toInt()),
            floatArrayOf(0f, 0.18f, 0.48f, 1f), Shader.TileMode.CLAMP)
        }
      }
      else -> {
        val color = if (settings.isLightPage) ContextCompat.getColor(context,
          com.quran.mobile.feature.pagetheme.R.color.page_background) else settings.pageThemeBackgroundColor
        setBackgroundColor(color)
        setColorFilter(color, PorterDuff.Mode.MULTIPLY)
      }
    }
    invalidate()
  }

  fun display(bitmap: Bitmap) {
    setImageBitmap(bitmap)
    resetZoom()
  }

  override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
    super.onSizeChanged(w, h, oldw, oldh)
    applyTheme()
    resetZoom()
  }

  private fun resetZoom() {
    val d = drawable ?: return
    if (width == 0 || height == 0) return
    fit = margins.fit(width, height, d.intrinsicWidth, d.intrinsicHeight)
    zoom = 1f
    offsetX = fit.x
    offsetY = fit.y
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
    val scale = fit.scale * zoom
    fun position(offset: Float, space: Float) = if (space >= 0) space * 0.5f else offset.coerceIn(space, 0f)
    offsetX = if (zoom == 1f) fit.x else position(offsetX, width - scale * d.intrinsicWidth)
    offsetY = if (zoom == 1f) fit.y else position(offsetY, height - scale * d.intrinsicHeight)
    transform.setScale(scale, scale)
    transform.postTranslate(offsetX, offsetY)
    imageMatrix = transform
  }

  // Let the parent pager turn a page only when there is no more image to pan.
  override fun canScrollHorizontally(direction: Int): Boolean {
    if (zoom <= 1f) return false
    val d = drawable ?: return false
    val scale = fit.scale * zoom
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
    if (paper.shader != null) canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paper)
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
