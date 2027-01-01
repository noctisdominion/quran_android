package com.quran.labs.androidquran.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QalunEditionTest {
  @Test fun printedPagesAndRightToLeftPositionsAreInverses() {
    assertEquals(603, QalunEdition.position(1))
    assertEquals(0, QalunEdition.position(604))
    for (n in 1..604) {
      assertEquals(n, QalunEdition.page(QalunEdition.position(n)))
      assertEquals(n + 1, QalunEdition.pdfIndex(n))
    }
  }

  @Test fun coversAndAppendicesAreOutsideTheReader() {
    assertTrue(runCatching { QalunEdition.pdfIndex(0) }.isFailure)
    assertTrue(runCatching { QalunEdition.pdfIndex(605) }.isFailure)
    assertTrue(runCatching { QalunEdition.page(604) }.isFailure)
  }

  @Test fun sharedEdgesHaveOnlyOneOwner() {
    val first = StudyRegion(1, 10, 5, 20, 50)
    val second = StudyRegion(2, 30, 5, 20, 50)
    assertFalse(first.contains(30f, 10f))
    assertTrue(second.contains(30f, 10f))
    assertFalse(second.contains(30f, 55f))
  }

  @Test fun onlineRequestsMustReturnExactlyOnePage() {
    val page = QalunRange(1, 37, 3, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
    assertEquals("bytes=37-39", page.range)
    assertTrue(page.accepts(206, "bytes 37-39/500", 3))
    assertFalse(page.accepts(200, null, 500))
    assertFalse(page.accepts(206, "bytes 37-39/500", 4))
    assertFalse(page.accepts(206, "bytes 40-42/500", 3))
    assertTrue(page.verify("abc".toByteArray()))
    assertFalse(page.verify("abd".toByteArray()))
    assertFalse(page.verify("ab".toByteArray()))
  }

  @Test fun allOnlinePagesHaveDistinctOrderedRanges() {
    val pages = java.io.File("src/main/res/raw/qalun_stream.txt").readLines().map { QalunRange.parse(it) }
    assertEquals(QalunEdition.COUNT, pages.size)
    assertEquals(pages.size, pages.map { it.sha256 }.toSet().size)
    pages.forEachIndexed { i, page ->
      assertEquals(i + 1, page.page)
      if (i > 0) assertTrue(pages[i - 1].end < page.start)
    }
  }

  @Test fun surahJumpsFollowTheOpeningTextIncludingSharedPages() {
    val starts = QalunIndex.surahs
    assertEquals(114, starts.size)
    assertEquals(starts.sorted(), starts)
    assertEquals(listOf(1, 2, 50, 77), starts.take(4))
    assertEquals(591, starts[86])
    assertEquals(listOf(604, 604, 604), starts.takeLast(3))
    assertTrue(starts.all { it in 1..QalunEdition.COUNT })
  }

  @Test fun juzAndQuarterJumpsUseQalunMargins() {
    val starts = QalunIndex.quarters
    assertEquals(240, starts.size)
    assertTrue(starts.zipWithNext().all { (a, b) -> a < b })
    assertEquals(listOf(582, 585, 587, 589, 591, 594, 596, 600), starts.takeLast(8))
    assertEquals(listOf(
      1, 22, 42, 62, 82, 102, 121, 142, 162, 182, 201, 222, 242, 262, 282,
      302, 322, 342, 362, 382, 402, 422, 442, 462, 482, 502, 522, 542, 562, 582
    ), QalunIndex.ajza)
    QalunIndex.ajza.forEachIndexed { index, start ->
      assertEquals(index + 1, QalunIndex.juzForPage(start))
      if (start > 1) assertEquals(index, QalunIndex.juzForPage(start - 1))
    }
    assertEquals(30, QalunIndex.juzForPage(QalunEdition.COUNT))
  }

  @Test fun readerTitlesFollowTheQalunPageAndIncludeSharedSurahStarts() {
    assertEquals(1..1, QalunIndex.surahsForPage(1))
    assertEquals(2..2, QalunIndex.surahsForPage(49))
    assertEquals(3..3, QalunIndex.surahsForPage(50))
    assertEquals(86..87, QalunIndex.surahsForPage(591))
    assertEquals(112..114, QalunIndex.surahsForPage(604))
    for (page in 1..QalunEdition.COUNT) {
      val range = QalunIndex.surahsForPage(page)
      assertTrue(!range.isEmpty() && range.first >= 1 && range.last <= 114)
      assertTrue(range.all { QalunIndex.surahs[it - 1] <= page })
    }
  }

  @Test fun surahQueriesAllowArabicMarksAndTransliteration() {
    assertEquals(QalunIndex.searchKey("الفاتحة"), QalunIndex.searchKey("الفَاتِحَةِ"))
    assertEquals(QalunIndex.searchKey("الاعلى"), QalunIndex.searchKey("الأَعۡلَىٰ"))
    assertEquals("alfatihah", QalunIndex.searchKey("Al-Fātihah"))
    assertEquals("alala", QalunIndex.searchKey("Al-Aʿlā"))
    assertEquals(114, QalunIndex.searchKey(" ١١٤ ").toInt())
  }

  @Test fun dualPageOrderAndRotationPreserveBothSides() {
    val spreads = QalunLayout(true)
    val single = QalunLayout(false)
    assertEquals(302, spreads.count)
    assertEquals(604, single.count)
    assertEquals(listOf(2, 1), spreads.pagesFromLeft(301))
    assertEquals(listOf(78, 77), spreads.pagesFromLeft(263))
    assertEquals(listOf(604, 603), spreads.pagesFromLeft(0))
    for (page in 1..604) {
      val position = spreads.position(page)
      val fromLeft = spreads.pagesFromLeft(position)
      assertEquals(page, fromLeft[page % 2])
      val focused = spreads.focusedPage(position, page)
      assertEquals(page, focused)
      assertEquals(listOf(page), single.pagesFromLeft(single.position(focused)))
      if (position > 0) assertEquals(fromLeft.last() + 2, spreads.focusedPage(position - 1, page))
    }
  }

  @Test fun portraitTrimsOnlyTheMeasuredBlankMargins() {
    val raw = java.io.File("src/main/res/raw/qalun_margins.txt").readLines()
    val all = QalunMargins.parse(raw)
    assertEquals(604, all.size)
    assertEquals(QalunMargins(77, 277), all[2])
    assertEquals(0, all[600].right)
    all.forEach { margins ->
      val fit = margins.fit(1080, 2400, 1548, 2189)
      assertEquals(0f, fit.x + margins.left * fit.scale, 0.01f)
      assertEquals(1080f, fit.x + (1548 - margins.right) * fit.scale, 0.01f)
      assertTrue(fit.y >= 0 && fit.y + 2189 * fit.scale <= 2400.01f)
    }
  }

  @Test fun landscapeFitsTheWholePrintedSheetWithoutStretching() {
    for (width in listOf(470, 766, 1168)) {
      val fit = QalunMargins.FULL.fit(width, 1080, 1548, 2189)
      assertTrue(fit.x >= -0.01f && fit.y >= -0.01f)
      assertEquals(width.toFloat(), 2 * fit.x + 1548 * fit.scale, 0.01f)
      assertEquals(1080f, 2 * fit.y + 2189 * fit.scale, 0.01f)
    }
  }

  @Test fun facingPagesAndOutsideEdgesAreIndependentOfOrientation() {
    val single = QalunLayout(false)
    val dual = QalunLayout(true)
    for (right in 1..603 step 2) {
      val odd = single.edges(single.position(right))
      val even = single.edges(single.position(right + 1))
      assertEquals(QalunEdges(false, true, 0), odd)
      assertEquals(QalunEdges(true, false, -1), even)
      assertEquals(QalunEdges(true, true, 1), dual.edges(dual.position(right)))
      // Two outside edges meet between spreads. Facing pages share one thin line.
      if (right > 1) assertTrue(odd.rightCover && single.edges(single.position(right - 1)).leftCover)
      assertFalse(even.rightCover || odd.leftCover)
    }
  }

  @Test fun aStoredReadingMethodNeverReopensTheFirstUsePrompt() {
    assertEquals(MushafSource.ASK, MushafSource.resolve(null, false))
    assertEquals(MushafSource.OFFLINE, MushafSource.resolve(null, true))
    assertEquals(MushafSource.ONLINE, MushafSource.resolve(true, false))
    assertEquals(MushafSource.ONLINE, MushafSource.resolve(true, true))
    assertEquals(MushafSource.OFFLINE, MushafSource.resolve(false, true))
    assertEquals(MushafSource.NEEDS_FILE, MushafSource.resolve(false, false))
  }
}
