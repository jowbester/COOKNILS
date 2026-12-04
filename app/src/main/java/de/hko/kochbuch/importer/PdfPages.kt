package de.hko.kochbuch.importer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Wandelt die Seiten einer PDF in Bilder um. Danach laufen sie durch
 * dieselbe Erkennung wie Fotos (Handy-Texterkennung oder KI).
 */
object PdfPages {
    const val MAX_PAGES = 6

    suspend fun render(context: Context, pdf: Uri, maxPages: Int = MAX_PAGES): List<Uri> = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "pdf").apply { mkdirs() }
        val fd = context.contentResolver.openFileDescriptor(pdf, "r")
            ?: throw IOException("PDF konnte nicht geöffnet werden")
        val stamp = System.currentTimeMillis()
        try {
            PdfRenderer(fd).use { renderer ->
                if (renderer.pageCount == 0) throw IOException("Die PDF hat keine Seiten")
                (0 until minOf(renderer.pageCount, maxPages)).map { index ->
                    renderer.openPage(index).use { page ->
                        // Etwa 200 dpi, damit die Texterkennung gut lesen kann
                        val scale = 2000f / maxOf(page.width, page.height)
                        val w = (page.width * scale).toInt()
                        val h = (page.height * scale).toInt()
                        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val file = File(dir, "seite_${stamp}_${index + 1}.jpg")
                        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                        bitmap.recycle()
                        Uri.fromFile(file)
                    }
                }
            }
        } catch (e: SecurityException) {
            throw IOException("Die PDF ist passwortgeschützt")
        } finally {
            runCatching { fd.close() }
        }
    }
}
