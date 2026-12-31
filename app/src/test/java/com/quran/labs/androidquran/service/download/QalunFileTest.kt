package com.quran.labs.androidquran.service.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class QalunFileTest {
  private val size = QalunFile.BYTES
  private val range = "bytes 1000-${size - 1}/$size"

  @Test fun fullResponseAlwaysStartsOver() {
    assertEquals(0L, QalunFile.writeOffset(200, 0, size, null))
    assertEquals(0L, QalunFile.writeOffset(200, 1000, size, null))
    assertEquals(0L, QalunFile.writeOffset(200, 1000, -1, null))
  }

  @Test fun resumeNeedsTheExactRange() {
    assertEquals(1000L, QalunFile.writeOffset(206, 1000, size - 1000, range))
    assertEquals(1000L, QalunFile.writeOffset(206, 1000, -1, range))
    assertNull(QalunFile.writeOffset(206, 900, size - 1000, range))
    assertNull(QalunFile.writeOffset(206, 1000, size - 1000, null))
    assertNull(QalunFile.writeOffset(206, 1000, size, range))
  }

  @Test fun invalidSizesAndResponsesAreRejected() {
    assertNull(QalunFile.writeOffset(200, 0, size + 1, null))
    assertNull(QalunFile.writeOffset(200, 0, size - 1, null))
    assertNull(QalunFile.writeOffset(404, 0, size, null))
    assertNull(QalunFile.writeOffset(416, size, 0, null))
  }

  @Test fun incompleteFileIsNeverInstalled() {
    val sample = File.createTempFile("qalun", ".part")
    try {
      sample.writeText("partial")
      assertFalse(QalunFile.matches(sample))
    } finally {
      sample.delete()
    }
  }
}
