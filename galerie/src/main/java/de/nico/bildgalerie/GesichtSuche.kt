package de.nico.bildgalerie

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.channels.FileChannel
import kotlin.math.max
import kotlin.math.min

/*
 * Gemeinsame Bausteine der Gesichtserkennung – genutzt von „Gesichter“ (Personen-Vorschläge) und „Gebiss“ (Ausschneiden).
 */

/** Ein gefundenes Gesicht: Rahmen und fünf Punkte (Augen, Nase, Mundwinkel) in Pixeln des untersuchten Fotos */
internal class Fund(val score: Float, val x1: Float, val y1: Float, val x2: Float, val y2: Float, val k: FloatArray)

internal object Modelle {
    const val FINDEN = "gesicht/det_10g.onnx"

    /** Modell aus dem App-Paket öffnen. [speicher] hält den eingeblendeten Dateibereich fest, solange die Sitzung lebt. */
    fun sitzung(ctx: Context, env: OrtEnvironment, name: String, speicher: MutableList<ByteBuffer>): OrtSession {
        val kerne = Runtime.getRuntime().availableProcessors()
        val opt = OrtSession.SessionOptions()
        try {
            opt.setIntraOpNumThreads((kerne / 2).coerceIn(2, 4))
            opt.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            // Modell direkt aus dem App-Paket lesen (liegt dort ungepackt) – kein zweites Exemplar nötig
            val puffer: ByteBuffer? = try {
                ctx.assets.openFd(name).use { fd ->
                    FileInputStream(fd.fileDescriptor).channel
                        .map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length)
                }
            } catch (e: Exception) {
                null
            }
            if (puffer != null) {
                speicher += puffer
                return env.createSession(puffer, opt)
            }
            // Notlösung: einmal in den App-Speicher kopieren
            val datei = File(ctx.noBackupFilesDir, name.substringAfterLast('/'))
            if (!datei.isFile) {
                val tmp = File(datei.path + ".tmp")
                ctx.assets.open(name).use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                tmp.renameTo(datei)
            }
            return env.createSession(datei.absolutePath, opt)
        } finally {
            opt.close()
        }
    }
}

/** Findet Gesichter mit SCRFD-10G. Nicht aus mehreren Threads gleichzeitig benutzen (die Puffer werden wiederverwendet). */
internal class GesichtSuche(private val umgebung: OrtEnvironment, private val sitzung: OrtSession) {
    private companion object {
        const val GROESSE = 640          // Eingabe des Such-Modells (640×640)
        const val SCHWELLE = 0.5f        // ab hier gilt etwas als Gesicht
        const val UEBERLAPP = 0.4f       // doppelte Funde zusammenfassen
        const val LEER = (0f - 127.5f) / 128f
    }

    private val eingang = sitzung.inputNames.first()
    private var daten0: FloatArray? = null
    private var puffer0: FloatBuffer? = null

