package de.hko.kochbuch.server.importer

import de.hko.kochbuch.api.RecipeInput
import de.hko.kochbuch.domain.OcrRecipeParser
import de.hko.kochbuch.server.BadRequest
import de.hko.kochbuch.server.Images
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer
import org.apache.pdfbox.text.PDFTextStripper
import java.awt.image.BufferedImage

/**
 * Liest ein Rezept aus einer PDF:
 * - PDFs mit Text: Text direkt auslesen
 * - eingescannte PDFs: Seiten als Bild rendern und Texterkennung (Tesseract oder KI)
 * Das größte eingebettete Foto wird als Rezeptbild übernommen.
 */
class PdfImporter(
    private val images: Images,
    private val ocr: Ocr,
    private val ai: AiClient,
) {
    fun import(bytes: ByteArray, fileName: String?, ai: AiConfig?, categories: List<String>): RecipeInput {
        val doc = try {
            Loader.loadPDF(bytes)
        } catch (e: InvalidPasswordException) {
            throw BadRequest("Die PDF ist passwortgeschützt")
        } catch (e: Exception) {
            throw BadRequest("PDF konnte nicht gelesen werden (${e.message})")
        }
        return doc.use { d ->
            if (d.numberOfPages == 0) throw BadRequest("Die PDF hat keine Seiten")
            val text = runCatching {
                PDFTextStripper().apply {
                    addMoreFormatting = true
                    paragraphStart = "\n"
                    startPage = 1
                    endPage = minOf(d.numberOfPages, MAX_PAGES)
                }.getText(d)
            }.getOrDefault("")
            val hasText = text.count { it.isLetter() } >= 80
            val useAi = ai != null && ai.apiKey.isNotBlank()

            val draft = when {
                hasText && useAi -> this.ai.recipeFromText(ai!!, text, categories)
                hasText -> OcrRecipeParser.parseText(text).toInput()
                else -> {
                    val pages = render(d)
                    if (useAi) this.ai.recipeFromImages(ai!!, pages, categories) else ocr.scan(pages)
                }
            }
            val image = runCatching { largestImage(d) }.getOrNull()?.let { images.write(it) }
            val title = draft.title.ifBlank { fileName?.substringBeforeLast('.').orEmpty() }
            draft.copy(title = title, imageFile = image ?: draft.imageFile)
        }
    }

    /** Seiten als Bilder, etwa 2000 Pixel an der langen Seite. */
    private fun render(doc: PDDocument): List<BufferedImage> {
        val renderer = PDFRenderer(doc)
        return (0 until minOf(doc.numberOfPages, MAX_PAGES)).map { i ->
            val box = doc.getPage(i).mediaBox
            val dpi = 2000f / maxOf(box.width, box.height) * 72f
            renderer.renderImageWithDPI(i, dpi, ImageType.RGB)
        }
    }

    /** Größtes Foto auf den ersten zwei Seiten (mindestens 300×200 Pixel). */
    private fun largestImage(doc: PDDocument): BufferedImage? {
        var best: BufferedImage? = null
        var bestArea = 300 * 200
        for (pageIndex in 0 until minOf(doc.numberOfPages, 2)) {
            val resources = doc.getPage(pageIndex).resources ?: continue
            for (name in resources.xObjectNames) {
                val obj = runCatching { resources.getXObject(name) }.getOrNull()
                if (obj is PDImageXObject && obj.width * obj.height > bestArea) {
                    best = runCatching { obj.image }.getOrNull() ?: continue
                    bestArea = obj.width * obj.height
                }
            }
        }
        return best
    }

    companion object {
        const val MAX_PAGES = 6
    }
}
