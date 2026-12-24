package com.yuanguangbb.ledger.data.report

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.yuanguangbb.ledger.domain.report.ReportDocument
import com.yuanguangbb.ledger.domain.report.ReportLine
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * 把 [ReportDocument] 画成 PDF 文件：用系统自带 [PdfDocument]，不引第三方库。
 *
 * 文件写到应用缓存 `cacheDir/reports/`，通过 FileProvider 分享出去；
 * 缓存目录可被系统回收，所以这里不做长期保存，分享前现导即可。
 */
class PdfReportExporter(private val context: Context) {

    /** 生成 PDF 并返回文件；失败抛 [IOException]，由界面提示用户。 */
    @Throws(IOException::class)
    fun export(document: ReportDocument): File {
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val file = File(dir, document.fileName)

        val pdf = PdfDocument()
        try {
            document.pages.forEachIndexed { index, page ->
                val pageInfo = PdfDocument.PageInfo
                    .Builder(PAGE_WIDTH, PAGE_HEIGHT, index + 1)
                    .create()
                val pdfPage = pdf.startPage(pageInfo)
                drawPage(pdfPage.canvas, page.lines, page.footer)
                pdf.finishPage(pdfPage)
            }
            FileOutputStream(file).use { out -> pdf.writeTo(out) }
        } finally {
            pdf.close()
        }
        return file
    }

    private fun drawPage(canvas: android.graphics.Canvas, lines: List<ReportLine>, footer: String) {
        var y = MARGIN_TOP.toFloat()
        lines.forEach { line ->
            val paint = paintFor(line.kind)
            if (line.kind == ReportLine.Kind.SECTION) y += SECTION_GAP
            if (line.kind != ReportLine.Kind.BLANK) {
                canvas.drawText(line.text, MARGIN_X.toFloat(), y, paint)
            }
            y += paint.textSize + LINE_GAP
        }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 10f
            color = GRAY
        }
        canvas.drawText(footer, MARGIN_X.toFloat(), (PAGE_HEIGHT - 32).toFloat(), footerPaint)
        val appPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 10f
            color = GRAY
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("小店账本", (PAGE_WIDTH - MARGIN_X).toFloat(), (PAGE_HEIGHT - 32).toFloat(), appPaint)
    }

    private fun paintFor(kind: ReportLine.Kind): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = BLACK
        when (kind) {
            ReportLine.Kind.TITLE -> {
                textSize = 22f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            ReportLine.Kind.SUMMARY -> {
                textSize = 15f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            ReportLine.Kind.SECTION -> {
                textSize = 16f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            ReportLine.Kind.ROW -> textSize = 13f
            ReportLine.Kind.NOTE -> {
                textSize = 11f
                color = GRAY
            }
            ReportLine.Kind.BLANK -> textSize = 8f
        }
    }

    private companion object {
        // A4 @ 72dpi
        const val PAGE_WIDTH = 595
        const val PAGE_HEIGHT = 842
        const val MARGIN_X = 48
        const val MARGIN_TOP = 64
        const val LINE_GAP = 8f
        const val SECTION_GAP = 10f
        const val BLACK = 0xFF212121.toInt()
        const val GRAY = 0xFF757575.toInt()
    }
}
