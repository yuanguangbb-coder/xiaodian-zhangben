package com.yuanguangbb.ledger

import com.yuanguangbb.ledger.domain.report.CategoryTotal
import com.yuanguangbb.ledger.domain.report.MonthPoint
import com.yuanguangbb.ledger.domain.report.ReportDocument
import com.yuanguangbb.ledger.domain.report.ReportLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportDocumentTest {

    private fun texts(doc: ReportDocument): List<String> = doc.lines.map { it.text }

    @Test
    fun emptyData_showsPlaceholderAndStillOnePage() {
        val doc = ReportDocument(
            monthLabel = "2026年11月",
            incomeCents = 0,
            expenseCents = 0,
            incomeSlices = emptyList(),
            expenseSlices = emptyList(),
            trend = emptyList(),
        )
        assertFalse(doc.hasData)
        assertTrue(texts(doc).any { it.contains("还没有账单") })
        assertEquals(1, doc.pages.size)
        assertEquals("第 1 / 1 页", doc.pages.single().footer)
    }

    @Test
    fun onlyIncome_hasIncomeSectionNoExpenseSection() {
        val doc = ReportDocument(
            monthLabel = "2026年11月",
            incomeCents = 100_00,
            expenseCents = 0,
            incomeSlices = listOf(CategoryTotal("销售收入", 100_00)),
            expenseSlices = emptyList(),
            trend = emptyList(),
        )
        val all = texts(doc)
        assertTrue(all.any { it == "收入从哪来" })
        assertFalse(all.any { it == "支出花在哪" })
        assertTrue(all.any { it.contains("销售收入") && it.contains("100.00") && it.contains("100%") })
        assertEquals(100_00L, doc.profitCents)
    }

    @Test
    fun onlyExpense_negativeProfitFormattedWithMinus() {
        val doc = ReportDocument(
            monthLabel = "2026年11月",
            incomeCents = 0,
            expenseCents = 250_50,
            incomeSlices = emptyList(),
            expenseSlices = listOf(CategoryTotal("进货", 250_50)),
            trend = emptyList(),
        )
        assertEquals(-250_50L, doc.profitCents)
        assertTrue(texts(doc).any { it == "利润 ¥-250.50" })
        assertTrue(texts(doc).any { it.contains("进货") && it.contains("100%") })
    }

    @Test
    fun categoryPercents_followSharePercentRounding() {
        val doc = ReportDocument(
            monthLabel = "2026年11月",
            incomeCents = 0,
            expenseCents = 300_00,
            incomeSlices = emptyList(),
            expenseSlices = listOf(
                CategoryTotal("进货", 100_00),
                CategoryTotal("房租", 200_00),
            ),
            trend = emptyList(),
        )
        val all = texts(doc)
        // 100/300 向下取整 33%，200/300 取 66%，和报表页进度条口径一致
        assertTrue(all.any { it.contains("进货") && it.contains("33%") })
        assertTrue(all.any { it.contains("房租") && it.contains("66%") })
    }

    @Test
    fun trendLines_includeZeroMonths() {
        val doc = ReportDocument(
            monthLabel = "2026年11月",
            incomeCents = 1_00,
            expenseCents = 0,
            incomeSlices = emptyList(),
            expenseSlices = emptyList(),
            trend = listOf(
                MonthPoint(2026, 10, 0),
                MonthPoint(2026, 11, -5_00),
            ),
        )
        val all = texts(doc)
        assertTrue(all.any { it == "2026年10月 ¥0.00" })
        assertTrue(all.any { it == "2026年11月 ¥-5.00" })
    }

    @Test
    fun paginate_exactlyOnePageStaysOnePage() {
        val lines = (1..10).map { ReportLine("第 $it 行", ReportLine.Kind.ROW) }
        val pages = ReportDocument.paginate(lines, linesPerPage = 10)
        assertEquals(1, pages.size)
        assertEquals(10, pages.single().lines.size)
    }

    @Test
    fun paginate_oneExtraLineSpillsToSecondPage() {
        val lines = (1..11).map { ReportLine("第 $it 行", ReportLine.Kind.ROW) }
        val pages = ReportDocument.paginate(lines, linesPerPage = 10)
        assertEquals(2, pages.size)
        assertEquals(1, pages[1].lines.size)
        assertEquals("第 2 / 2 页", pages[1].footer)
    }

    @Test
    fun paginate_emptyLinesStillOnePageAndBadPageSizeFallsBack() {
        assertEquals(1, ReportDocument.paginate(emptyList()).size)
        val lines = (1..5).map { ReportLine("行 $it", ReportLine.Kind.ROW) }
        assertEquals(1, ReportDocument.paginate(lines, linesPerPage = 0).size)
    }

    @Test
    fun fileName_fromMonthLabel() {
        assertEquals("小店账本-2026-11.pdf", ReportDocument.fileNameFor("2026年11月"))
        assertEquals("小店账本-2026-1.pdf", ReportDocument.fileNameFor("2026年1月"))
        assertEquals("小店账本.pdf", ReportDocument.fileNameFor(""))
    }
}
