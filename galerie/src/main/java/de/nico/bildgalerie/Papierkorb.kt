package de.nico.bildgalerie

import android.content.Context
import java.io.File

/**
 * Papierkorb der Galerie: Gelöschte Bilder werden aus dem Bilder-Ordner in einen privaten Papierkorb-Ordner
 * der App verschoben (nicht in der Galerie sichtbar) und verschwinden aus allen Listen.
 * Nach [TAGE] Tagen werden sie endgültig vom Handy gelöscht. Bis dahin lassen sie sich wiederherstellen.
 * Am PC bleibt alles erhalten.
 */
object Papierkorb {
    const val TAGE = 30

    private fun ordner(ctx: Context): File {
        val d = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "papierkorb")
        d.mkdirs()
        val nm = File(d, ".nomedia")
        if (!nm.exists()) try { nm.createNewFile() } catch (_: Exception) {}
        return d
    }

    private fun verschieben(von: File, nach: File): Boolean {
        nach.parentFile?.mkdirs()
        val t = von.lastModified()
        if (von.renameTo(nach)) { nach.setLastModified(t); return true }
        return try {
            von.copyTo(nach, overwrite = true)
            if (von.delete()) { nach.setLastModified(t); true } else { nach.delete(); false }
        } catch (e: Exception) {
            nach.delete(); false
        }
    }

    private fun thumbWeg(ctx: Context, id: Long) {
        File(ctx.cacheDir, "thumbs/$id.jpg").delete()
    }

    /** → (in den Papierkorb gelegt, nicht möglich) */
    @Synchronized
    fun wegwerfen(ctx: Context, ids: List<Long>): Pair<Int, Int> {
        val store = Store.get(ctx)
        val ziel = ordner(ctx)
        var ok = 0
        var fehler = 0
        for (id in ids) {
            val p = store.pfad(id) ?: continue
            val f = File(p)
            if (!f.exists()) { store.inPapierkorb(id, p, p); ok++; continue }
            val nach = File(ziel, "${id}_${f.name}")
            if (verschieben(f, nach)) { store.inPapierkorb(id, nach.absolutePath, p); ok++ } else fehler++
        }
        return ok to fehler
    }

    @Synchronized
    fun wiederherstellen(ctx: Context, ids: List<Long>): Int {
        val store = Store.get(ctx)
        var n = 0
        for (id in ids) {
            val (pfad, alt, weg) = store.papierkorbEintrag(id) ?: continue
            if (weg || pfad == null) continue
            val von = File(pfad)
            if (pfad == alt) { store.ausPapierkorb(id, alt, von.lastModified()); n++; continue }
            if (!von.exists()) continue
            var nach = File(alt)
            var k = 1
            while (nach.exists()) { nach = File(File(alt).parentFile, "wieder${k}_" + File(alt).name); k++ }
            if (verschieben(von, nach)) { store.ausPapierkorb(id, nach.absolutePath, nach.lastModified()); n++ }
        }
        return n
    }

    @Synchronized
    fun endgueltig(ctx: Context, ids: List<Long>): Int {
        val store = Store.get(ctx)
        var n = 0
        for (id in ids) {
            val (pfad, alt, weg) = store.papierkorbEintrag(id) ?: continue
            if (weg) continue
            if (pfad != null && pfad != alt) File(pfad).delete()
            thumbWeg(ctx, id)
            store.papierkorbEndgueltig(id)
            n++
        }
        return n
    }

    /** Bilder, die länger als [TAGE] Tage im Papierkorb liegen, endgültig löschen. */
    fun aufraeumen(ctx: Context) {
        try {
            val alt = Store.get(ctx).papierkorbAbgelaufen(Store.jetzt() - TAGE * 86400.0)
            if (alt.isNotEmpty()) endgueltig(ctx, alt)
        } catch (_: Exception) {
        }
    }
}
