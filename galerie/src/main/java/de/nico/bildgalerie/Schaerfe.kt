package de.nico.bildgalerie

import android.content.Context
import java.io.File
import kotlin.math.ln

/**
 * Bildschärfe der unsortierten Bilder, direkt auf dem Handy gemessen (0 = sehr unscharf, 100 = sehr scharf).
 * Gemessen wird, wie viele feine Kanten das Bild hat (Laplace-Filter). Das Bild wird in 6×6 Bereiche geteilt und
 * das schärfste Viertel zählt – so gilt ein Porträt mit unscharfem Hintergrund trotzdem als scharf.
 */
object Schaerfe {
    @Volatile var laeuft = false
    @Volatile var fertig = 0
    @Volatile var gesamt = 0

    fun start(ctx: Context) {
        synchronized(this) {
            if (laeuft) return
            laeuft = true
        }
        Thread { arbeiten(ctx.applicationContext) }.apply { priority = Thread.MIN_PRIORITY }.start()
    }

    private fun arbeiten(ctx: Context) {
        val store = Store.get(ctx)
        try {
            val offen = store.ohneSchaerfe()
            gesamt = offen.size
            fertig = 0
            val puffer = ArrayList<Pair<Long, Double>>()
            for ((id, pfad) in offen) {
                val w = try { messen(File(pfad)) } catch (_: Throwable) { -1.0 }
                puffer.add(id to w)
                fertig++
                if (puffer.size >= 20) { store.schaerfeSpeichern(puffer); puffer.clear() }
            }
            if (puffer.isNotEmpty()) store.schaerfeSpeichern(puffer)
        } catch (_: Throwable) {
        } finally {
            laeuft = false
        }
    }

    fun messen(f: File): Double {
        val bmp = Bilder.laden(f, 800) ?: return -1.0
        val w = bmp.width
        val h = bmp.height
        if (w < 16 || h < 16) { bmp.recycle(); return -1.0 }
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        bmp.recycle()
        val g = FloatArray(w * h)
        for (i in px.indices) {
            val c = px[i]
            g[i] = 0.299f * ((c shr 16) and 255) + 0.587f * ((c shr 8) and 255) + 0.114f * (c and 255)
        }
        val n = 6
        val sum = DoubleArray(n * n)
        val sum2 = DoubleArray(n * n)
        val anz = IntArray(n * n)
        for (y in 1 until h - 1) {
            val ty = y * n / h
            var i = y * w + 1
            for (x in 1 until w - 1) {
                val l = (g[i - 1] + g[i + 1] + g[i - w] + g[i + w] - 4f * g[i]).toDouble()
                val t = ty * n + x * n / w
                sum[t] += l
                sum2[t] += l * l
                anz[t]++
                i++
            }
        }
        val v = (0 until n * n).filter { anz[it] > 0 }
            .map { val m = sum[it] / anz[it]; sum2[it] / anz[it] - m * m }
            .sortedDescending()
        if (v.isEmpty()) return -1.0
        val oben = v.take(maxOf(1, v.size / 4)).average()
        val s = (ln(oben.coerceAtLeast(1.0)) - ln(20.0)) / (ln(2000.0) - ln(20.0)) * 100.0
        return s.coerceIn(0.0, 100.0)
    }
}
