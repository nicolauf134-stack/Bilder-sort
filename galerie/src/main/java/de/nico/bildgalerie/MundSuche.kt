package de.nico.bildgalerie

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Ein gefundener Mund in Pixeln des untersuchten Fotos.
 * [aussen] = äußerer Lippenrand (12 Punkte), [innen] = innerer Lippenrand (8 Punkte, umschließt die sichtbaren Zähne),
 * jeweils x0, y0, x1, y1 …, im Kreis herum ab dem linken Mundwinkel. [winkel] = Neigung des Mundes (Bogenmaß).
 * [streuung] = wie sehr mehrere leicht veränderte Durchläufe voneinander abweichen (Anteil der Mundbreite) – klein = sicher.
 * [nah] = Nahaufnahme ohne erkennbares Gesicht, die Kontur ist dann nur ungefähr.
 */
internal class Mund(val aussen: FloatArray, val innen: FloatArray, val winkel: Float, val streuung: Float, val nah: Boolean) {
    val breite = hypot(aussen[12] - aussen[0], aussen[13] - aussen[1])

    /** Wie weit der Mund offen ist: mittlere Höhe des inneren Lippenrands im Verhältnis zur Mundbreite */
    val offen: Float
        get() {
            fun d(a: Int, b: Int) = hypot(innen[2 * a] - innen[2 * b], innen[2 * a + 1] - innen[2 * b + 1])
            return (d(1, 7) + d(2, 6) + d(3, 5)) / 3f / breite.coerceAtLeast(1f)
        }
}

/** Foto als Pixelfeld mit verkleinerten Fassungen (Mittelwert über Blöcke), damit beim Verkleinern nichts flimmert. */
private class Feld(val px: IntArray, val w: Int, val h: Int) {
    private val klein = HashMap<Int, Feld>()

    fun stufe(q: Int): Feld {
        if (q <= 1) return this
        return klein.getOrPut(q) {
            val nw = max(1, w / q)
            val nh = max(1, h / q)
            val aus = IntArray(nw * nh)
            for (y in 0 until nh) for (x in 0 until nw) {
                var r = 0; var g = 0; var b = 0; var n = 0
                for (yy in y * q until min(h, (y + 1) * q)) for (xx in x * q until min(w, (x + 1) * q)) {
                    val c = px[yy * w + xx]
                    r += (c shr 16) and 255; g += (c shr 8) and 255; b += c and 255; n++
                }
                aus[y * nw + x] = ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
            }
            Feld(aus, nw, nh)
        }
    }
}

/**
 * Findet Münder: erst das Gesicht (SCRFD), dann darin 106 Gesichtspunkte („2d106det“ aus InsightFace „buffalo_l“),
 * von denen 20 auf den Lippenrändern liegen. Jeder Mund wird fünfmal leicht verändert vermessen; der Mittelwert ist
 * genauer, die Streuung zeigt, wie sicher das Ergebnis ist.
 *
 * Reine Mund-Nahaufnahmen (keine Augen im Bild) kennt das Modell nicht. Dafür wird das Foto in ein gezeichnetes
 * Gesicht eingesetzt und die passende Lage schrittweise gesucht.
 */
