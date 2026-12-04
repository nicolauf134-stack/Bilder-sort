package de.nico.bildsortierer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import java.io.File
import java.io.FileOutputStream
import kotlin.math.sqrt

/** Gruppiert Gesichter nach Ähnlichkeit zu Personen. */
object Clusterer {

    private fun dot(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in a.indices) s += a[i] * b[i]
        return s
    }

    private fun normalized(v: FloatArray): FloatArray {
        var n = 0f
        for (x in v) n += x * x
        n = sqrt(n).coerceAtLeast(1e-6f)
        return FloatArray(v.size) { v[it] / n }
    }

    fun run(ctx: Context, db: Db, threshold: Float, minImages: Int, stop: () -> Boolean, progress: (Int, Int, String) -> Unit): String {
        val faces = db.loadEmbeddings().sortedByDescending { it.area } // große, klare Gesichter zuerst
        if (faces.isEmpty()) return "Keine Gesichts-Fingerabdrücke vorhanden. Gesichtsmodell laden und Analyse (neu) starten."
        val n = faces.size

        // Alte Namen merken, damit sie beim Neu-Gruppieren erhalten bleiben
        val oldAssign = db.faceAssignments()
        val oldNames = db.listClusters().filter { it.name.isNotBlank() }.associate { it.id to it.name }

        // Durchgang 1: Leader-Clustering mit laufendem Mittelwert
        val sums = ArrayList<FloatArray>()
        val cents = ArrayList<FloatArray>()
        val counts = ArrayList<Int>()
        val born = ArrayList<Int>()
        val alive = ArrayList<Boolean>()
        for ((i, f) in faces.withIndex()) {
            if (stop()) return "Abgebrochen."
            var best = -1
            var bestSim = threshold
            for (k in cents.indices) {
                if (!alive[k]) continue
                val s = dot(f.emb, cents[k])
                if (s >= bestSim) { bestSim = s; best = k }
            }
            if (best < 0) {
                sums += f.emb.copyOf(); cents += f.emb; counts += 1; born += i; alive += true
            } else {
                val sm = sums[best]
                for (d in sm.indices) sm[d] += f.emb[d]
                cents[best] = normalized(sm); counts[best] = counts[best] + 1
            }
            // Einzelgänger regelmäßig verwerfen (spart Rechenzeit)
            if (i % 2000 == 1999) {
                for (k in cents.indices) if (alive[k] && counts[k] < 2 && i - born[k] > 4000) alive[k] = false
            }
            if (i % 500 == 0) progress(i, n * 2, "Gruppiere Gesichter … (${cents.count()} Kandidaten)")
        }

        // Durchgang 2: jedes Gesicht dem besten endgültigen Zentrum zuordnen
        val keep = cents.indices.filter { alive[it] && counts[it] >= 2 }
        val assign = IntArray(n) { -1 }
        val sim = FloatArray(n)
        for (i in 0 until n) {
            if (stop()) return "Abgebrochen."
            var best = -1
            var bestSim = threshold
            for (k in keep) {
                val s = dot(faces[i].emb, cents[k])
                if (s >= bestSim) { bestSim = s; best = k }
            }
            assign[i] = best; sim[i] = bestSim
            if (i % 500 == 0) progress(n + i, n * 2, "Ordne Gesichter zu …")
        }

        // Bilder je Gruppe zählen, kleine Gruppen verwerfen
        val imagesPer = HashMap<Int, MutableSet<Long>>()
        for (i in 0 until n) if (assign[i] >= 0) imagesPer.getOrPut(assign[i]) { HashSet() }.add(faces[i].imageId)
        val ordered = imagesPer.entries.filter { it.value.size >= minImages }.sortedByDescending { it.value.size }
        val newId = HashMap<Int, Int>()
        ordered.forEachIndexed { idx, e -> newId[e.key] = idx + 1 }

        val finalAssign = HashMap<Long, Int>()
        val rep = HashMap<Int, Pair<Long, Float>>()
        val votes = HashMap<Int, HashMap<Int, Int>>()
        for (i in 0 until n) {
            val cid = newId[assign[i]] ?: continue
            finalAssign[faces[i].id] = cid
            val r = rep[cid]
            if (r == null || sim[i] > r.second) rep[cid] = faces[i].id to sim[i]
            val old = oldAssign[faces[i].id]
            if (old != null && oldNames.containsKey(old)) {
                val v = votes.getOrPut(cid) { HashMap() }
                v[old] = (v[old] ?: 0) + 1
            }
        }
        val rows = ordered.mapIndexed { idx, e ->
            val cid = idx + 1
            val inherited = votes[cid]?.maxByOrNull { it.value }?.key?.let { oldNames[it] } ?: ""
            Db.ClusterRow(cid, inherited, e.value.size, rep[cid]?.first ?: -1)
        }
        db.saveClusters(finalAssign, rows)

        // Vorschaubilder der Personen erzeugen (im App-Speicher)
        val dir = PathUtil.clusterThumbDir(ctx)
        dir.deleteRecursively(); dir.mkdirs()
        for ((i, c) in rows.take(400).withIndex()) {
            if (stop()) break
            if (i % 10 == 0) progress(i, rows.size.coerceAtMost(400), "Erzeuge Personen-Vorschau …")
            val info = db.faceInfo(c.repFace) ?: continue
            val bmp = Decoder.decodeOriented(File(info.first), 900) ?: continue
            try {
                val b = info.second
                val rect = Rect(
                    (b[0] * bmp.width).toInt(), (b[1] * bmp.height).toInt(),
                    (b[2] * bmp.width).toInt(), (b[3] * bmp.height).toInt()
                )
                val crop = Analyzer.cropSquare(bmp, rect, 0.25f) ?: continue
                val small = Bitmap.createScaledBitmap(crop, 160, 160, true)
                FileOutputStream(File(dir, "${c.id}.jpg")).use { small.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                if (small !== crop) small.recycle()
                if (crop !== bmp) crop.recycle()
            } finally {
                bmp.recycle()
            }
        }
        val named = rows.count { it.name.isNotBlank() }
        return "${rows.size} Personen gefunden ($named mit übernommenem Namen) aus $n Gesichtern.\n" +
            "Gib unten Namen ein und tippe auf „Namen speichern“."
    }
}
