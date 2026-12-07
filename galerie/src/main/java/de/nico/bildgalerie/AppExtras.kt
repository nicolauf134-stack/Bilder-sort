package de.nico.bildgalerie

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.random.Random

/**
 * Zusatzfunktionen der App 1.11: Wisch-Duell, Sternenhimmel, „Zuletzt hinzugefügt“, Bild verbessern.
 * Neue Daten liegen in einer eigenen Tabelle (duell) – bestehende Tabellen werden nicht verändert.
 * Fotos aus dem Ordner „Explizit“ kommen hier nirgends vor.
 */
object AppExtras {
    @Volatile private var bereit = false
    @Volatile var abgleichLaeuft = false
    @Volatile var abgleichText = ""

    private fun db(ctx: Context) = Store.get(ctx).writableDatabase

    private fun tabelle(ctx: Context) {
        if (bereit) return
        db(ctx).execSQL("""CREATE TABLE IF NOT EXISTS duell(id INTEGER PRIMARY KEY AUTOINCREMENT, a INTEGER, b INTEGER,
                           gewinner INTEGER, zeit REAL, gesendet INTEGER DEFAULT 0)""")
        bereit = true
    }

    /** Fotos, die nie gezeigt werden: Ordner „Explizit“ */
    private fun gesperrtSql() =
        "SELECT a.image_id FROM assign a JOIN persons p ON p.id=a.person_id WHERE lower(p.name)='explizit'"

