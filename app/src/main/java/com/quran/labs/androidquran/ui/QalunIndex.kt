package com.quran.labs.androidquran.ui

/**
 * Printed pages of the qalun-v1 PDF, before the two-page PDF offset.
 * Each surah points at its opening text, even when the title is on the preceding page.
 * Each line of quarter starts is one juz. The margin markers for juz 7 and 11
 * occur on pages 121 and 201, before the running header changes.
 */
internal object QalunIndex {
  val surahs = listOf(
    1, 2, 50, 77, 106, 128, 151, 177, 187, 208, 221, 235,
    249, 255, 262, 267, 282, 293, 305, 312, 322, 332, 342, 350,
    359, 367, 377, 385, 396, 404, 411, 415, 418, 428, 434, 440,
    446, 453, 458, 467, 477, 483, 489, 496, 499, 502, 507, 511,
    515, 518, 520, 523, 526, 528, 531, 534, 537, 542, 545, 549,
    551, 553, 554, 556, 558, 560, 562, 564, 566, 568, 570, 572,
    574, 575, 577, 578, 580, 582, 583, 585, 586, 587, 587, 589,
    590, 591, 591, 592, 593, 594, 595, 595, 596, 596, 597, 597,
    598, 598, 599, 599, 600, 600, 601, 601, 601, 602, 602, 602,
    603, 603, 603, 604, 604, 604
  )

  val quarters = listOf(
    1, 5, 7, 9, 11, 14, 17, 19,
    22, 24, 27, 29, 32, 34, 37, 39,
    42, 44, 46, 49, 51, 54, 56, 59,
    62, 64, 67, 69, 72, 74, 77, 79,
    82, 84, 87, 89, 92, 94, 97, 100,
    102, 104, 106, 109, 112, 114, 117, 119,
    121, 124, 126, 129, 132, 134, 137, 140,
    142, 144, 146, 148, 151, 154, 156, 158,
    162, 164, 167, 170, 173, 175, 177, 179,
    182, 184, 187, 189, 192, 194, 196, 199,
    201, 204, 206, 209, 212, 214, 217, 219,
    222, 224, 226, 228, 231, 233, 236, 238,
    242, 244, 247, 249, 252, 254, 256, 259,
    262, 264, 267, 270, 272, 275, 277, 280,
    282, 284, 287, 289, 292, 295, 297, 299,
    302, 304, 306, 309, 312, 315, 317, 319,
    322, 324, 326, 329, 332, 334, 336, 339,
    342, 344, 347, 350, 352, 354, 356, 359,
    362, 364, 367, 369, 371, 374, 377, 379,
    382, 384, 386, 389, 392, 394, 396, 399,
    402, 404, 407, 410, 413, 415, 418, 420,
    422, 425, 426, 429, 431, 433, 436, 439,
    442, 444, 446, 449, 451, 454, 456, 459,
    462, 464, 467, 469, 472, 474, 477, 479,
    482, 484, 486, 488, 491, 493, 496, 499,
    502, 505, 507, 510, 513, 515, 517, 519,
    522, 524, 526, 529, 531, 534, 536, 539,
    542, 544, 547, 550, 553, 554, 558, 560,
    562, 564, 566, 569, 572, 575, 577, 579,
    582, 585, 587, 589, 591, 594, 596, 600
  )

  val ajza = quarters.filterIndexed { i, _ -> i % 8 == 0 }

  fun juzForPage(page: Int): Int = ajza.count { it <= page }

  // Several short surahs share a sheet. Keep all their names in reading order.
  fun surahsForPage(page: Int): IntRange {
    require(page in 1..QalunEdition.COUNT)
    val last = surahs.indexOfLast { it <= page } + 1
    val first = surahs.indexOf(page) + 1
    return (if (first == 0) last else first)..last
  }

  fun searchKey(text: String): String =
    java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD)
      .lowercase().filter { it.isLetterOrDigit() && it != 'ـ' && it != 'ʿ' && it != 'ʾ' }
      .replace('ى', 'ي').replace('ٱ', 'ا')
}
