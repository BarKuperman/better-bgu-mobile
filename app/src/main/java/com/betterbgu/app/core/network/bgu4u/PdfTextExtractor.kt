package com.betterbgu.app.core.network.bgu4u

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Abstraction for extracting logical-order text from BGU Oracle Reports PDF bytes
 * so pure-JVM unit tests can inject deterministic text without Android framework dependencies.
 */
fun interface PdfTextExtractor {
    fun extractText(pdfBytes: ByteArray): String
}

class AndroidPdfBoxTextExtractor(
    private val context: Context,
) : PdfTextExtractor {

    override fun extractText(pdfBytes: ByteArray): String {
        ensureInitialized(context)
        return PDDocument.load(ByteArrayInputStream(pdfBytes)).use { doc ->
            val stripper = PDFTextStripper().apply {
                sortByPosition = true
            }
            stripper.getText(doc)
        }
    }

    companion object {
        private val initialized = AtomicBoolean(false)

        private fun ensureInitialized(context: Context) {
            if (initialized.compareAndSet(false, true)) {
                PDFBoxResourceLoader.init(context.applicationContext)
            }
        }
    }
}