    /**
     * Gesichter finden (SCRFD): Foto in ein 640×640-Feld einpassen, Ausgaben auswerten, Doppelte entfernen.
     * [anteil] = 1: Foto füllt das Feld (oben links). Kleiner als 1: Foto verkleinert in die Mitte – damit werden auch
     * Gesichter gefunden, die das Foto ganz ausfüllen oder am Rand abgeschnitten sind.
     */
    fun finden(bmp: Bitmap, anteil: Float = 1f): List<Fund> {
        val w = bmp.width
        val h = bmp.height
        val nw: Int
        val nh: Int
        val feld = if (anteil >= 1f) GROESSE else (GROESSE * anteil).toInt()
        if (h > w) {
            nh = feld; nw = max(1, (feld.toLong() * w / h).toInt())
        } else {
            nw = feld; nh = max(1, (feld.toLong() * h / w).toInt())
        }
        val ox = if (anteil >= 1f) 0 else (GROESSE - nw) / 2
        val oy = if (anteil >= 1f) 0 else (GROESSE - nh) / 2
        val skala = nh.toFloat() / h
        val klein = Bitmap.createScaledBitmap(bmp, nw, nh, true)
        val px = IntArray(nw * nh)
        klein.getPixels(px, 0, nw, 0, 0, nw, nh)
        if (klein !== bmp) klein.recycle()

        val fl = GROESSE * GROESSE
        val daten = daten0 ?: FloatArray(3 * fl).also { daten0 = it }
        java.util.Arrays.fill(daten, LEER)
        for (y in 0 until nh) {
            val von = y * nw
            val nach = (y + oy) * GROESSE + ox
            for (x in 0 until nw) {
                val c = px[von + x]
                val o = nach + x
                daten[o] = (((c shr 16) and 255) - 127.5f) / 128f
                daten[fl + o] = (((c shr 8) and 255) - 127.5f) / 128f
                daten[2 * fl + o] = ((c and 255) - 127.5f) / 128f
            }
        }
        val puffer = puffer0
            ?: ByteBuffer.allocateDirect(3 * fl * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().also { puffer0 = it }
        puffer.clear()
        puffer.put(daten)
        puffer.flip()

        // Ausgaben nach ihrer Form zuordnen: Anzahl Ankerpunkte × (1 = Wert, 4 = Rahmen, 10 = fünf Punkte)
        val aus = HashMap<String, FloatArray>()
        OnnxTensor.createTensor(umgebung, puffer, longArrayOf(1, 3, GROESSE.toLong(), GROESSE.toLong())).use { t ->
            sitzung.run(mapOf(eingang to t)).use { r ->
                for (i in 0 until r.size()) {
                    val v = r.get(i) as? OnnxTensor ?: continue
                    val form = v.info.shape
                    val d = if (form.isEmpty()) 1 else form[form.size - 1].toInt()
                    val fb = v.floatBuffer
                    val a = FloatArray(fb.remaining())
                    fb.get(a)
                    if (d > 0) aus["${a.size / d}:$d"] = a
                }
            }
        }

        val funde = ArrayList<Fund>()
        for (s in intArrayOf(8, 16, 32)) {
            val fw = GROESSE / s
            val n = fw * fw * 2
            val sc = aus["$n:1"] ?: continue
            val bb = aus["$n:4"] ?: continue
            val kp = aus["$n:10"] ?: continue
            for (i in 0 until n) {
                val score = sc[i]
                if (score < SCHWELLE) continue
                val zelle = i / 2
                val cx = ((zelle % fw) * s - ox).toFloat()
                val cy = ((zelle / fw) * s - oy).toFloat()
                val k = FloatArray(10)
                for (j in 0 until 5) {
                    k[2 * j] = (cx + kp[i * 10 + 2 * j] * s) / skala
                    k[2 * j + 1] = (cy + kp[i * 10 + 2 * j + 1] * s) / skala
                }
                funde += Fund(
                    score,
                    (cx - bb[i * 4] * s) / skala, (cy - bb[i * 4 + 1] * s) / skala,
                    (cx + bb[i * 4 + 2] * s) / skala, (cy + bb[i * 4 + 3] * s) / skala, k
                )
            }
        }
        funde.sortByDescending { it.score }
        val behalten = ArrayList<Fund>()
        for (f in funde) {
            var ok = true
            for (g in behalten) {
                val xx1 = max(f.x1, g.x1)
                val yy1 = max(f.y1, g.y1)
                val xx2 = min(f.x2, g.x2)
                val yy2 = min(f.y2, g.y2)
                val schnitt = max(0f, xx2 - xx1 + 1) * max(0f, yy2 - yy1 + 1)
                val a1 = (f.x2 - f.x1 + 1) * (f.y2 - f.y1 + 1)
                val a2 = (g.x2 - g.x1 + 1) * (g.y2 - g.y1 + 1)
                if (schnitt / (a1 + a2 - schnitt) > UEBERLAPP) {
                    ok = false; break
                }
            }
            if (ok) behalten += f
        }
        return behalten
    }
}
