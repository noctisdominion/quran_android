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
}
