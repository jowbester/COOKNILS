package de.hko.kochbuch.importer

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import de.hko.kochbuch.data.ImageStore
import de.hko.kochbuch.data.RecipeDraft
import de.hko.kochbuch.domain.OcrLine
import de.hko.kochbuch.domain.OcrRecipeParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.IOException

/** Texterkennung direkt auf dem Handy (Google ML Kit, offline). */
class OcrScanner(private val context: Context) {

    suspend fun scan(uris: List<Uri>): RecipeDraft {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val lines = mutableListOf<OcrLine>()
            var blockIndex = 0
            uris.forEachIndexed { page, uri ->
                val bitmap = withContext(Dispatchers.IO) { ImageStore.decodeScaled(context, uri, 2400) }
                val result = recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
                for (block in result.textBlocks) {
                    for (line in block.lines) {
                        val box = line.boundingBox
                        lines += if (box != null) {
                            OcrLine(
                                text = line.text, page = page, block = blockIndex,
                                left = box.left.toFloat(), top = box.top.toFloat(),
                                right = box.right.toFloat(), bottom = box.bottom.toFloat(),
                            )
                        } else {
                            OcrLine(text = line.text, page = page, block = blockIndex)
                        }
                    }
                    blockIndex++
                }
            }
            if (lines.isEmpty()) throw IOException("Auf dem Foto wurde kein Text erkannt")
            // Positionen nur nutzen, wenn alle Zeilen welche haben
            val usable = if (lines.all { it.hasBox }) lines else lines.map { it.copy(left = -1f, top = -1f) }
            return OcrRecipeParser.parseLines(usable).toDraft()
        } finally {
            recognizer.close()
        }
    }
}

fun OcrRecipeParser.Result.toDraft() = RecipeDraft(
    title = title,
    servings = servings ?: 4,
    servingsLabel = servingsLabel,
    ingredients = ingredients,
    steps = steps,
    notes = notes,
    prepTime = prepTime,
    cookTime = cookTime,
    totalTime = totalTime,
    nutrition = nutrition,
)