    private fun ids(ctx: Context, sql: String, vararg a: String): List<Long> =
        Store.get(ctx).readableDatabase.rawQuery(sql, a).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }

    // ---------------- Zuletzt hinzugefügt ----------------
    /** Die 100 neuesten Fotos (höchste Nummern) – als Ansicht, die Originale bleiben, wo sie sind. */
    fun zuletzt(ctx: Context): JSONArray =
        JSONArray(ids(ctx, "SELECT id FROM images WHERE path IS NOT NULL AND id NOT IN (${gesperrtSql()}) ORDER BY id DESC LIMIT 100"))

    // ---------------- Wisch-Duell ----------------
    fun paar(ctx: Context): JSONObject {
        tabelle(ctx)
        val s = Store.get(ctx)
        repeat(25) {
            val a = ids(ctx, "SELECT id FROM images WHERE path IS NOT NULL AND id NOT IN (${gesperrtSql()}) ORDER BY RANDOM() LIMIT 1")
                .firstOrNull() ?: return JSONObject().put("fehler", "Noch keine Fotos in der App")
            var b: Long? = null
            if (Random.nextFloat() < 0.55f) {
                // ähnliches Foto (vom PC berechnet), aber kein fast gleiches
                val l = s.aehnlich(a, "g")
                val kand = (0 until l.length()).map { l.getJSONObject(it) }.filter { it.getDouble("s") in 0.70..0.965 }
                if (kand.isNotEmpty()) b = kand.random().getLong("id")
            }
            if (b == null) b = ids(ctx, "SELECT id FROM images WHERE path IS NOT NULL AND id<>? AND id NOT IN (${gesperrtSql()}) ORDER BY RANDOM() LIMIT 1",
                a.toString()).firstOrNull()
            if (b == null || b == a) return@repeat
            if (ids(ctx, "SELECT 1 FROM duell WHERE (a=? AND b=?) OR (a=? AND b=?)", a.toString(), b.toString(), b.toString(), a.toString()).isNotEmpty()) return@repeat
            if (ids(ctx, "SELECT 1 FROM (${gesperrtSql()}) g WHERE g.image_id=?", b.toString()).isNotEmpty()) return@repeat
            return JSONObject().put("a", a).put("b", b).put("anzahl", anzahl(ctx))
        }
        return JSONObject().put("fehler", "Kein passendes Paar gefunden")
    }

    fun anzahl(ctx: Context): Long {
        tabelle(ctx)
        return ids(ctx, "SELECT COUNT(*) FROM duell").firstOrNull() ?: 0L
    }

    fun speichern(ctx: Context, a: Long, b: Long, gewinner: Long) {
        tabelle(ctx)
        db(ctx).execSQL("INSERT INTO duell(a,b,gewinner,zeit,gesendet) VALUES(?,?,?,?,0)", arrayOf<Any>(a, b, gewinner, Store.jetzt()))
    }

    fun zurueck(ctx: Context) {
        tabelle(ctx)
        db(ctx).execSQL("DELETE FROM duell WHERE id=(SELECT MAX(id) FROM duell WHERE gesendet=0)")
    }

    /** Lieblingsfotos: vom PC gelernter Geschmack (falls schon abgeglichen), sonst die häufigsten Duell-Gewinner. */
    fun beste(ctx: Context): JSONObject {
        tabelle(ctx)
        val vorhanden = HashSet(ids(ctx, "SELECT id FROM images WHERE path IS NOT NULL"))
        val f = File(ctx.filesDir, "geschmack_beste.json")
        if (f.exists()) try {
            val l = JSONObject(f.readText()).getJSONArray("bilder")
            val out = JSONArray()
            for (i in 0 until l.length()) {
                val o = l.getJSONObject(i)
                if (o.getLong("id") in vorhanden) out.put(o)
                if (out.length() >= 60) break
            }
            if (out.length() > 0) return JSONObject().put("bilder", out).put("quelle", "pc")
        } catch (_: Exception) {}
        val out = JSONArray()
        Store.get(ctx).readableDatabase.rawQuery(
            """SELECT gewinner, COUNT(*) n FROM duell WHERE gewinner IN (a,b) GROUP BY gewinner ORDER BY n DESC LIMIT 60""", null
        ).use { c -> while (c.moveToNext()) if (c.getLong(0) in vorhanden) out.put(JSONObject().put("id", c.getLong(0)).put("p", c.getInt(1))) }
        return JSONObject().put("bilder", out).put("quelle", "handy")
    }

    // ---------------- Abgleich mit dem PC (im Hintergrund beim Öffnen der App) ----------------
    fun abgleich(ctx: Context, erzwingen: Boolean = false) {
        val prefs = Prefs(ctx)
        if (prefs.pc.isBlank() || abgleichLaeuft) return
        abgleichLaeuft = true
        Thread {
            try {
                tabelle(ctx)
                val base = Importer.basis(prefs.pc)
                // 1) Duelle an den PC
                val offen = JSONArray()
                val idsOffen = ArrayList<Long>()
                Store.get(ctx).readableDatabase.rawQuery("SELECT id,a,b,gewinner,zeit FROM duell WHERE gesendet=0", null).use { c ->
                    while (c.moveToNext()) {
                        idsOffen += c.getLong(0)
                        offen.put(JSONArray().put(c.getLong(1)).put(c.getLong(2)).put(c.getLong(3)).put(c.getDouble(4)))
                    }
                }
                if (offen.length() > 0) {
                    val c = Importer.verbindung("$base/api/duell/import", prefs.code)
                    c.connectTimeout = 3000; c.readTimeout = 60000
                    c.requestMethod = "POST"; c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    c.outputStream.use { it.write(JSONObject().put("duelle", offen).toString().toByteArray()) }
                    if (c.responseCode == 200) {
                        db(ctx).execSQL("UPDATE duell SET gesendet=1 WHERE id IN (${idsOffen.joinToString(",")})")
                        abgleichText = "${offen.length()} Duelle an den PC gesendet"
                    }
                    c.disconnect()
                }
                // 2) gelernter Geschmack + Sternenhimmel (höchstens alle 3 Stunden, außer erzwungen)
                val sp = ctx.getSharedPreferences("extras", Context.MODE_PRIVATE)
                if (erzwingen || offen.length() > 0 || System.currentTimeMillis() - sp.getLong("geladen", 0) > 3 * 3600_000L) {
                    holen(base, prefs.code, "/api/duell/beste?n=300")?.let { File(ctx.filesDir, "geschmack_beste.json").writeText(it) }
                    holen(base, prefs.code, "/api/studio/himmel")?.let { File(ctx.filesDir, "himmel.json").writeText(it) }
                    sp.edit().putLong("geladen", System.currentTimeMillis()).apply()
                }
            } catch (_: Exception) {
                // PC nicht erreichbar – beim nächsten Öffnen erneut
            } finally {
                abgleichLaeuft = false
            }
        }.start()
    }

    private fun holen(base: String, code: String, pfad: String): String? = try {
        val c = Importer.verbindung(base + pfad, code)
        c.connectTimeout = 3000; c.readTimeout = 60000
        val t = if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else null
        c.disconnect(); t
    } catch (_: Exception) { null }

    /** Sternenhimmel (vom PC berechnet, auf dem Handy zwischengespeichert) – nur Fotos, die es in der App gibt. */
    fun himmel(ctx: Context): String {
        val f = File(ctx.filesDir, "himmel.json")
        if (!f.exists()) return "{\"fehlt\":true}"
        val gesperrt = HashSet(ids(ctx, gesperrtSql()))
        val vorhanden = HashSet(ids(ctx, "SELECT id FROM images WHERE path IS NOT NULL"))
        val d = JSONObject(f.readText())
        val ids = d.getJSONArray("ids"); val x = d.getJSONArray("x"); val y = d.getJSONArray("y"); val c = d.getJSONArray("c")
        val nIds = JSONArray(); val nx = JSONArray(); val ny = JSONArray(); val nc = JSONArray()
        for (i in 0 until ids.length()) {
            val id = ids.getLong(i)
            if (id !in vorhanden || id in gesperrt) continue
            nIds.put(id); nx.put(x.get(i)); ny.put(y.get(i)); nc.put(c.get(i))
        }
        return JSONObject().put("ids", nIds).put("x", nx).put("y", ny).put("c", nc).put("cl", d.getJSONArray("cl"))
            .put("stand", f.lastModified()).toString()
    }

    // ---------------- Bild verbessern (als Kopie neben dem Original) ----------------
    /** Legt eine verbesserte Kopie neben dem Original ab (…_verbessert.jpg). Das Original wird nur gelesen. */
    fun verbessern(ctx: Context, id: Long, art: String): JSONObject {
        if (id in HashSet(ids(ctx, gesperrtSql()))) throw IllegalArgumentException("Dieses Foto ist gesperrt")
        val pfad = Store.get(ctx).pfad(id) ?: throw IllegalArgumentException("Original nicht gefunden")
        val quelle = File(pfad)
        val bmp = Bilder.laden(quelle, 3200) ?: throw IllegalArgumentException("Bild nicht lesbar")   // dreht bereits richtig
        val aus = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
        // Helligkeit messen (kleine Stichprobe)
        val klein = Bitmap.createScaledBitmap(bmp, 64, 64, true)
        var summe = 0.0; var lo = 255; var hi = 0
        val px = IntArray(64 * 64); klein.getPixels(px, 0, 64, 0, 0, 64, 64)
        val hist = IntArray(256)
        for (p in px) { val l = (((p shr 16) and 255) * 299 + ((p shr 8) and 255) * 587 + (p and 255) * 114) / 1000; hist[l]++; summe += l }
        var acc = 0; for (i in 0..255) { acc += hist[i]; if (acc > px.size * 0.01) { lo = i; break } }
        acc = 0; for (i in 255 downTo 0) { acc += hist[i]; if (acc > px.size * 0.01) { hi = i; break } }
        val mittel = summe / px.size
        val cm = ColorMatrix()
        if (art == "auto" || art == "hell") {
            // Kontrast strecken (lo..hi → 0..255) und dunkle Fotos aufhellen
            val spanne = maxOf(40, hi - lo)
            val k = 255f / spanne
            val off = -lo * k
            cm.postConcat(ColorMatrix(floatArrayOf(k, 0f, 0f, 0f, off, 0f, k, 0f, 0f, off, 0f, 0f, k, 0f, off, 0f, 0f, 0f, 1f, 0f)))
            val extra = if (art == "hell") 28f else if (mittel < 100) ((110 - mittel) * 0.5).toFloat() else 0f
            if (extra > 0) cm.postConcat(ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, extra, 0f, 1f, 0f, 0f, extra, 0f, 0f, 1f, 0f, extra, 0f, 0f, 0f, 1f, 0f)))
            cm.postConcat(ColorMatrix().apply { setSaturation(1.08f) })
        }
        if (art == "warm") cm.postConcat(ColorMatrix(floatArrayOf(1.06f, 0f, 0f, 0f, 4f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 0.92f, 0f, -4f, 0f, 0f, 0f, 1f, 0f)))
        Canvas(aus).drawBitmap(bmp, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(cm) })
        bmp.recycle(); klein.recycle()
        val fertig = if (art == "auto" || art == "scharf") schaerfen(aus, if (art == "scharf") 0.9f else 0.5f) else aus
        val ziel = File(quelle.parentFile, quelle.nameWithoutExtension + "_" + art + "_verbessert.jpg")
        ziel.outputStream().use { fertig.compress(Bitmap.CompressFormat.JPEG, 93, it) }
        // Vorschau für den Vorher/Nachher-Vergleich
        val vs = 1400f / maxOf(fertig.width, fertig.height)
        val vor = if (vs < 1f) Bitmap.createScaledBitmap(fertig, (fertig.width * vs).toInt(), (fertig.height * vs).toInt(), true) else fertig
        val bo = ByteArrayOutputStream(); vor.compress(Bitmap.CompressFormat.JPEG, 85, bo)
        return JSONObject().put("ok", true).put("datei", ziel.name)
            .put("ordner", ziel.parent?.replace("/storage/emulated/0", "Interner Speicher"))
            .put("vorschau", "data:image/jpeg;base64," + Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP))
    }

    /** Einfaches Nachschärfen (Unscharf-Maskieren) */
    private fun schaerfen(b: Bitmap, staerke: Float): Bitmap {
        val w = b.width; val h = b.height
        val klein = Bitmap.createScaledBitmap(b, maxOf(1, w / 3), maxOf(1, h / 3), true)
        val unscharf = Bitmap.createScaledBitmap(klein, w, h, true)
        klein.recycle()
        val o = IntArray(w); val u = IntArray(w)
        val aus = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        for (y in 0 until h) {
            b.getPixels(o, 0, w, 0, y, w, 1); unscharf.getPixels(u, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                val p = o[x]; val q = u[x]
                val r0 = (p shr 16) and 255; val g0 = (p shr 8) and 255; val b0 = p and 255
                val r = (r0 + staerke * (r0 - ((q shr 16) and 255))).toInt().coerceIn(0, 255)
                val g = (g0 + staerke * (g0 - ((q shr 8) and 255))).toInt().coerceIn(0, 255)
                val bb = (b0 + staerke * (b0 - (q and 255))).toInt().coerceIn(0, 255)
                o[x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bb
            }
            aus.setPixels(o, 0, w, 0, y, w, 1)
        }
        unscharf.recycle(); b.recycle()
        return aus
    }
}
