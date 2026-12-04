package de.hko.kochbuch.importer

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import de.hko.kochbuch.data.RecipeDraft
import de.hko.kochbuch.domain.OcrRecipeParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Liest ein Rezept aus einer PDF:
 * - PDFs mit Text (z. B. aus CookBook, Chefkoch, Browser-Druck): Text direkt auslesen
 * - eingescannte PDFs: Seiten als Bild rendern und Texterkennung
 * Das größte eingebettete Foto wird als Rezeptbild übernommen.
 */
class PdfImporter(
    private val context: Context,
    private val ocr: OcrScanner,
    private val ai: AiClient,
) {
    init {
        PDFBoxResourceLoader.init(context.applicationContext)
    }

    suspend fun import(pdf: Uri, useAi: Boolean, categories: List<String>): RecipeDraft {
        val (text, image) = withContext(Dispatchers.IO) { readPdf(pdf) }
        val hasText = text.count { it.isLetter() } >= 80

        val draft = when {
            hasText && useAi -> ai.recipeFromText(text, categories)
            hasText -> OcrRecipeParser.parseText(text).toDraft()
            else -> {
                val pages = PdfPages.render(context, pdf)
                if (useAi) ai.recipeFromImages(pages, categories) else ocr.scan(pages)
            }
        }
        val title = draft.title.ifBlank { fileName(pdf)?.substringBeforeLast('.').orEmpty() }
        return draft.copy(title = title, imageUri = image ?: draft.imageUri)
    }

    private fun readPdf(pdf: Uri): Pair<String, Uri?> {
        val input = context.contentResolver.openInputStream(pdf)
            ?: throw IOException("PDF konnte nicht geöffnet werden")
        return input.use { stream ->
            val doc = try {
                PDDocument.load(stream)
            } catch (e: Exception) {
                throw IOException("PDF konnte nicht gelesen werden (${e.message})")
            }
            doc.use { d ->
                val text = runCatching {
                    val stripper = PDFTextStripper()
                    stripper.setAddMoreFormatting(true)
                    stripper.setParagraphStart("\n") // Absätze als Leerzeilen
                    stripper.startPage = 1
                    stripper.endPage = minOf(d.numberOfPages, PdfPages.MAX_PAGES)
                    stripper.getText(d)
                }.getOrDefault("")
                text to runCatching { largestImage(d) }.getOrNull()
            }
        }
    }

    /** Sucht das größte Foto in der PDF (mindestens 300×200 Pixel). */
    private fun largestImage(doc: PDDocument): Uri? {
        var best: Bitmap? = null
        var bestArea = 300 * 200
        for (pageIndex in 0 until minOf(doc.numberOfPages, 2)) {
            val resources = doc.getPage(pageIndex).resources ?: continue
            for (name in resources.xObjectNames) {
                val obj = runCatching { resources.getXObject(name) }.getOrNull()
                if (obj is PDImageXObject) {
                    val area = obj.width * obj.height
                    if (area > bestArea) {
                        val bmp = runCatching { obj.image }.getOrNull() ?: continue
                        best?.recycle()
                        best = bmp
                        bestArea = area
                    }
                }
            }
        }
        val bitmap = best ?: return null
        val dir = File(context.cacheDir, "pdf").apply { mkdirs() }
        val file = File(dir, "bild_${System.currentTimeMillis()}.jpg")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bitmap.recycle()
        return Uri.fromFile(file)
    }

    fun fileName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
