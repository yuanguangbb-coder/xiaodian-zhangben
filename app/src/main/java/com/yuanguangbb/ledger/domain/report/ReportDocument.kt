package com.yuanguangbb.ledger.domain.report

import com.yuanguangbb.ledger.domain.formatCents

/** PDF 报表里的一行。渲染层（PdfReportExporter）只按 [kind] 决定字号/粗细，不再做业务计算。 */
data class ReportLine(val text: String, val kind: Kind) {
    enum class Kind { TITLE, SUMMARY, SECTION, ROW, NOTE, BLANK }
}

/** 分好页的报表文档：一页就是一列行，页脚文案也在这里算好，渲染层不用再算页数。 */
data class ReportPage(
    val number: Int,
    val totalPages: Int,
    val lines: List<ReportLine>,
) {
    val footer: String get() = "第 $number / $totalPages 页"
}

/**
 * 与 Android 无关的月度报表文档模型：汇总、分类占比、近 6 个月趋势、分页。
 *
 * 金额一律收「分」（Long），格式化走 [formatCents]，和界面、文本分享保持同一口径。
 * 占比复用 [ReportMath.sharePercent]，与报表页进度条显示的百分比一致。
 */
data class ReportDocument(
    val monthLabel: String,
    val incomeCents: Long,
    val expenseCents: Long,
    val incomeSlices: List<CategoryTotal>,
    val expenseSlices: List<CategoryTotal>,
    val trend: List<MonthPoint>,
    val linesPerPage: Int = DEFAULT_LINES_PER_PAGE,
) {
    val profitCents: Long get() = incomeCents - expenseCents
    val hasData: Boolean get() = incomeCents > 0 || expenseCents > 0

    /** 全部内容行（未分页），顺序就是 PDF 里的阅读顺序。 */
    val lines: List<ReportLine> by lazy { buildLines() }

    /** 按 [linesPerPage] 切页；内容为空也保证至少一页。 */
    val pages: List<ReportPage> by lazy { paginate(lines, linesPerPage) }

    /** 分享/保存用的文件名，如「小店账本-2026-11.pdf」；月份标签异常时退回不带月份的名字。 */
    val fileName: String get() = fileNameFor(monthLabel)

    private fun buildLines(): List<ReportLine> {
        val out = ArrayList<ReportLine>()
        out += ReportLine("小店账本 $monthLabel", ReportLine.Kind.TITLE)
        out += ReportLine("收入 ¥${formatCents(incomeCents)}", ReportLine.Kind.SUMMARY)
        out += ReportLine("支出 ¥${formatCents(expenseCents)}", ReportLine.Kind.SUMMARY)
        out += ReportLine("利润 ¥${formatCents(profitCents)}", ReportLine.Kind.SUMMARY)
        out += ReportLine("", ReportLine.Kind.BLANK)

        if (!hasData) {
            out += ReportLine("这个月还没有账单。", ReportLine.Kind.ROW)
            out += ReportLine("记几笔之后再导出，这里会有分类占比和近 6 个月的走势。", ReportLine.Kind.NOTE)
        }

        if (expenseSlices.isNotEmpty()) {
            out += ReportLine("支出花在哪", ReportLine.Kind.SECTION)
            expenseSlices.forEachIndexed { index, slice ->
                val percent = ReportMath.sharePercent(slice.cents, expenseCents)
                out += ReportLine(
                    "${index + 1}. ${slice.name} ¥${formatCents(slice.cents)}（$percent%）",
                    ReportLine.Kind.ROW,
                )
            }
            out += ReportLine("", ReportLine.Kind.BLANK)
        }

        if (incomeSlices.isNotEmpty()) {
            out += ReportLine("收入从哪来", ReportLine.Kind.SECTION)
            incomeSlices.forEachIndexed { index, slice ->
                val percent = ReportMath.sharePercent(slice.cents, incomeCents)
                out += ReportLine(
                    "${index + 1}. ${slice.name} ¥${formatCents(slice.cents)}（$percent%）",
                    ReportLine.Kind.ROW,
                )
            }
            out += ReportLine("", ReportLine.Kind.BLANK)
        }

        if (trend.isNotEmpty()) {
            out += ReportLine("近 6 个月利润", ReportLine.Kind.SECTION)
            trend.forEach { point ->
                out += ReportLine(
                    "${point.year}年${point.month}月 ¥${formatCents(point.profitCents)}",
                    ReportLine.Kind.ROW,
                )
            }
            out += ReportLine("", ReportLine.Kind.BLANK)
        }

        out += ReportLine("按记账数据统计，赊出去的账在记赊账那天算收入。", ReportLine.Kind.NOTE)
        out += ReportLine("本报表由小店账本自动生成，金额为记账汇总，仅供对账参考。", ReportLine.Kind.NOTE)
        return out
    }

    companion object {
        /** A4 页面在导出器的边距/行距下，一页大约能放下的行数。 */
        const val DEFAULT_LINES_PER_PAGE = 34

        /** 按固定行数分页；[linesPerPage] 非正数时按默认值处理，空内容也返回一页。 */
        fun paginate(lines: List<ReportLine>, linesPerPage: Int = DEFAULT_LINES_PER_PAGE): List<ReportPage> {
            val perPage = if (linesPerPage > 0) linesPerPage else DEFAULT_LINES_PER_PAGE
            val chunks = if (lines.isEmpty()) listOf(emptyList()) else lines.chunked(perPage)
            return chunks.mapIndexed { index, chunk ->
                ReportPage(number = index + 1, totalPages = chunks.size, lines = chunk)
            }
        }

        /** 「2026年11月」->「小店账本-2026-11.pdf」；识别不出年月就只用标题。 */
        fun fileNameFor(monthLabel: String): String {
            val digits = monthLabel.filter { it.isDigit() || it == '年' || it == '月' }
                .replace("年", "-")
                .removeSuffix("月")
            return if (digits.count { it.isDigit() } >= 5) "小店账本-$digits.pdf" else "小店账本.pdf"
        }
    }
}
