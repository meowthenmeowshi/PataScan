package com.patascan.core

import com.patascan.core.text.PageText
import com.patascan.core.text.TableReader
import com.patascan.core.text.Word
import org.junit.Assert.assertEquals
import org.junit.Test

class PageTextTest {

    /** One line of words for each string, all starting at the same edge unless [indent] says otherwise. */
    private fun page(vararg lines: String, indent: (Int) -> Float = { 0.1f }) = PageText(
        lines.flatMapIndexed { n, line ->
            line.split(' ').mapIndexed { i, t -> Word(t, indent(n) + i * 0.1f, n * 0.05f, indent(n) + i * 0.1f + 0.08f, n * 0.05f + 0.02f, n, 0) }
        },
        1.414f,
    )

    private fun PageText.starts() = lines().map { it[0].text }

    @Test
    fun numbersOfABanglaListAreMended() {
        val read = page("১। গত সভা", "২। হিসাব", "OL বিবিধ", "81 আলোচনা", "&। সদস্য", "ul প্রতিবেদন", "৭। আদেশ", "vl ক্রয়", ">| বক্তব্য", "Sol বাজেট", "dd ছুটি")
        assertEquals(listOf("১।", "২।", "৩।", "৪।", "৫।", "৬।", "৭।", "৮।", "৯।", "১০।", "১১।"), read.mended().starts())
    }

    @Test
    fun theMarkBehindTheNumberIsKept() {
        assertEquals(listOf("১)", "২)", "৩)", "৪)"), page("১) গত", "২) হিসাব", "৩) বিবিধ", "8) আলোচনা").mended().starts())
    }

    @Test
    fun otherLinesAreLeftAlone() {
        // No list above, an English line, another edge, and a number that does not follow.
        for (p in listOf(
            page("ol বিবিধ", "81 আলোচনা"),
            page("১। গত সভা", "২। হিসাব", "ol friends"),
            page("১। গত সভা", "২। হিসাব", "ol বিবিধ") { if (it == 2) 0.2f else 0.1f },
            page("১। গত সভা", "২। হিসাব", "81 আলোচনা", "PDF ফাইল", "AI ফাইল"),
        )) assertEquals(p, p.mended())
    }

    @Test
    fun imaginedBracketsInNumberColumnsAreDropped() {
        val read = listOf(listOf("SL", "Item"), listOf("1", "Pen (blue)"), listOf("2", "Ink"), listOf("3}", "Cover 5)"), listOf("4", "Paper"), listOf("5)", "Box"))
        assertEquals(listOf("SL", "1", "2", "3", "4", "5"), TableReader.withoutStrayBrackets(read).map { it[0] })
        assertEquals(read.map { it[1] }, TableReader.withoutStrayBrackets(read).map { it[1] })
        val numbered = listOf(listOf("1)", "x"), listOf("2)", "y"), listOf("3", "z"))
        assertEquals(numbered, TableReader.withoutStrayBrackets(numbered))
    }
}
