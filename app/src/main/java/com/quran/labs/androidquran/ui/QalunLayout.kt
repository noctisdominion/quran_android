package com.quran.labs.androidquran.ui

/** A spread is identified by its odd, right-hand page. The saved page can be either leaf. */
internal class QalunLayout(val dual: Boolean) {
  private val step = if (dual) 2 else 1
  val count = QalunEdition.COUNT / step

  fun position(page: Int) = QalunEdition.position(page) / step

  fun first(position: Int): Int {
    require(position in 0 until count)
    return 1 + (count - 1 - position) * step
  }

  fun pagesFromLeft(position: Int): List<Int> {
    val right = first(position)
    return if (dual) listOf(right + 1, right) else listOf(right)
  }

  // The artwork follows the leaf, even when the pager shows just one page.
  fun edges(position: Int): QalunEdges {
    val pages = pagesFromLeft(position)
    return QalunEdges(
      leftCover = pages.first() % 2 == 0,
      rightCover = pages.last() % 2 == 1,
      foldBefore = pages.indexOfFirst { it % 2 == 1 }
    )
  }

  fun focusedPage(position: Int, previous: Int): Int =
    if (this.position(previous) == position) previous else first(position)
}

internal data class QalunEdges(val leftCover: Boolean, val rightCover: Boolean, val foldBefore: Int)

/**
 * Blank side margins of the original PDF at a reference width of 1548 pixels.
 * Sampled from all 604 sheets of qalun-v1, with 18 pixels of breathing room
 * outside the outermost ink, including marginal notes and footer ornaments.
 */
internal data class QalunMargins(val left: Int, val right: Int) {
  init {
    require(left >= 0 && right >= 0 && left + right < WIDTH)
  }

  fun fit(width: Int, height: Int, imageWidth: Int, imageHeight: Int): PageFit {
    val unit = imageWidth / WIDTH
    val visibleWidth = imageWidth - (left + right) * unit
    val scale = minOf(width / visibleWidth, height.toFloat() / imageHeight)
    val start = (width - visibleWidth * scale) / 2f - left * unit * scale
    return PageFit(scale, start, (height - imageHeight * scale) / 2f)
  }

  companion object {
    const val WIDTH = 1548f
    val FULL = QalunMargins(0, 0)

    fun parse(lines: List<String>): List<QalunMargins> {
      require(lines.size == QalunEdition.COUNT)
      return lines.mapIndexed { index, row ->
        val (page, left, right) = row.split(' ')
        require(page.toInt() == index + 1)
        QalunMargins(left.toInt(), right.toInt())
      }
    }
  }
}

internal data class PageFit(val scale: Float, val x: Float, val y: Float)
