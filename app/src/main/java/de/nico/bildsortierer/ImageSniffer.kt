package de.nico.bildsortierer

import java.io.File
import java.io.FileInputStream

/**
 * Erkennt Bilder am Inhalt (den ersten Bytes), nicht am Dateinamen.
 * So werden auch Bilder ohne ".jpg" o. ä. gefunden.
 */
object ImageSniffer {
    private val imageExtensions = setOf(
        "jpg", "jpeg", "jpe", "jfif", "png", "gif", "bmp", "webp", "heic", "heif", "avif"
    )

    fun hasImageExtension(name: String): Boolean {
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return false
        return name.substring(dot + 1).lowercase() in imageExtensions
    }

    /** Liest nur die ersten 32 Bytes (reiner Lesezugriff). */
    fun sniff(file: File): String? {
        val h = ByteArray(32)
        val n = try {
            FileInputStream(file).use { ins ->
                var off = 0
                while (off < h.size) {
                    val r = ins.read(h, off, h.size - off)
                    if (r < 0) break
                    off += r
                }
                off
            }
        } catch (e: Exception) {
            return null
        }
        return detect(h, n)
    }

    fun detect(h: ByteArray, n: Int): String? {
        fun at(i: Int) = if (i < n) h[i].toInt() and 0xFF else -1
        fun ascii(from: Int, to: Int): String =
            if (to > n) "" else String(h, from, to - from, Charsets.ISO_8859_1)

        if (at(0) == 0xFF && at(1) == 0xD8 && at(2) == 0xFF) return "jpeg"
        if (at(0) == 0x89 && ascii(1, 4) == "PNG") return "png"
        if (ascii(0, 4) == "GIF8") return "gif"
        if (ascii(0, 4) == "RIFF" && ascii(8, 12) == "WEBP") return "webp"
        if (ascii(4, 8) == "ftyp") {
            return when (ascii(8, 12)) {
                "heic", "heix", "hevc", "hevx", "heim", "heis", "mif1", "msf1" -> "heic"
                "avif", "avis" -> "avif"
                else -> null // z. B. Videos (mp4/mov) – werden ignoriert
            }
        }
        if (ascii(0, 2) == "BM") {
            val dib = at(14) or (at(15) shl 8)
            if (dib in setOf(12, 40, 52, 56, 108, 124)) return "bmp"
        }
        return null
    }
}
