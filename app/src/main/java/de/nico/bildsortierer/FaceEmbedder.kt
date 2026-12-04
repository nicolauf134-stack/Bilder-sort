package de.nico.bildsortierer

import android.graphics.Bitmap
import android.graphics.Color
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Wandelt ein Gesicht in einen "Fingerabdruck" (Zahlenvektor) um.
 * Ähnliche Vektoren = gleiche Person. Läuft komplett offline.
 * Unterstützt Modelle mit Eingabe [1,H,W,3] oder [1,3,H,W].
 */
class FaceEmbedder(modelFile: File, private val range01: Boolean) : Closeable {
    private val itp = Interpreter(modelFile, Interpreter.Options().setNumThreads(2))
    private val inShape = itp.getInputTensor(0).shape()
    private val nchw = inShape.size == 4 && inShape[1] == 3 && inShape[3] != 3
    private val ih = if (nchw) inShape[2] else inShape[1]
    private val iw = if (nchw) inShape[3] else inShape[2]
    private val isFloat = itp.getInputTensor(0).dataType() == DataType.FLOAT32
    private val outShape = itp.getOutputTensor(0).shape()
    val dim = outShape.last()

    init {
        require(inShape.size == 4) { "Unerwartete Modell-Eingabe: ${inShape.contentToString()}" }
        require(itp.getOutputTensor(0).dataType() == DataType.FLOAT32) { "Modell-Ausgabe ist nicht float32" }
        if (ih !in 64..256 || iw !in 64..256 || dim !in 64..1024) {
            itp.close()
            throw IllegalArgumentException(
                "Falsches Modell (Eingabe ${inShape.contentToString()}, Ausgabe $dim Werte). " +
                    "Benötigt wird ein Gesichts-Erkennungsmodell wie MobileFaceNet (Eingabe ca. 112×112, Ausgabe 128 Werte)."
            )
        }
    }

    private val inBuf = ByteBuffer.allocateDirect(iw * ih * 3 * (if (isFloat) 4 else 1)).order(ByteOrder.nativeOrder())
    private val px = IntArray(iw * ih)

    fun describe() = "Eingabe ${inShape.contentToString()}, Ausgabe $dim Werte"

    companion object {
        /** Markierung am Anfang: danach folgen zwei Fingerabdrücke (Pixel 0..1 und -1..1). */
        const val DUAL_MARK = -12345f
    }

    /** Berechnet den Fingerabdruck mit beiden Pixel-Skalierungen; der Gruppierer wählt später die bessere. */
    fun embedDual(face: Bitmap): FloatArray {
        val a = embedWith(face, true)
        val b = embedWith(face, false)
        return floatArrayOf(DUAL_MARK) + a + b
    }

    fun embed(face: Bitmap): FloatArray = embedWith(face, range01)

    private fun embedWith(face: Bitmap, r01: Boolean): FloatArray {
        fun norm(v: Int): Float = if (r01) v / 255f else (v - 127.5f) / 127.5f
        val s = Bitmap.createScaledBitmap(face, iw, ih, true)
        s.getPixels(px, 0, iw, 0, 0, iw, ih)
        if (s !== face) s.recycle()
        inBuf.rewind()
        if (isFloat) {
            if (nchw) {
                for (p in px) inBuf.putFloat(norm(Color.red(p)))
                for (p in px) inBuf.putFloat(norm(Color.green(p)))
                for (p in px) inBuf.putFloat(norm(Color.blue(p)))
            } else {
                for (p in px) {
                    inBuf.putFloat(norm(Color.red(p))); inBuf.putFloat(norm(Color.green(p))); inBuf.putFloat(norm(Color.blue(p)))
                }
            }
        } else {
            if (nchw) {
                for (p in px) inBuf.put(Color.red(p).toByte())
                for (p in px) inBuf.put(Color.green(p).toByte())
                for (p in px) inBuf.put(Color.blue(p).toByte())
            } else {
                for (p in px) {
                    inBuf.put(Color.red(p).toByte()); inBuf.put(Color.green(p).toByte()); inBuf.put(Color.blue(p).toByte())
                }
            }
        }
        inBuf.rewind()
        val v: FloatArray
        if (outShape.size >= 2) {
            val out = Array(1) { FloatArray(dim) }
            itp.run(inBuf, out)
            v = out[0]
        } else {
            v = FloatArray(dim)
            itp.run(inBuf, v)
        }
        var n = 0f
        for (x in v) n += x * x
        n = sqrt(n).coerceAtLeast(1e-6f)
        for (i in v.indices) v[i] /= n
        return v
    }

    override fun close() = itp.close()
}
