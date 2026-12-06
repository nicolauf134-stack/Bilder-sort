package de.nico.bildgalerie

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Sicherung der Handy-Einstellungen am PC.
 *
 * Nach jedem erfolgreichen Abgleich schickt die App eine ZIP-Datei an den PC:
 *   einstellungen.json – Geheimzahl, Bilder-Ordner, PC-Adresse/Code, Abgleich-Stand …
 *   galerie.db         – Ordner, Zuordnungen, Favoriten, Papierkorb-Liste, Bereich „Neu“, Schärfe, Vorschläge
 *                        (ohne die Merkmale – die kommen beim nächsten Abgleich wieder vom PC)
 *   covers/…           – selbst festgelegte Ordner-Bilder
 * Nach einer Neuinstallation holt „Handy-Sicherung zurückholen“ alles wieder.
 * Die Fotos selbst liegen weiter in ihren Ordnern auf dem Handy und werden nicht übertragen.
 */
object HandySicherung {
    @Volatile var laeuft = false
    @Volatile var text = ""
    private const val PREFS = "galerie"
    private const val MIN_ABSTAND_MS = 10 * 60 * 1000L
    private val OHNE_TABELLEN = setOf("merkmal", "bild_tag", "android_metadata", "sqlite_sequence")
    private val GERAETE_PREFS = setOf("hs_zeit", "hs_erlaubt")

    fun zuletzt(ctx: Context): Long = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("hs_zeit", 0L)

    /**
     * Automatisch sichern ist nur erlaubt, wenn die App „echte“ Daten hat: bei einer schon benutzten App (Update) ja,
     * nach einer Neuinstallation erst nach dem Zurückholen oder nach „Jetzt sichern“ –
     * sonst würde eine leere App die gute Sicherung am PC überschreiben.
     */
    fun erlaubt(ctx: Context): Boolean = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("hs_erlaubt", false)

