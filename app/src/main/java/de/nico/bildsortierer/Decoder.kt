package de.nico.bildsortierer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import java.io.File
import kotlin.math.max

/** Lädt Bilder verkleinert in den Speicher (nur lesend). */
object Decoder {

    /** Gibt ein richtig gedrehtes Bild zurück, längste Seite ca. [maxSide]. */
    fun decodeOriented(file: File, maxSide: Int): Bitmap? {
        val rotation = try {
            ExifInterface(file).rotationDegrees
        } catch (e: Exception) {
            0
        }
        val (bmp, alreadyOriented) = decode(file, maxSide) ?: return null
        if (alreadyOriented || rotation == 0) return bmp
        val m = Matrix().apply { postRotate(rotation.toFloat()) }
        val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        if (rotated !== bmp) bmp.recycle()
        return rotated
    }

    private fun decode(file: File, maxSide: Int): Pair<Bitmap, Boolean>? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            BitmapFactory.decodeFile(file.path, bounds)
        } catch (_: Exception) {
        }
        if (bounds.outWidth > 0 && bounds.outHeight > 0) {
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            try {
                BitmapFactory.decodeFile(file.path, opts)?.let { return it to false }
            } catch (_: OutOfMemoryError) {
            } catch (_: Exception) {
            }
        }
        // Fallback (z. B. HEIC/AVIF): ImageDecoder dreht selbst nach EXIF
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { dec, info, _ ->
                    dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    val m = max(w, h)
                    if (m > maxSide) {
                        val s = maxSide.toFloat() / m
                        dec.setTargetSize(max(1, (w * s).toInt()), max(1, (h * s).toInt()))
                    }
                }
                return bmp to true
            } catch (_: Exception) {
            } catch (_: OutOfMemoryError) {
            }
        }
        return null
    }
}
