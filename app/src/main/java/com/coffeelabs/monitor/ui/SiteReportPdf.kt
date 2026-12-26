package com.coffeelabs.monitor.ui

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.coffeelabs.monitor.data.SiteLogic
import com.coffeelabs.monitor.data.SiteReport
import java.io.OutputStream

/**
 * Desenha o relatório da ficha do site em PDF (1.20.0), com o PdfDocument do próprio Android (sem biblioteca nova).
 * Página A4, quebra as linhas longas e abre página nova quando acaba o espaço. Nada sai do celular: o arquivo vai
 * para onde você escolher no seletor do Android.
 */
object SiteReportPdf {
    private const val W = 595 // A4 em pontos
    private const val H = 842
    private const val M = 44

    fun write(out: OutputStream, f: SiteLogic.Ficha, now: Long = System.currentTimeMillis()) =
        writeLines(out, SiteReport.lines(f, now), "relatório de ${f.host}")

    /** Qualquer relatório em linhas (1.29.0: também o Raio-X por dentro). [footerTitle] vai no rodapé de cada página. */
    fun writeLines(out: OutputStream, lines: List<SiteReport.Line>, footerTitle: String) {
        val doc = PdfDocument()
        var pageNo = 0
        var page: PdfDocument.Page? = null
        var y = 0f
        fun newPage() {
            page?.let { p -> footer(p, pageNo, footerTitle); doc.finishPage(p) }
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create())
            y = M.toFloat()
        }
        newPage()
        for (line in lines) {
            val paint = paintFor(line.style)
            val indent = if (line.style == SiteReport.Style.ITEM || line.style == SiteReport.Style.BAD || line.style == SiteReport.Style.WARN) 10 else 0
            val text = if (indent > 0) "• ${line.text}" else line.text
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, W - 2 * M - indent)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(2f, 1f).build()
            val before = when (line.style) { SiteReport.Style.H -> 14f; SiteReport.Style.TITLE -> 0f; else -> 3f }
            if (y + before + layout.height > H - M - 20) newPage() else y += before
            val c = page!!.canvas
            c.save(); c.translate((M + indent).toFloat(), y); layout.draw(c); c.restore()
            y += layout.height
            if (line.style == SiteReport.Style.TITLE) y += 4f
        }
        page?.let { p -> footer(p, pageNo, footerTitle); doc.finishPage(p) }
        try { doc.writeTo(out) } finally { doc.close() }
    }

    private fun footer(p: PdfDocument.Page, n: Int, title: String) {
        val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply { textSize = 8f; color = Color.GRAY }
        p.canvas.drawText("Hélio · $title · página $n", M.toFloat(), (H - M / 2).toFloat(), paint)
    }

    private fun paintFor(s: SiteReport.Style) = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
        when (s) {
            SiteReport.Style.TITLE -> { textSize = 20f; typeface = Typeface.DEFAULT_BOLD; color = Color.rgb(20, 20, 24) }
            SiteReport.Style.SUB -> { textSize = 9.5f; color = Color.rgb(90, 90, 100) }
            SiteReport.Style.H -> { textSize = 13f; typeface = Typeface.DEFAULT_BOLD; color = Color.rgb(20, 20, 24) }
            SiteReport.Style.P, SiteReport.Style.ITEM -> { textSize = 10f; color = Color.rgb(30, 30, 36) }
            SiteReport.Style.BAD -> { textSize = 10f; typeface = Typeface.DEFAULT_BOLD; color = Color.rgb(176, 32, 32) }
            SiteReport.Style.WARN -> { textSize = 10f; color = Color.rgb(160, 96, 0) }
            SiteReport.Style.SMALL -> { textSize = 8.5f; color = Color.rgb(100, 100, 110) }
        }
    }
}