    fun init(ctx: Context) {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!sp.contains("hs_erlaubt")) sp.edit().putBoolean("hs_erlaubt", Store.get(ctx).anzahlBilder() > 0).apply()
    }

    fun erlauben(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("hs_erlaubt", true).apply()
    }

    /** Sofort sichern (Knopf „Jetzt sichern“) – schaltet auch das automatische Sichern ein. */
    fun jetztStart(ctx: Context) {
        if (laeuft) return
        laeuft = true
        text = "Sichere die Handy-Einstellungen am PC …"
        val app = ctx.applicationContext
        Thread {
            try {
                erlauben(app)
                text = if (hochladen(app)) "Gesichert ✓" else "Sichern hat nicht geklappt – läuft das PC-Programm (neueste Version)?"
            } catch (e: Exception) {
                text = "PC nicht erreichbar (${e.javaClass.simpleName})."
            } finally {
                laeuft = false
            }
        }.start()
    }

    /** Nach dem Abgleich: höchstens alle 10 Minuten (oder sofort, wenn erzwungen) an den PC schicken. */
    fun nachSync(ctx: Context, erzwingen: Boolean = false) {
        val app = ctx.applicationContext
        Thread {
            try {
                var n = 0
                while (Sync.laeuft && n++ < 3600) Thread.sleep(1000)
                if (!Sync.zuletztOk || !erlaubt(app)) return@Thread
                if (!erzwingen && System.currentTimeMillis() - zuletzt(app) < MIN_ABSTAND_MS) return@Thread
                hochladen(app)
            } catch (_: Exception) {
            }
        }.start()
    }

    @Synchronized
    fun hochladen(ctx: Context): Boolean {
        val prefs = Prefs(ctx)
        if (prefs.pc.isBlank()) return false
        val zip = File(ctx.cacheDir, "handy_sicherung.zip")
        try {
            packen(ctx, zip)
            val c = Importer.verbindung("${Importer.basis(prefs.pc)}/api/handy/sicherung", prefs.code)
            c.requestMethod = "POST"
            c.doOutput = true
            c.setFixedLengthStreamingMode(zip.length())
            c.setRequestProperty("Content-Type", "application/zip")
            zip.inputStream().use { ins -> c.outputStream.use { ins.copyTo(it) } }
            val ok = c.responseCode == 200
            c.disconnect()
            if (ok) ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong("hs_zeit", System.currentTimeMillis()).apply()
            return ok
        } finally {
            zip.delete()
        }
    }

    private fun packen(ctx: Context, ziel: File) {
        val store = Store.get(ctx)
        store.zusatzBereit()
        // Einstellungen
        val alle = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
        val ein = JSONObject()
        for ((k, v) in alle) {
            if (k in GERAETE_PREFS || v == null) continue
            val typ = when (v) { is Boolean -> "b"; is Int -> "i"; is Long -> "l"; is Float -> "f"; is Set<*> -> "s"; else -> "t" }
            ein.put(k, JSONObject().put("typ", typ).put("wert", if (v is Set<*>) JSONArray(v.map { it.toString() }) else v))
        }
        val info = JSONObject().put("zeit", System.currentTimeMillis()).put("geraet", "${Build.MANUFACTURER} ${Build.MODEL}")
            .put("version", 1).put("einstellungen", ein)
        // Datenbank ohne Merkmale als eigene kleine Datei
        val dbDatei = File(ctx.cacheDir, "sicherung.db")
        dbDatei.delete(); File(dbDatei.path + "-journal").delete()
        val db = store.readableDatabase
        val aus = SQLiteDatabase.openOrCreateDatabase(dbDatei, null)
        try {
            aus.beginTransaction()
            try {
                db.rawQuery("SELECT name, sql FROM sqlite_master WHERE type='table' AND sql IS NOT NULL", null).use { c ->
                    while (c.moveToNext()) {
                        val t = c.getString(0)
                        if (t in OHNE_TABELLEN) continue
                        aus.execSQL(c.getString(1))
                        kopieren(db, aus, t, spalten(db, t))
                    }
                }
                aus.setTransactionSuccessful()
            } finally {
                aus.endTransaction()
            }
        } finally {
            aus.close()
        }
        ZipOutputStream(FileOutputStream(ziel)).use { z ->
            z.putNextEntry(ZipEntry("einstellungen.json")); z.write(info.toString().toByteArray(Charsets.UTF_8)); z.closeEntry()
            z.putNextEntry(ZipEntry("galerie.db")); dbDatei.inputStream().use { it.copyTo(z) }; z.closeEntry()
            File(ctx.filesDir, "covers").listFiles()?.filter { it.isFile }?.forEach { f ->
                z.putNextEntry(ZipEntry("covers/${f.name}")); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
            }
        }
        dbDatei.delete()
    }

    private fun tabellen(db: SQLiteDatabase): List<String> =
        db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    private fun spalten(db: SQLiteDatabase, t: String): List<String> =
        db.rawQuery("PRAGMA table_info(\"$t\")", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(1)) } }

    /** Zeilen einer Tabelle von einer Datenbank in die andere kopieren (Ziel-Tabelle existiert schon). */
    private fun kopieren(von: SQLiteDatabase, nach: SQLiteDatabase, t: String, sp: List<String>) {
        if (sp.isEmpty()) return
        val liste = sp.joinToString(",") { "\"$it\"" }
        val st = nach.compileStatement("INSERT OR REPLACE INTO \"$t\"($liste) VALUES(${sp.joinToString(",") { "?" }})")
        von.rawQuery("SELECT $liste FROM \"$t\"", null).use { c ->
            while (c.moveToNext()) {
                st.clearBindings()
                for (k in sp.indices) {
                    when (c.getType(k)) {
                        android.database.Cursor.FIELD_TYPE_NULL -> st.bindNull(k + 1)
                        android.database.Cursor.FIELD_TYPE_INTEGER -> st.bindLong(k + 1, c.getLong(k))
                        android.database.Cursor.FIELD_TYPE_FLOAT -> st.bindDouble(k + 1, c.getDouble(k))
                        android.database.Cursor.FIELD_TYPE_BLOB -> st.bindBlob(k + 1, c.getBlob(k))
                        else -> st.bindString(k + 1, c.getString(k))
                    }
                }
                st.executeInsert()
            }
        }
        st.close()
    }

    /** Info über die Sicherung am PC: {vorhanden, zeit, groesse} */
    fun infoVomPc(ctx: Context): JSONObject {
        val prefs = Prefs(ctx)
        if (prefs.pc.isBlank()) return JSONObject().put("vorhanden", false).put("fehler", "PC-Adresse fehlt")
        return try {
            val c = Importer.verbindung("${Importer.basis(prefs.pc)}/api/handy/sicherung/info", prefs.code)
            c.connectTimeout = 4000; c.readTimeout = 8000
            if (c.responseCode == 403) return JSONObject().put("vorhanden", false).put("fehler", "Falscher Code")
            val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            c.disconnect(); j
        } catch (e: Exception) {
            JSONObject().put("vorhanden", false).put("fehler", "PC nicht erreichbar")
        }
    }

    fun wiederherstellenStart(ctx: Context, datei: String = "") {
        if (laeuft || Sync.laeuft || Importer.laeuft) return
        laeuft = true
        text = "Hole die Handy-Sicherung vom PC …"
        val app = ctx.applicationContext
        Thread {
            try {
                wiederherstellen(app, datei)
            } catch (e: Exception) {
                text = "Nicht geklappt (${e.javaClass.simpleName}: ${e.message}). Läuft das PC-Programm, gleiches WLAN, Code richtig?"
            } finally {
                laeuft = false
            }
        }.start()
    }

    private fun wiederherstellen(ctx: Context, datei: String) {
        val prefs = Prefs(ctx)
        val pc = prefs.pc
        val code = prefs.code
        if (pc.isBlank()) { text = "Erst PC-Adresse und Code eintragen."; return }
        val zip = File(ctx.cacheDir, "handy_sicherung_rein.zip")
        val c = Importer.verbindung("${Importer.basis(pc)}/api/handy/sicherung" +
            (if (datei.isNotBlank()) "?datei=" + java.net.URLEncoder.encode(datei, "UTF-8") else ""), code)
        when (c.responseCode) {
            200 -> c.inputStream.use { ins -> FileOutputStream(zip).use { ins.copyTo(it) } }
            403 -> { text = "Falscher Code. Bitte den Code aus dem schwarzen Fenster am PC eingeben."; return }
            404 -> { text = "Am PC ist noch keine Handy-Sicherung. (Sie entsteht beim Synchronisieren mit der neuen App-Version.)"; return }
            else -> { text = "PC antwortet nicht richtig (Fehler ${c.responseCode})."; return }
        }
        c.disconnect()
        text = "Stelle die Einstellungen wieder her …"
        val dbDatei = File(ctx.cacheDir, "sicherung_rein.db")
        var info: JSONObject? = null
        val covers = File(ctx.filesDir, "covers").apply { mkdirs() }
        ZipInputStream(zip.inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                when {
                    e.name == "einstellungen.json" -> info = JSONObject(z.readBytes().toString(Charsets.UTF_8))
                    e.name == "galerie.db" -> FileOutputStream(dbDatei).use { z.copyTo(it) }
                    e.name.startsWith("covers/") && !e.isDirectory -> {
                        val n = File(e.name).name
                        if (n.isNotBlank()) FileOutputStream(File(covers, n)).use { z.copyTo(it) }
                    }
                }
            }
        }
        zip.delete()
        val i = info ?: throw IllegalStateException("Sicherung ohne Einstellungen")
        if (!dbDatei.exists()) throw IllegalStateException("Sicherung ohne Datenbank")

        // Datenbank: Tabelle für Tabelle übernehmen (nur Spalten, die es in beiden gibt)
        val store = Store.get(ctx)
        store.zusatzBereit()
        val db = store.writableDatabase
        val alt = SQLiteDatabase.openDatabase(dbDatei.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            val hier = tabellen(db).toSet()
            db.beginTransaction()
            try {
                for (t in tabellen(alt)) {
                    if (t !in hier || t in OHNE_TABELLEN) continue
                    val sp = spalten(db, t).filter { it in spalten(alt, t).toSet() }
                    if (sp.isEmpty()) continue
                    db.execSQL("DELETE FROM \"$t\"")
                    kopieren(alt, db, t, sp)
                }
                // Papierkorb-Dateien liegen im App-Speicher und sind nach einer Neuinstallation weg
                val weg = ArrayList<Long>()
                db.rawQuery("SELECT image_id, pfad FROM papierkorb WHERE endgueltig=0", null).use { cur ->
                    while (cur.moveToNext()) if (cur.isNull(1) || !File(cur.getString(1)).exists()) weg += cur.getLong(0)
                }
                for (id in weg) db.execSQL("UPDATE papierkorb SET pfad=NULL, endgueltig=1 WHERE image_id=?", arrayOf<Any>(id))
                // Bilder, deren Datei es hier nicht gibt (z. B. anderes Handy): ohne Pfad → werden gesucht bzw. vom PC geladen
                val ohneDatei = ArrayList<Long>()
                db.rawQuery("SELECT id, path FROM images WHERE path IS NOT NULL", null).use { cur ->
                    while (cur.moveToNext()) if (!File(cur.getString(1)).exists()) ohneDatei += cur.getLong(0)
                }
                for (id in ohneDatei) db.execSQL("UPDATE images SET path=NULL WHERE id=?", arrayOf<Any>(id))
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } finally {
            alt.close()
            dbDatei.delete()
        }

        // Einstellungen (die gerade eingetippte PC-Adresse und den Code behalten)
        val ein = i.optJSONObject("einstellungen") ?: JSONObject()
        val ed = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        for (k in ein.keys()) {
            val o = ein.getJSONObject(k)
            when (o.getString("typ")) {
                "b" -> ed.putBoolean(k, o.getBoolean("wert"))
                "i" -> ed.putInt(k, o.getInt("wert"))
                "l" -> ed.putLong(k, o.getLong("wert"))
                "f" -> ed.putFloat(k, o.getDouble("wert").toFloat())
                "s" -> { val a = o.getJSONArray("wert"); ed.putStringSet(k, (0 until a.length()).map { a.getString(it) }.toSet()) }
                else -> ed.putString(k, o.getString("wert"))
            }
        }
        ed.putString("pc", pc).putString("code", code)
        ed.putLong("mv", 0L)  // Merkmale beim nächsten Abgleich neu vom PC laden
        ed.putBoolean("hs_erlaubt", true)
        ed.commit()
        prefs.coverVersion = prefs.coverVersion + 1
        File(ctx.cacheDir, "thumbs").deleteRecursively()

        // Bilder, deren Datei es auf diesem Handy nicht (mehr) gibt, lädt der nächste Abgleich vom PC
        val fehlend = store.anzahlFehlend()
        val zeit = java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.GERMANY).format(java.util.Date(i.optLong("zeit")))
        text = "Fertig ✓ Wiederhergestellt: Stand vom $zeit (${i.optString("geraet")}). " +
            "${store.anzahlBilder()} Bilder, ${store.personen().length()} Ordner." +
            (if (fehlend > 0) " $fehlend Bilder fehlen auf dem Handy – „Fehlende vom PC laden“ holt sie." else "") +
            " Jetzt einmal synchronisieren."
    }
}