internal class MundSuche(
    private val umgebung: OrtEnvironment, finder: OrtSession, private val punkteModell: OrtSession
) {
    private companion object {
        const val N = 192                       // Eingabe des Punkte-Modells (192×192)
        const val RAND = 1.5f                   // Gesichtsrahmen × 1,5 passt in die Eingabe (wie beim Training)
        const val MIN_GESICHT = 24f
        const val MAX_MUENDER = 8
        const val NAH_GRENZE = .05f             // Nahaufnahme: darüber ist es meist gar kein Mund (an Testfotos gemessen)
        val AUSSEN = intArrayOf(52, 64, 63, 71, 67, 68, 61, 58, 59, 53, 56, 55)
        val INNEN = intArrayOf(65, 66, 62, 70, 69, 57, 60, 54)

        // Typische Lage des Mundes im Gesichtsrahmen (gemessen): Breite und Abstand unter der Mitte
        const val MUND_BREITE = 0.266f
        const val MUND_TIEFE = 0.264f

        // Fünf Durchläufe: Drehung (Grad), Größe, Verschiebung
        val VARIANTEN = arrayOf(
            floatArrayOf(0f, 1f, 0f, 0f), floatArrayOf(-6f, 1f, .02f, 0f), floatArrayOf(6f, 1f, -.02f, 0f),
            floatArrayOf(0f, .92f, 0f, .02f), floatArrayOf(0f, 1.1f, 0f, -.02f)
        )
    }

    private val suche = GesichtSuche(umgebung, finder)
    private val eingang = punkteModell.inputNames.first()
    private val daten = FloatArray(3 * N * N)
    private val puffer = ByteBuffer.allocateDirect(3 * N * N * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    /** Alle Münder im Foto, der größte zuerst. Leere Liste = keiner gefunden. */
    fun finden(bmp: Bitmap): List<Mund> {
        val w = bmp.width
        val h = bmp.height
        if (w < 24 || h < 24) return emptyList()
        var gesichter = emptyList<Fund>()
        for (anteil in floatArrayOf(1f, .6f, .35f)) {
            gesichter = suche.finden(bmp, anteil).filter { min(it.x2 - it.x1, it.y2 - it.y1) >= MIN_GESICHT }
            if (gesichter.isNotEmpty()) break
        }
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val feld = Feld(px, w, h)
        if (gesichter.isEmpty()) return listOfNotNull(nahaufnahme(feld))
        return gesichter.map { imGesicht(feld, it) }.filter { it.breite >= 6f }.sortedByDescending { it.breite }.take(MAX_MUENDER)
    }

    // ---------------- Normalfall: Mund in einem gefundenen Gesicht ----------------
    private fun imGesicht(feld: Feld, f: Fund): Mund {
        // Gesicht vorher an den Augen gerade drehen – so klappt es auch bei gekipptem Kopf und liegenden Fotos
        val neigung = atan2(f.k[3] - f.k[1], f.k[2] - f.k[0])
        val cx = (f.x1 + f.x2) / 2f
        val cy = (f.y1 + f.y2) / 2f
        val g = max(f.x2 - f.x1, f.y2 - f.y1)
        return mehrfach(false) { v ->
            messen(feld, cx + v[2] * g, cy + v[3] * g, neigung + v[0] * (PI / 180).toFloat(),
                N / (g * RAND * v[1]), N / 2f, N / 2f, null)
        }
    }

    // ---------------- Nahaufnahme: nur Mund, vielleicht Nase und Kinn ----------------
    private fun nahaufnahme(feld: Feld): Mund? {
        val w = feld.w
        val h = feld.h
        val kunst = kunstgesicht(randfarbe(feld))
        var bester: Mund? = null
        fun lauf(cx: Float, cy: Float, breite: Float, winkel: Float, v: FloatArray): FloatArray {
            val s = N / (breite / MUND_BREITE * v[1] * RAND)
            return messen(feld, cx, cy, winkel + v[0] * (PI / 180).toFloat(), s,
                N / 2f + v[2] * N, N / 2f + MUND_TIEFE * (breite / MUND_BREITE) * s + v[3] * N, kunst)
        }
        for (anteil in floatArrayOf(.33f, .5f, .65f, .8f)) for (hoehe in floatArrayOf(.4f, .5f, .6f)) {
            var cx = w * .5f
            var cy = h * hoehe
            var br = w * anteil
            var wi = 0f
            var abw = 9f
            var ok = true
            for (runde in 0 until 5) {
                val p = lauf(cx, cy, br, wi, VARIANTEN[0])
                val ax = p[2 * AUSSEN[0]]; val ay = p[2 * AUSSEN[0] + 1]
                val bx = p[2 * AUSSEN[6]]; val by = p[2 * AUSSEN[6] + 1]
                val nb = hypot(bx - ax, by - ay)
                val nx = (ax + bx) / 2f
                val ny = (ay + by) / 2f
                abw = hypot(nx - cx, ny - cy) / br + abs(nb / br - 1f)
                cx = nx; cy = ny; br = nb; wi = atan2(by - ay, bx - ax)
                if (br < w * .12f || br > w * 1.5f || cx < -.1f * w || cx > 1.1f * w || cy < -.1f * h || cy > 1.1f * h || abs(wi) > 1.05f) {
                    ok = false; break
                }
                if (abw < .03f) break
            }
            if (!ok || abw > .15f) continue
            val m = mehrfach(true) { v -> lauf(cx, cy, br, wi, v) }
            if (bester == null || m.streuung < bester!!.streuung) bester = m
        }
        return bester?.takeIf { it.streuung < NAH_GRENZE }
    }

    /** Mittlere Farbe am Bildrand (Haut) – Grundfarbe für das gezeichnete Gesicht */
    private fun randfarbe(f: Feld): FloatArray {
        val k = f.stufe(max(1, min(f.w, f.h) / 60))
        val r = max(1, (min(k.w, k.h) * .08f).toInt())
        val rand = ArrayList<Int>()
        for (y in 0 until k.h) for (x in 0 until k.w)
            if (x < r || y < r || x >= k.w - r || y >= k.h - r) rand += k.px[y * k.w + x]
        fun mitte(schieben: Int) = rand.map { (it shr schieben) and 255 }.sorted().let { it[it.size / 2].toFloat() }
        return floatArrayOf(mitte(16), mitte(8), mitte(0))
    }

    /** Schematisches Gesicht (Hautfläche, Augen, Brauen, Nasenlöcher) als Umgebung für den Mund; r, g, b je Bildpunkt */
    private fun kunstgesicht(farbe: FloatArray): FloatArray {
        val aus = FloatArray(3 * N * N)
        // weich gezeichnete Ellipse: 1 innen, 0 außen, Übergang etwa [weich] Bildpunkte breit
        fun ell(x: Int, y: Int, cx: Float, cy: Float, a: Float, b: Float, weich: Float): Float {
            val d = sqrt(((x - cx) / a) * ((x - cx) / a) + ((y - cy) / b) * ((y - cy) / b))
            return ((1f - d) * min(a, b) / weich + .5f).coerceIn(0f, 1f)
        }
        for (y in 0 until N) for (x in 0 until N) {
            val gesicht = ell(x, y, 96f, 100f, 49f, 68f, 8f)
            var dunkel = 0f
            for (s in intArrayOf(-1, 1)) {
                dunkel = max(dunkel, .75f * ell(x, y, 96f + s * 21, 84f, 9f, 4f, 3f))
                dunkel = max(dunkel, .55f * ell(x, y, 96f + s * 22, 72f, 12f, 2f, 3f))
                dunkel = max(dunkel, .55f * ell(x, y, 96f + s * 5, 112f, 3f, 2f, 3f))
            }
            val hell = (.55f + .45f * gesicht) * (1f - dunkel)
            for (c in 0 until 3) aus[c * N * N + y * N + x] = farbe[c] * hell
        }
        return aus
    }

    // ---------------- Messen ----------------
    private fun mehrfach(nah: Boolean, lauf: (FloatArray) -> FloatArray): Mund {
        val alle = VARIANTEN.map(lauf)
        fun mitte(i: Int) = alle.map { it[i] }.sorted()[alle.size / 2]
        fun punkte(nr: IntArray) = FloatArray(nr.size * 2) { mitte(2 * nr[it / 2] + it % 2) }
        val aussen = punkte(AUSSEN)
        val breite = hypot(aussen[12] - aussen[0], aussen[13] - aussen[1]).coerceAtLeast(1f)
        var summe = 0f
        for (p in alle) for (i in AUSSEN.indices)
            summe += hypot(p[2 * AUSSEN[i]] - aussen[2 * i], p[2 * AUSSEN[i] + 1] - aussen[2 * i + 1])
        return Mund(aussen, punkte(INNEN), atan2(aussen[13] - aussen[1], aussen[12] - aussen[0]),
            summe / (alle.size * AUSSEN.size) / breite, nah)
    }

    /**
     * Ein Durchlauf des Punkte-Modells: Der Punkt ([cx],[cy]) des Fotos landet bei ([zx],[zy]) der Eingabe, das Foto wird um
     * [winkel] gerade gedreht und mit [s] skaliert. [kunst] = gezeichnetes Gesicht rund um das Foto, sonst Schwarz.
     * Rückgabe: 106 Punkte in Pixeln des Fotos.
     */
    private fun messen(feld: Feld, cx: Float, cy: Float, winkel: Float, s: Float, zx: Float, zy: Float, kunst: FloatArray?): FloatArray {
        val q = if (s < 1f) floor(1f / s).toInt().coerceIn(1, 64) else 1
        val f = feld.stufe(q)
        val c = cos(winkel) / s
        val n = sin(winkel) / s
        val saum = max(2f, min(f.w, f.h) * .06f)
        val fl = N * N
        for (y in 0 until N) for (x in 0 until N) {
            val dx = x - zx
            val dy = y - zy
            // Lage im Foto, umgerechnet auf die verkleinerte Fassung (Bildpunkt-Mitten)
            val sx = (cx + c * dx - n * dy + .5f) / q - .5f
            val sy = (cy + n * dx + c * dy + .5f) / q - .5f
            val x0 = floor(sx).toInt()
            val y0 = floor(sy).toInt()
            val fx = sx - x0
            val fy = sy - y0
            var r = 0f; var g = 0f; var b = 0f
            for (k in 0 until 4) {
                val gew = (if (k and 1 == 1) fx else 1f - fx) * (if (k shr 1 == 1) fy else 1f - fy)
                var xx = x0 + (k and 1)
                var yy = y0 + (k shr 1)
                if (kunst != null) {
                    xx = xx.coerceIn(0, f.w - 1); yy = yy.coerceIn(0, f.h - 1)
                } else if (xx < 0 || yy < 0 || xx >= f.w || yy >= f.h) continue
                val p = f.px[yy * f.w + xx]
                r += ((p shr 16) and 255) * gew; g += ((p shr 8) and 255) * gew; b += (p and 255) * gew
            }
            val o = y * N + x
            if (kunst != null) {
                // weicher Übergang vom Foto ins gezeichnete Gesicht
                val t = (min(min(sx, sy), min(f.w - 1 - sx, f.h - 1 - sy)) / (2 * saum)).coerceIn(0f, 1f)
                val m = t * t * (3 - 2 * t)
                r = r * m + kunst[o] * (1 - m); g = g * m + kunst[fl + o] * (1 - m); b = b * m + kunst[2 * fl + o] * (1 - m)
            }
            daten[o] = r; daten[fl + o] = g; daten[2 * fl + o] = b
        }
        puffer.clear()
        puffer.put(daten)
        puffer.flip()
        val roh = FloatArray(212)
        OnnxTensor.createTensor(umgebung, puffer, longArrayOf(1, 3, N.toLong(), N.toLong())).use { t ->
            punkteModell.run(mapOf(eingang to t)).use { (it.get(0) as OnnxTensor).floatBuffer.get(roh) }
        }
        val aus = FloatArray(212)
        for (i in 0 until 106) {
            val dx = (roh[2 * i] + 1f) * (N / 2) - zx
            val dy = (roh[2 * i + 1] + 1f) * (N / 2) - zy
            aus[2 * i] = cx + c * dx - n * dy
            aus[2 * i + 1] = cy + n * dx + c * dy
        }
        return aus
    }
}
