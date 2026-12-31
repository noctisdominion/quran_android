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
}
