package de.hko.kochbuch.server.importer

import de.hko.kochbuch.api.RecipeInput
import de.hko.kochbuch.domain.OcrLine
import de.hko.kochbuch.domain.OcrRecipeParser
import de.hko.kochbuch.server.BadRequest
import java.awt.image.BufferedImage
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

/**
 * Kostenlose Texterkennung auf dem Server mit Tesseract (im Docker-Image enthalten).
 * Das Ergebnis läuft durch dieselbe Auswertung wie die Handy-Texterkennung der App.
 */
class Ocr(private val command: String = "tesseract", private val languages: String = "deu+eng") {

    val available: Boolean by lazy {
        runCatching {
            val p = ProcessBuilder(command, "--version").redirectErrorStream(true).start()
            p.inputStream.readAllBytes()
            p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0
        }.getOrDefault(false)
    }

    fun scan(pages: List<BufferedImage>): RecipeInput {
        if (!available) throw BadRequest("Die Texterkennung ist auf dem Server nicht installiert – bitte KI nutzen")
        val lines = mutableListOf<OcrLine>()
        var blockOffset = 0
        pages.forEachIndexed { page, image ->
            val pageLines = recognize(image, page, blockOffset)
            blockOffset = (pageLines.maxOfOrNull { it.block } ?: (blockOffset - 1)) + 1
            lines += pageLines
        }
        if (lines.isEmpty()) throw IOException("Auf dem Bild wurde kein Text erkannt")
        return OcrRecipeParser.parseLines(lines.mapIndexed { i, l -> l.copy(id = i) }).toInput()
    }

    private fun recognize(image: BufferedImage, page: Int, blockOffset: Int): List<OcrLine> {
        val input = File.createTempFile("ocr", ".png")
        try {
            ImageIO.write(image, "png", input)
            val process = ProcessBuilder(command, input.absolutePath, "stdout", "-l", languages, "tsv")
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
            val tsv = process.inputStream.bufferedReader().readText()
            if (!process.waitFor(120, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                throw IOException("Texterkennung hat zu lange gedauert")
            }
            if (process.exitValue() != 0) throw IOException("Texterkennung fehlgeschlagen")
            return parseTsv(tsv, page, blockOffset)
        } finally {
            input.delete()
        }
    }

    companion object {
        /** Wörter aus der Tesseract-TSV-Ausgabe zu Zeilen mit Position zusammenfassen. */
        fun parseTsv(tsv: String, page: Int = 0, blockOffset: Int = 0): List<OcrLine> {
            data class Word(val block: Int, val par: Int, val line: Int, val l: Int, val t: Int, val w: Int, val h: Int, val text: String)

            val words = tsv.lineSequence().drop(1).mapNotNull { row ->
                val c = row.split('\t')
                if (c.size < 12 || c[0] != "5") return@mapNotNull null
                val text = c[11].trim()
                if (text.isEmpty() || (c[10].toDoubleOrNull() ?: -1.0) < 0) return@mapNotNull null
                Word(c[2].toInt(), c[3].toInt(), c[4].toInt(), c[6].toInt(), c[7].toInt(), c[8].toInt(), c[9].toInt(), text)
            }.toList()

            return words.groupBy { Triple(it.block, it.par, it.line) }.map { (key, list) ->
                OcrLine(
                    text = list.joinToString(" ") { it.text },
                    page = page,
                    block = blockOffset + key.first,
                    left = list.minOf { it.l }.toFloat(),
                    top = list.minOf { it.t }.toFloat(),
                    right = list.maxOf { it.l + it.w }.toFloat(),
                    bottom = list.maxOf { it.t + it.h }.toFloat(),
                )
            }
        }
    }
}
