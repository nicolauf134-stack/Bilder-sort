package de.nico.bildgalerie

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max

/** Lädt Bilder verkleinert (nur lesend) und liefert JPEG-Bytes für die Anzeige. */
object Bilder {

    fun jpeg(file: File, maxSeite: Int, qualitaet: Int = 82): ByteArray? {
        val bmp = laden(file, maxSeite) ?: return null
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, qualitaet, out)
        bmp.recycle()
        return out.toByteArray()
    }

    fun laden(file: File, maxSeite: Int): Bitmap? {
        val rotation = try { ExifInterface(file).rotationDegrees } catch (e: Exception) { 0 }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try { BitmapFactory.decodeFile(file.path, o) } catch (_: Exception) {}
        var bmp: Bitmap? = null
        var schonGedreht = false
        if (o.outWidth > 0 && o.outHeight > 0) {
            var s = 1
            while (max(o.outWidth, o.outHeight) / (s * 2) >= maxSeite) s *= 2
            bmp = try {
                BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = s })
            } catch (_: Throwable) { null }
        }
        if (bmp == null && Build.VERSION.SDK_INT >= 28) {
            bmp = try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { dec, info, _ ->
                    dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val m = max(info.size.width, info.size.height)
                    if (m > maxSeite) {
                        val f = maxSeite.toFloat() / m
                        dec.setTargetSize(max(1, (info.size.width * f).toInt()), max(1, (info.size.height * f).toInt()))
                    }
                }.also { schonGedreht = true }
            } catch (_: Throwable) { null }
        }
        if (bmp == null) return null
        if (rotation != 0 && !schonGedreht) {
            val r = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
            if (r !== bmp) bmp.recycle()
            bmp = r
        }
        return bmp
    }
}
