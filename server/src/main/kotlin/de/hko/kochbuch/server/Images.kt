package de.hko.kochbuch.server

import okhttp3.OkHttpClient
import okhttp3.Request
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.max
import kotlin.math.roundToInt

/** Rezeptbilder: verkleinert als JPEG im Datenordner. */
class Images(val dir: File, private val http: OkHttpClient) {
    init {
        dir.mkdirs()
        ImageIO.setUseCache(false)
    }

    fun file(name: String): File? = if (NAME.matches(name)) File(dir, name).takeIf { it.isFile } else null

    /** Speichert ein Bild (JPEG/PNG/GIF/BMP) verkleinert und gibt den Dateinamen zurück. */
    fun save(bytes: ByteArray): String {
        val image = runCatching { ImageIO.read(ByteArrayInputStream(bytes)) }.getOrNull()
            ?: throw BadRequest("Bild konnte nicht gelesen werden (bitte JPEG oder PNG)")
        return write(image)
    }

    fun saveFromUrl(url: String): String? = runCatching {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body ?: return null
            if (body.contentLength() > MAX_DOWNLOAD) return null
            save(body.bytes())
        }
    }.getOrNull()

    fun delete(name: String?) {
        if (name != null && NAME.matches(name)) File(dir, name).delete()
    }

    fun write(source: BufferedImage): String {
        val name = "${UUID.randomUUID()}.jpg"
        File(dir, name).writeBytes(toJpeg(scale(source, MAX_SIDE)))
        return name
    }

    /** Löscht Bilder, die zu keinem Rezept gehören und älter als einen Tag sind (z. B. abgebrochene Uploads). */
    fun cleanup(used: Set<String>) {
        val cutoff = System.currentTimeMillis() - 24 * 3_600_000L
        dir.listFiles()?.forEach { f ->
            if (f.name !in used && f.lastModified() < cutoff && NAME.matches(f.name)) f.delete()
        }
    }

    companion object {
        const val MAX_SIDE = 1600
        private const val MAX_DOWNLOAD = 20L * 1024 * 1024
        val NAME = Regex("[A-Za-z0-9-]{8,64}\\.jpg")

        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/131.0 Mobile Safari/537.36"

        fun scale(src: BufferedImage, maxSide: Int): BufferedImage {
            val longest = max(src.width, src.height)
            val factor = if (longest > maxSide) maxSide.toDouble() / longest else 1.0
            val w = (src.width * factor).roundToInt().coerceAtLeast(1)
            val h = (src.height * factor).roundToInt().coerceAtLeast(1)
            // Immer nach RGB zeichnen: JPEG kann keine Transparenz
            val out = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
            val g = out.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.color = Color.WHITE
            g.fillRect(0, 0, w, h)
            g.drawImage(src, 0, 0, w, h, null)
            g.dispose()
            return out
        }

        fun toJpeg(image: BufferedImage, quality: Float = 0.85f): ByteArray {
            val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
            val out = ByteArrayOutputStream()
            ImageIO.createImageOutputStream(out).use { ios ->
                writer.output = ios
                val param = writer.defaultWriteParam.apply {
                    compressionMode = ImageWriteParam.MODE_EXPLICIT
                    compressionQuality = quality
                }
                writer.write(null, IIOImage(image, null, null), param)
                writer.dispose()
            }
            return out.toByteArray()
        }
    }
}
