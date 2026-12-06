package de.nico.bildgalerie

import android.content.ContentUris
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder

/**
 * Bereich „Neu“: Fotos aus der normalen Handy-Galerie in die App übernehmen.
 *  1. Foto wird in den versteckten Bilder-Ordner kopiert (Unterordner „Neu_vom_Handy“, mit .nomedia)
 *  2. erst wenn die Kopie vollständig ist, wird das Original aus der Galerie gelöscht
 *  3. im Hintergrund an den PC übertragen; der PC sucht passende Ordner (Gesicht, Zähne, Körper …)
 */
object Neu {
    @Volatile var laeuft = false
    @Volatile var text = ""

    private val BILDER = MediaStore.Images.Media.EXTERNAL_CONTENT_URI

    fun zielOrdner(ctx: Context): File {
        val q = Prefs(ctx).quellen.firstOrNull()
        val basis = if (q != null) File(q) else File(Environment.getExternalStorageDirectory(), ".privacy_safe/picture")
        val d = File(basis, "Neu_vom_Handy")
        d.mkdirs()
        val nm = File(d, ".nomedia")
        if (!nm.exists()) try { nm.createNewFile() } catch (_: Exception) {}
        return d
    }

    /** Fotos der normalen (nicht versteckten) Galerie, neueste zuerst. */
    fun galerie(ctx: Context): JSONArray {
        val arr = JSONArray()
        val ausser = Prefs(ctx).quellen
        val proj = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, "bucket_display_name",
            "datetaken", MediaStore.Images.Media.DATE_MODIFIED, MediaStore.Images.Media.SIZE, MediaStore.Images.Media.DATA)
        ctx.contentResolver.query(BILDER, proj, null, null, "${MediaStore.Images.Media.DATE_MODIFIED} DESC")?.use { c ->
            while (c.moveToNext()) {
                val pfad = c.getString(6) ?: continue
                if (ausser.any { pfad.startsWith("$it/") } || pfad.contains("/.")) continue
                val taken = if (c.isNull(3)) 0L else c.getLong(3)
                val t = if (taken > 0) taken / 1000 else c.getLong(4)
                arr.put(JSONObject().put("m", c.getLong(0)).put("n", c.getString(1) ?: "")
                    .put("a", c.getString(2) ?: "Sonstige").put("t", t).put("g", c.getLong(5)))
            }
        }
        return arr
    }

    fun pfad(ctx: Context, m: Long): String? =
        ctx.contentResolver.query(BILDER, arrayOf(MediaStore.Images.Media.DATA), "${MediaStore.Images.Media._ID}=?", arrayOf(m.toString()), null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }

    /** → (übernommen, nicht möglich, noch in der Galerie sichtbar) */
    @Synchronized
    fun uebernehmen(ctx: Context, medien: List<Long>): Triple<Int, Int, Int> {
        val store = Store.get(ctx)
        val ziel = zielOrdner(ctx)
        var ok = 0
        var fehler = 0
        var sichtbar = 0
        for (m in medien) {
            val info = ctx.contentResolver.query(BILDER, arrayOf(MediaStore.Images.Media.DATA, "datetaken"),
                "${MediaStore.Images.Media._ID}=?", arrayOf(m.toString()), null)
                ?.use { if (it.moveToFirst() && !it.isNull(0)) it.getString(0) to (if (it.isNull(1)) 0L else it.getLong(1)) else null }
            if (info == null) { fehler++; continue }
            val f = File(info.first)
            if (!f.isFile) { fehler++; continue }
            var neu = File(ziel, f.name)
            var k = 1
            while (neu.exists()) { neu = File(ziel, "${k}_${f.name}"); k++ }
            val t = if (info.second > 0) info.second else f.lastModified()
            try {
                f.copyTo(neu)
                if (neu.length() != f.length()) throw IllegalStateException("Kopie unvollständig")
            } catch (e: Exception) {
                neu.delete(); fehler++; continue
            }
            neu.setLastModified(t)
            // Original erst jetzt aus der Galerie entfernen – die Kopie ist sicher da
            try { ctx.contentResolver.delete(ContentUris.withAppendedId(BILDER, m), null, null) } catch (_: Exception) {}
            if (f.exists()) try { f.delete() } catch (_: Exception) {}
            MediaScannerConnection.scanFile(ctx, arrayOf(f.absolutePath), null, null)
            if (f.exists()) sichtbar++
            store.neuEinfuegen(neu.name, neu.length(), neu.absolutePath, t)
            ok++
        }
        return Triple(ok, fehler, sichtbar)
    }

    private fun post(url: String, code: String, body: String): Pair<Int, String> {
        val c = Importer.verbindung(url, code)
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val rc = c.responseCode
        val txt = (if (rc in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        c.disconnect()
        return rc to txt
    }

    /** Noch nicht übertragene neue Fotos an den PC schicken; danach tragen sie die Nummer des PCs. */
    @Synchronized
    fun uebertragen(ctx: Context, base: String, code: String, status: (String) -> Unit): Int {
        val store = Store.get(ctx)
        val offen = store.neuNichtHochgeladen()
        var n = 0
        for ((i, e) in offen.withIndex()) {
            val (id, pfad, name) = e
            val f = File(pfad)
            if (!f.isFile) continue
            status("Übertrage neue Fotos an den PC ${i + 1} / ${offen.size} …")
            val c = Importer.verbindung("$base/api/neu/hochladen?name=" + URLEncoder.encode(name, "UTF-8") +
                "&size=${f.length()}&mtime=${f.lastModified() / 1000}", code)
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/octet-stream")
            c.setFixedLengthStreamingMode(f.length())
            f.inputStream().use { ins -> c.outputStream.use { ins.copyTo(it) } }
            val rc = c.responseCode
            if (rc == 403) { c.disconnect(); throw IllegalStateException("Falscher Code") }
            if (rc != 200) { c.disconnect(); continue }
            val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            c.disconnect()
            val pcId = j.getLong("id")
            store.idUmschreiben(id, pcId)
            File(ctx.cacheDir, "thumbs/$id.jpg").renameTo(File(ctx.cacheDir, "thumbs/$pcId.jpg"))
            n++
        }
        return n
    }

    /** Einträge von Fotos, die der PC noch nicht kennt (negative Nummer), nicht an den PC schicken. */
    fun lokaleWeg(raus: JSONObject) {
        for (k in listOf("zuord", "abgelehnt")) {
            val a = raus.optJSONArray(k) ?: continue
            val b = JSONArray()
            for (i in 0 until a.length()) { val z = a.getJSONArray(i); if (z.getLong(0) >= 0) b.put(z) }
            raus.put(k, b)
        }
    }

    /** Im Hintergrund: übertragen und beim PC passende Ordner suchen lassen. */
    fun start(ctx: Context) {
        synchronized(this) {
            if (laeuft) return
            laeuft = true
        }
        Thread {
            try { arbeiten(ctx.applicationContext) } finally { laeuft = false }
        }.start()
    }

    private fun arbeiten(ctx: Context) {
        val prefs = Prefs(ctx)
        if (prefs.pc.isBlank()) { text = "PC noch nicht eingerichtet – Vorschläge gibt es nach dem Einrichten unter „Mehr“."; return }
        val base = Importer.basis(prefs.pc)
        val store = Store.get(ctx)
        try {
            text = "Verbinde mit dem PC …"
            val n = uebertragen(ctx, base, prefs.code) { text = it }
            val ids = store.neuZuPruefen()
            if (ids.isEmpty()) {
                text = if (store.neuNichtHochgeladen().isNotEmpty()) "Nicht alle Fotos konnten übertragen werden – läuft die neueste Version des PC-Programms?"
                else if (n > 0) "$n Fotos an den PC übertragen." else ""
                return
            }
            text = "PC sucht passende Ordner für ${ids.size} Fotos …"
            val (rc, _) = post("$base/api/neu/vorschlaege", prefs.code, JSONObject().put("ids", JSONArray(ids)).toString())
            if (rc != 200) { text = "PC antwortet nicht richtig (Fehler $rc). Läuft die neueste Version des PC-Programms?"; return }
            val ende = System.currentTimeMillis() + 30 * 60 * 1000L
            var j: JSONObject
            do {
                Thread.sleep(2000)
                val c = Importer.verbindung("$base/api/neu/status?ids=" + ids.joinToString(","), prefs.code)
                j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                c.disconnect()
                if (j.optString("text").isNotBlank()) text = "PC: " + j.optString("text")
            } while (j.optBoolean("laeuft") && System.currentTimeMillis() < ende)
            val v = j.optJSONArray("vorschlaege") ?: JSONArray()
            store.neuVorschlaegeSpeichern(ids, v)
            val mit = (0 until v.length()).map { v.getJSONArray(it).getLong(0) }.toSet().size
            text = "Fertig ✓ Vorschläge für $mit von ${ids.size} neuen Fotos."
        } catch (e: Exception) {
            text = "PC nicht erreichbar – die Fotos werden beim nächsten Abgleich übertragen und geprüft."
        }
    }
}
