package com.agroplan

import android.content.Context
import android.net.Uri
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import java.io.IOException

object FarmReportPdf {
    fun write(context: Context, uri: Uri, body: String) {
        val pageWidth = 595
        val pageHeight = 842
        val margin = 42
        val bodyWidth = pageWidth - margin * 2
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(34, 48, 39)
            textSize = 12f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        val layout = StaticLayout.Builder
            .obtain(body, 0, body.length, paint, bodyWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.RTL)
            .setIncludePad(false)
            .build()
        val document = PdfDocument()
        try {
            var firstLine = 0
            var pageNumber = 1
            while (firstLine < layout.lineCount) {
                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
                val page = document.startPage(pageInfo)
                val top = if (pageNumber == 1) 72 else margin
                val availableHeight = pageHeight - top - margin
                var lastLine = firstLine
                while (lastLine < layout.lineCount &&
                    layout.getLineBottom(lastLine) - layout.getLineTop(firstLine) <= availableHeight
                ) {
                    lastLine++
                }
                if (lastLine == firstLine) lastLine++

                val canvas = page.canvas
                canvas.save()
                canvas.translate(margin.toFloat(), (top - layout.getLineTop(firstLine)).toFloat())
                canvas.clipRect(
                    0f,
                    layout.getLineTop(firstLine).toFloat(),
                    bodyWidth.toFloat(),
                    (layout.getLineTop(firstLine) + availableHeight).toFloat()
                )
                layout.draw(canvas)
                canvas.restore()
                val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.GRAY
                    textSize = 9f
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(pageNumber.toString(), pageWidth / 2f, pageHeight - 18f, footerPaint)
                document.finishPage(page)
                firstLine = lastLine
                pageNumber++
            }
            val output = context.contentResolver.openOutputStream(uri, "wt")
                ?: throw IOException("Could not open the selected PDF destination")
            output.use { document.writeTo(it) }
        } finally {
            document.close()
        }
    }
}
