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
}
