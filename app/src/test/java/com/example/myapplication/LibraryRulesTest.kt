package com.example.myapplication

import org.junit.Assert.*
import org.junit.Test

class LibraryRulesTest {
    @Test fun numericOrderIgnoresLetters() {
        val result = listOf("gggxy 7.pdf", "jdnc 6.pdf", "aaa 10.pdf", "zzz 2.pdf")
            .sortedWith(LibraryRules::compareNumbers)
        assertEquals(listOf("zzz 2.pdf", "jdnc 6.pdf", "gggxy 7.pdf", "aaa 10.pdf"), result)
    }
    @Test fun handlesArabicDigitsHugeNumbersAndMultipleParts() {
        assertTrue(LibraryRules.compareNumbers("b ٦.pdf", "a ٧.pdf") < 0)
        assertTrue(LibraryRules.compareNumbers("b ۲.pdf", "a ۱۰.pdf") < 0)
        assertTrue(LibraryRules.compareNumbers("v 2 c 9", "v 2 c 10") < 0)
        assertTrue(LibraryRules.compareNumbers("a 999999999999999999999", "b 1000000000000000000000") < 0)
        assertTrue(LibraryRules.compareNumbers("chapter 2", "cover") < 0)
    }
    @Test fun namesRemoveNumbersAndExtension() {
        assertEquals("مانكا", LibraryRules.name("مانكا_١٢.PDF"))
        assertEquals("New collection", LibraryRules.name("001.pdf"))
        assertEquals("Soul Book", LibraryRules.name("Soul-Book 06.pdf"))
    }
    @Test fun progressCountsViewedPagesInsteadOfFurthestPage() {
        val book = Book("test", "book", pages = 100, page = 99, seen = setOf(0, 99))
        assertEquals(.02f, book.progress, .0001f)
    }
    @Test fun splitOnlyLandscapeAndPreserveSourceIndices() {
        val shapes = listOf(PageShape(600, 900), PageShape(1200, 800), PageShape(500, 700))
        val pages = displayPages(shapes, SpreadMode.SPLIT)
        assertEquals(listOf(0, 1, 1, 2), pages.map { it.source })
        assertEquals(listOf(0, 0, 1, 0), pages.map { it.part })
        assertEquals(600, pages[1].width)
        assertEquals(800, pages[1].height)
        val rotated = displayPages(shapes, SpreadMode.ROTATE)
        assertEquals(800, rotated[1].width)
        assertEquals(1200, rotated[1].height)
        assertFalse(rotated[0].rotate)
    }
}
