package de.nico.bildsortierer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Rect
import androidx.exifinterface.media.ExifInterface
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import java.io.Closeable
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Analysiert ein Bild: Inhalt (Labels), Gesichter, Datum. Nur lesend. */
class Analyzer(private val embedder: FaceEmbedder?) : Closeable {

    data class Result(
        val dateTaken: Long, val labels: String, val faceCount: Int,
        val screenshot: Boolean, val faces: List<Db.FaceRow>, val error: String?
    )

    private val labeler = ImageLabeling.getClient(
        ImageLabelerOptions.Builder().setConfidenceThreshold(0.6f).build()
    )
    private val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setMinFaceSize(0.05f)
            .build()
    )

    private val exifDate = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US)

    fun analyze(img: Db.Img): Result {
        val file = File(img.path)
        var dateTaken = 0L
        var hasCamera = false
        try {
            val exif = ExifInterface(file)
            val d = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
            if (d != null) dateTaken = try { exifDate.parse(d.trim())?.time ?: 0L } catch (e: Exception) { 0L }
            hasCamera = exif.getAttribute(ExifInterface.TAG_MAKE) != null || exif.getAttribute(ExifInterface.TAG_MODEL) != null
        } catch (_: Exception) {
        }

        val bmp = Decoder.decodeOriented(file, MAX_SIDE)
            ?: return Result(dateTaken, "", 0, false, emptyList(), "Bild nicht lesbar")
        try {
            val input = InputImage.fromBitmap(bmp, 0)
            val labels = Tasks.await(labeler.process(input))
                .sortedByDescending { it.confidence }
                .joinToString(";") { "${it.text}:${String.format(Locale.US, "%.2f", it.confidence)}" }

            val detected = Tasks.await(detector.process(input))
            val w = bmp.width.toFloat()
            val h = bmp.height.toFloat()
            val minPx = max(40, (min(bmp.width, bmp.height) * 0.04f).toInt())
            val rows = ArrayList<Db.FaceRow>()
            for (f in detected) {
                val bb = f.boundingBox
                if (bb.width() < minPx) continue
                var emb: FloatArray? = null
                if (embedder != null && bb.width() >= 56 && abs(f.headEulerAngleY) <= 35f) {
                    val le = f.getLandmark(FaceLandmark.LEFT_EYE)?.position
                    val re = f.getLandmark(FaceLandmark.RIGHT_EYE)?.position
                    val crop = (if (le != null && re != null) alignFace(bmp, le, re) else null)
                        ?: cropSquare(bmp, bb, 0.10f)
                    if (crop != null) {
                        emb = try { embedder.embedDual(crop) } catch (e: Exception) { null }
                        if (crop !== bmp) crop.recycle()
                    }
                }
                rows += Db.FaceRow(
                    emb,
                    (bb.left / w).coerceIn(0f, 1f), (bb.top / h).coerceIn(0f, 1f),
                    (bb.right / w).coerceIn(0f, 1f), (bb.bottom / h).coerceIn(0f, 1f),
                    bb.width() * bb.height() / (w * h)
                )
            }
            val p = img.path.lowercase()
            val aspect = max(w, h) / min(w, h)
            val screenshot = "screenshot" in p || "bildschirmfoto" in p ||
                (img.fmt == "png" && !hasCamera && rows.isEmpty() && aspect >= 1.9f)
            return Result(dateTaken, labels, rows.size, screenshot, rows, null)
        } catch (e: Exception) {
            return Result(dateTaken, "", 0, false, emptyList(), "Analysefehler: ${e.message}")
        } finally {
            bmp.recycle()
        }
    }

    override fun close() {
        labeler.close(); detector.close(); embedder?.close()
    }

    companion object {
        const val MAX_SIDE = 1280

        /**
         * Richtet ein Gesicht aus: Die Augen werden auf feste Positionen in einem 112×112-Bild gelegt
         * (Standard bei ArcFace/MobileFaceNet). Das verbessert die Personen-Erkennung deutlich.
         */
        fun alignFace(bmp: Bitmap, a: PointF, b: PointF): Bitmap? {
            val l = if (a.x <= b.x) a else b
            val r = if (a.x <= b.x) b else a
            val dx = r.x - l.x
            val dy = r.y - l.y
            if (dx * dx + dy * dy < 100f) return null // Augen zu nah beieinander → unbrauchbar
            val m = Matrix()
            val ok = m.setPolyToPoly(
                floatArrayOf(l.x, l.y, r.x, r.y), 0,
                floatArrayOf(38.29f, 51.70f, 73.53f, 51.50f), 0, 2
            )
            if (!ok) return null
            val out = Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888)
            Canvas(out).drawBitmap(bmp, m, Paint(Paint.FILTER_BITMAP_FLAG))
            return out
        }

        /** Quadratischer Ausschnitt um das Gesicht mit etwas Rand. */
        fun cropSquare(bmp: Bitmap, bb: Rect, margin: Float): Bitmap? {
            val side = (max(bb.width(), bb.height()) * (1 + 2 * margin)).toInt()
                .coerceAtMost(min(bmp.width, bmp.height))
            if (side < 8) return null
            val x = (bb.centerX() - side / 2).coerceIn(0, bmp.width - side)
            val y = (bb.centerY() - side / 2).coerceIn(0, bmp.height - side)
            return Bitmap.createBitmap(bmp, x, y, side, side)
        }
    }
}
