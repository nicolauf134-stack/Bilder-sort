package de.nico.bildgalerie

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.random.Random

/**
 * Datenbank der Galerie: Bilder (Pfad auf dem Handy), Personen-Ordner und Zuordnungen.
 * Die Ordner sind "virtuell": Die Originale bleiben, wo sie sind, und werden nur gelesen.
 *
 * Für den Abgleich mit dem PC merkt sich jede Änderung ihre Uhrzeit (Tabellen s_pers und s_zuord).
 * Beim Synchronisieren gewinnt bei Widersprüchen die neuere Änderung.
 *
 * Bilder im Papierkorb haben keinen Pfad (path = NULL) und tauchen deshalb in keiner Liste auf;
 * wo die Datei liegt, steht in der Tabelle papierkorb.
 */
class Store private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "galerie.db", null, 5) {

    companion object {
        @Volatile private var inst: Store? = null
        fun get(ctx: Context): Store = inst ?: synchronized(this) {
            inst ?: Store(ctx.applicationContext).also { inst = it }
        }

        fun jetzt(): Double = System.currentTimeMillis() / 1000.0
    }

    override fun onConfigure(db: SQLiteDatabase) {
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE images(id INTEGER PRIMARY KEY, name TEXT, size INTEGER, path TEXT, mtime INTEGER DEFAULT 0)")
        db.execSQL("CREATE TABLE persons(id INTEGER PRIMARY KEY, name TEXT, unwichtig INTEGER DEFAULT 0)")
        db.execSQL("CREATE TABLE assign(image_id INTEGER, person_id INTEGER, PRIMARY KEY(image_id, person_id))")
        db.execSQL("CREATE INDEX a_p ON assign(person_id)")
        syncTabellen(db)
        zusatzTabellen(db)
        gesichtTabellen(db)
    }

    private fun syncTabellen(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS s_pers(id INTEGER PRIMARY KEY, name TEXT, n_zeit REAL DEFAULT 0,
                      weg INTEGER DEFAULT 0, w_zeit REAL DEFAULT 0, unwichtig INTEGER DEFAULT 0)""")
        db.execSQL("CREATE TABLE IF NOT EXISTS s_zuord(image_id INTEGER, person_id INTEGER, da INTEGER, zeit REAL, PRIMARY KEY(image_id, person_id))")
        db.execSQL("CREATE INDEX IF NOT EXISTS sz_zeit ON s_zuord(zeit)")
        db.execSQL("CREATE TABLE IF NOT EXISTS vorschlag(image_id INTEGER PRIMARY KEY, person_id INTEGER, sim REAL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS nein(image_id INTEGER, person_id INTEGER, PRIMARY KEY(image_id, person_id))")
        merkmalTabellen(db)
    }

    private fun merkmalTabellen(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS merkmal(image_id INTEGER PRIMARY KEY, daten TEXT)")
        db.execSQL("CREATE TABLE IF NOT EXISTS bild_tag(image_id INTEGER, tag INTEGER, p INTEGER)")
        db.execSQL("CREATE INDEX IF NOT EXISTS bt_tag ON bild_tag(tag)")
    }

    /** Papierkorb und Bildschärfe (ab Version 4) */
    private fun zusatzTabellen(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS papierkorb(image_id INTEGER PRIMARY KEY, pfad TEXT, alt TEXT, zeit REAL,
                      endgueltig INTEGER DEFAULT 0)""")
        db.execSQL("CREATE TABLE IF NOT EXISTS schaerfe(image_id INTEGER PRIMARY KEY, wert REAL)")
    }

    /** Vorschläge aus der Gesichtserkennung am Handy (ab Version 5). Die Gesichter selbst liegen in gesichter.db. */
    private fun gesichtTabellen(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS gesicht_vorschlag(image_id INTEGER PRIMARY KEY, person_id INTEGER, sim REAL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            syncTabellen(db)
            // Bisheriger Stand der App gilt als "geändert am Handy" (Zeit 1 > Zeit 0 des PCs)
            db.execSQL("INSERT OR IGNORE INTO s_pers(id,name,n_zeit,weg,w_zeit,unwichtig) SELECT id,name,1,0,0,unwichtig FROM persons")
            db.execSQL("INSERT OR IGNORE INTO s_zuord(image_id,person_id,da,zeit) SELECT image_id,person_id,1,1 FROM assign")
        }
        if (oldVersion < 3) merkmalTabellen(db)
        if (oldVersion < 4) zusatzTabellen(db)
        if (oldVersion < 5) gesichtTabellen(db)
    }

    private inline fun <T> tx(block: (SQLiteDatabase) -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val r = block(db)
            db.setTransactionSuccessful()
            return r
        } finally {
            db.endTransaction()
        }
    }

    private fun long(sql: String, vararg a: String): Long =
        readableDatabase.rawQuery(sql, a).use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L }

    // ---------------- Merken für den Abgleich ----------------
    private fun zMerk(db: SQLiteDatabase, img: Long, p: Long, da: Boolean, t: Double) {
        db.execSQL("INSERT OR REPLACE INTO s_zuord(image_id,person_id,da,zeit) VALUES(?,?,?,?)", arrayOf(img, p, if (da) 1 else 0, t))
    }

    private fun pNeuMerk(db: SQLiteDatabase, id: Long, name: String, unwichtig: Boolean, t: Double) {
        db.execSQL("INSERT OR REPLACE INTO s_pers(id,name,n_zeit,weg,w_zeit,unwichtig) VALUES(?,?,?,0,?,?)",
            arrayOf(id, name, t, t, if (unwichtig) 1 else 0))
    }

    private fun hat(db: SQLiteDatabase, img: Long, p: Long): Boolean =
        db.rawQuery("SELECT 1 FROM assign WHERE image_id=? AND person_id=?", arrayOf(img.toString(), p.toString())).use { it.moveToFirst() }

    private fun neueId(db: SQLiteDatabase): Long {
        // Am Handy angelegte Ordner bekommen Nummern ab 1 Milliarde → keine Überschneidung mit dem PC
        while (true) {
            val id = 1_000_000_000L + Random.nextLong(999_000_000L)
            val belegt = db.rawQuery("SELECT 1 FROM s_pers WHERE id=? UNION SELECT 1 FROM persons WHERE id=?",
                arrayOf(id.toString(), id.toString())).use { it.moveToFirst() }
            if (!belegt) return id
        }
    }

    // ---------------- Import ----------------
    /** Ersetzt alles durch die Sortierung vom PC. index: "name|größe" → Datei auf dem Handy. */
    fun importieren(personen: JSONArray, bilder: JSONArray, zuordnung: JSONArray, index: Map<String, File>): Pair<Int, Int> =
        tx { db ->
            for (t in listOf("assign", "persons", "images", "s_pers", "s_zuord", "vorschlag", "nein", "gesicht_vorschlag")) db.execSQL("DELETE FROM $t")
            for (i in 0 until personen.length()) {
                val p = personen.getJSONObject(i)
                val unw = p.optInt("unwichtig", 0)
                db.insert("persons", null, ContentValues().apply { put("id", p.getLong("id")); put("name", p.getString("name")); put("unwichtig", unw) })
                db.execSQL("INSERT INTO s_pers(id,name,n_zeit,weg,w_zeit,unwichtig) VALUES(?,?,0,0,0,?)", arrayOf(p.getLong("id"), p.getString("name"), unw))
            }
            var gefunden = 0
            var fehlend = 0
            val st = db.compileStatement("INSERT OR REPLACE INTO images(id,name,size,path,mtime) VALUES(?,?,?,?,?)")
            for (i in 0 until bilder.length()) {
                val b = bilder.getJSONArray(i)
                val id = b.getLong(0)
                val name = b.getString(1)
                val size = b.getLong(2)
                val f = index["$name|$size"]
                st.clearBindings()
                st.bindLong(1, id); st.bindString(2, name); st.bindLong(3, size)
                if (f != null) { st.bindString(4, f.absolutePath); st.bindLong(5, f.lastModified()); gefunden++ }
                else { st.bindNull(4); st.bindLong(5, 0); fehlend++ }
                st.executeInsert()
            }
            // Bilder im Papierkorb bleiben dort (und werden nicht wieder vom PC geladen)
            db.execSQL("UPDATE images SET path=NULL WHERE id IN (SELECT image_id FROM papierkorb)")
            val sa = db.compileStatement("INSERT OR IGNORE INTO assign(image_id,person_id) VALUES(?,?)")
            val sz = db.compileStatement("INSERT OR IGNORE INTO s_zuord(image_id,person_id,da,zeit) VALUES(?,?,1,0)")
            for (i in 0 until zuordnung.length()) {
                val z = zuordnung.getJSONArray(i)
                sa.bindLong(1, z.getLong(0)); sa.bindLong(2, z.getLong(1)); sa.executeInsert()
                sz.bindLong(1, z.getLong(0)); sz.bindLong(2, z.getLong(1)); sz.executeInsert()
            }
            gefunden to fehlend
        }

    fun fehlende(): List<Pair<Long, String>> =
        readableDatabase.rawQuery("SELECT id, name FROM images WHERE path IS NULL AND id NOT IN (SELECT image_id FROM papierkorb)", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) } }

    fun fehlendeMitGroesse(): List<Triple<Long, String, Long>> =
        readableDatabase.rawQuery("SELECT id, name, size FROM images WHERE path IS NULL AND id NOT IN (SELECT image_id FROM papierkorb)", null)
            .use { c -> buildList { while (c.moveToNext()) add(Triple(c.getLong(0), c.getString(1), c.getLong(2))) } }

    fun setzePfad(id: Long, path: String, mtime: Long) {
        writableDatabase.update("images", ContentValues().apply { put("path", path); put("mtime", mtime) }, "id=?", arrayOf(id.toString()))
    }

    // ---------------- Abfragen ----------------
    fun anzahlBilder() = long("SELECT COUNT(*) FROM images WHERE path IS NOT NULL")
    fun anzahlFehlend() = long("SELECT COUNT(*) FROM images WHERE path IS NULL AND id NOT IN (SELECT image_id FROM papierkorb)")
    fun anzahlZugeordnet() = long("""SELECT COUNT(DISTINCT a.image_id) FROM assign a JOIN persons p ON p.id=a.person_id
                                     JOIN images i ON i.id=a.image_id AND i.path IS NOT NULL WHERE p.unwichtig=0""")
    fun anzahlOhne() = long("SELECT COUNT(*) FROM images WHERE path IS NOT NULL AND id NOT IN (SELECT image_id FROM assign)")
    fun anzahlVorschlaege() = long("""SELECT COUNT(*) FROM images i WHERE i.path IS NOT NULL AND i.id NOT IN (SELECT image_id FROM assign)
                                      AND (EXISTS (SELECT 1 FROM vorschlag v WHERE v.image_id=i.id
                                                   AND v.person_id IN (SELECT id FROM persons WHERE unwichtig=0))
                                        OR EXISTS (SELECT 1 FROM gesicht_vorschlag g WHERE g.image_id=i.id
                                                   AND g.person_id IN (SELECT id FROM persons WHERE unwichtig=0)))""")
    fun maxBild() = long("SELECT MAX(id) FROM images")

    fun personen(): JSONArray {
        val arr = JSONArray()
        readableDatabase.rawQuery(
            """SELECT p.id, p.name, p.unwichtig, COUNT(i.id) FROM persons p
               LEFT JOIN assign a ON a.person_id=p.id LEFT JOIN images i ON i.id=a.image_id AND i.path IS NOT NULL
               GROUP BY p.id ORDER BY COUNT(i.id) DESC, p.id""", null
        ).use { c ->
            while (c.moveToNext()) arr.put(
                JSONObject().put("id", c.getLong(0)).put("name", c.getString(1))
                    .put("unwichtig", c.getInt(2) == 1).put("anzahl", c.getInt(3))
            )
        }
        return arr
    }

    private fun liste(sql: String, vararg a: String): JSONArray {
        val arr = JSONArray()
        readableDatabase.rawQuery(sql, a).use { c ->
            while (c.moveToNext()) arr.put(JSONObject().put("id", c.getLong(0)).put("name", c.getString(1)))
        }
        return arr
    }

    fun bilderVon(pid: Long) = liste(
        """SELECT i.id, i.name FROM assign a JOIN images i ON i.id=a.image_id
           WHERE a.person_id=? AND i.path IS NOT NULL ORDER BY i.mtime DESC""", pid.toString()
    )

    /** Nicht zugeordnete Bilder – solche mit Vorschlag zuerst (beste Übereinstimmung oben). Mit Zeit und Schärfe.
     *  Vorschlag aus der Gesichtserkennung am Handy geht vor, sonst der vom PC. */
    fun ohne(): JSONArray {
        val arr = JSONArray()
        readableDatabase.rawQuery(
            """SELECT i.id, i.name, COALESCE(g.person_id, v.person_id), COALESCE(g.sim, v.sim), i.mtime, s.wert, g.person_id
               FROM images i
               LEFT JOIN vorschlag v ON v.image_id=i.id AND v.person_id IN (SELECT id FROM persons)
               LEFT JOIN gesicht_vorschlag g ON g.image_id=i.id AND g.person_id IN (SELECT id FROM persons)
               LEFT JOIN schaerfe s ON s.image_id=i.id
               WHERE i.path IS NOT NULL AND i.id NOT IN (SELECT image_id FROM assign)
               ORDER BY COALESCE(g.sim, v.sim) IS NULL, COALESCE(g.sim, v.sim) DESC, i.mtime DESC""", null
        ).use { c ->
            while (c.moveToNext()) {
                val o = JSONObject().put("id", c.getLong(0)).put("name", c.getString(1)).put("t", c.getLong(4) / 1000)
                if (!c.isNull(2)) o.put("vorschlag", JSONObject().put("person", c.getLong(2)).put("sim", c.getDouble(3))
                    .put("art", if (c.isNull(6)) "" else "Gesicht erkannt"))
                if (!c.isNull(5) && c.getDouble(5) >= 0) o.put("s", c.getDouble(5))
                arr.put(o)
            }
        }
        return arr
    }

    fun pfad(id: Long): String? =
        readableDatabase.rawQuery("SELECT path FROM images WHERE id=?", arrayOf(id.toString()))
            .use { if (it.moveToFirst()) it.getString(0) else null }

    fun erstesBild(pid: Long): Long? =
        readableDatabase.rawQuery(
            "SELECT i.id FROM assign a JOIN images i ON i.id=a.image_id WHERE a.person_id=? AND i.path IS NOT NULL ORDER BY i.mtime DESC LIMIT 1",
            arrayOf(pid.toString())
        ).use { if (it.moveToFirst()) it.getLong(0) else null }

    // ---------------- Änderungen (in der App-Datenbank, mit Uhrzeit gemerkt) ----------------
    fun umbenennen(pid: Long, name: String) = tx { db ->
        db.update("persons", ContentValues().apply { put("name", name) }, "id=?", arrayOf(pid.toString()))
        db.execSQL("INSERT OR IGNORE INTO s_pers(id,name,n_zeit,weg,w_zeit,unwichtig) SELECT id,name,0,0,0,unwichtig FROM persons WHERE id=?", arrayOf(pid))
        db.execSQL("UPDATE s_pers SET name=?, n_zeit=? WHERE id=?", arrayOf(name, jetzt(), pid))
    }

    fun zusammen(von: Long, nach: Long) = tx { db ->
        val t = jetzt()
        val bilder = db.rawQuery("SELECT image_id FROM assign WHERE person_id=?", arrayOf(von.toString()))
            .use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }
        for (img in bilder) {
            zMerk(db, img, von, false, t)
            if (!hat(db, img, nach)) {
                db.execSQL("INSERT INTO assign(image_id,person_id) VALUES(?,?)", arrayOf(img, nach))
                zMerk(db, img, nach, true, t)
            }
        }
        db.execSQL("DELETE FROM assign WHERE person_id=?", arrayOf(von))
        db.execSQL("DELETE FROM persons WHERE id=?", arrayOf(von))
        db.execSQL("INSERT OR IGNORE INTO s_pers(id,name,n_zeit,weg,w_zeit,unwichtig) VALUES(?,'',0,0,0,0)", arrayOf(von))
        db.execSQL("UPDATE s_pers SET weg=1, w_zeit=? WHERE id=?", arrayOf(t, von))
    }

    fun verschieben(von: Long, nach: Long, ids: List<Long>) = tx { db ->
        val t = jetzt()
        for (id in ids) {
            db.execSQL("DELETE FROM assign WHERE image_id=? AND person_id=?", arrayOf(id, von))
            zMerk(db, id, von, false, t)
            db.execSQL("INSERT OR IGNORE INTO assign(image_id,person_id) VALUES(?,?)", arrayOf(id, nach))
            zMerk(db, id, nach, true, t)
        }
    }

    fun entfernen(pid: Long, ids: List<Long>) = tx { db ->
        val t = jetzt()
        for (id in ids) {
            db.execSQL("DELETE FROM assign WHERE image_id=? AND person_id=?", arrayOf(id, pid))
            zMerk(db, id, pid, false, t)
        }
    }

    fun hinzufuegen(nach: Long, ids: List<Long>) = tx { db ->
        val t = jetzt()
        val unw = db.rawQuery("SELECT id FROM persons WHERE unwichtig=1", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }
        for (id in ids) {
            // aus "Unwichtig" herausnehmen, falls es dort lag
            for (u in unw) if (u != nach && hat(db, id, u)) {
                db.execSQL("DELETE FROM assign WHERE image_id=? AND person_id=?", arrayOf(id, u))
                zMerk(db, id, u, false, t)
            }
            db.execSQL("INSERT OR IGNORE INTO assign(image_id,person_id) VALUES(?,?)", arrayOf(id, nach))
            zMerk(db, id, nach, true, t)
            db.execSQL("DELETE FROM vorschlag WHERE image_id=?", arrayOf(id))
            db.execSQL("DELETE FROM gesicht_vorschlag WHERE image_id=?", arrayOf(id))
        }
    }

    fun neuePerson(name: String?): Pair<Long, String> = tx { db ->
        val id = neueId(db)
        val n = name?.trim()?.takeIf { it.isNotEmpty() } ?: "Ordner_%04d".format(id % 10000)
        db.insert("persons", null, ContentValues().apply { put("id", id); put("name", n) })
        pNeuMerk(db, id, n, false, jetzt())
        id to n
    }

    fun unwichtigId(): Long {
        val vorhanden = long("SELECT id FROM persons WHERE unwichtig=1 LIMIT 1")
        if (vorhanden > 0) return vorhanden
        return tx { db ->
            val id = neueId(db)
            db.insert("persons", null, ContentValues().apply { put("id", id); put("name", "Unwichtig"); put("unwichtig", 1) })
            pNeuMerk(db, id, "Unwichtig", true, jetzt())
            id
        }
    }

    // ---------------- Vorschläge ----------------
    fun ablehnen(img: Long, pid: Long) = tx { db ->
        db.execSQL("INSERT OR IGNORE INTO nein(image_id,person_id) VALUES(?,?)", arrayOf(img, pid))
        db.execSQL("DELETE FROM vorschlag WHERE image_id=?", arrayOf(img))
        db.execSQL("DELETE FROM gesicht_vorschlag WHERE image_id=? AND person_id=?", arrayOf(img, pid))
    }

    fun ablehnenZurueck(img: Long, pid: Long, sim: Double) = tx { db ->
        db.execSQL("DELETE FROM nein WHERE image_id=? AND person_id=?", arrayOf(img, pid))
        db.execSQL("INSERT OR REPLACE INTO vorschlag(image_id,person_id,sim) VALUES(?,?,?)", arrayOf(img, pid, sim))
    }

    // ---------------- Papierkorb ----------------
    fun inPapierkorb(id: Long, pfad: String, alt: String) = tx { db ->
        db.execSQL("INSERT OR REPLACE INTO papierkorb(image_id,pfad,alt,zeit,endgueltig) VALUES(?,?,?,?,0)", arrayOf<Any>(id, pfad, alt, jetzt()))
        db.execSQL("UPDATE images SET path=NULL WHERE id=?", arrayOf<Any>(id))
    }

    /** (Datei im Papierkorb, ursprünglicher Pfad, endgültig gelöscht) */
    fun papierkorbEintrag(id: Long): Triple<String?, String, Boolean>? =
        readableDatabase.rawQuery("SELECT pfad, alt, endgueltig FROM papierkorb WHERE image_id=?", arrayOf(id.toString())).use {
            if (it.moveToFirst()) Triple(if (it.isNull(0)) null else it.getString(0), it.getString(1) ?: "", it.getInt(2) == 1) else null
        }

    fun papierkorbPfad(id: Long): String? =
        readableDatabase.rawQuery("SELECT pfad FROM papierkorb WHERE image_id=? AND endgueltig=0", arrayOf(id.toString()))
            .use { if (it.moveToFirst() && !it.isNull(0)) it.getString(0) else null }

    fun ausPapierkorb(id: Long, pfad: String, mtime: Long) = tx { db ->
        db.execSQL("DELETE FROM papierkorb WHERE image_id=?", arrayOf<Any>(id))
        db.execSQL("UPDATE images SET path=?, mtime=? WHERE id=?", arrayOf<Any>(pfad, mtime, id))
    }

    fun papierkorbEndgueltig(id: Long) {
        writableDatabase.execSQL("UPDATE papierkorb SET pfad=NULL, endgueltig=1 WHERE image_id=?", arrayOf<Any>(id))
    }

    fun papierkorbAbgelaufen(vor: Double): List<Long> =
        readableDatabase.rawQuery("SELECT image_id FROM papierkorb WHERE endgueltig=0 AND zeit<?", arrayOf(vor.toString()))
            .use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }

    /** Alle Bilder, die am Handy gelöscht sind (für den PC: nicht mehr vorschlagen) */
    fun papierkorbIds(): JSONArray {
        val arr = JSONArray()
        readableDatabase.rawQuery("SELECT image_id FROM papierkorb", null).use { c -> while (c.moveToNext()) arr.put(c.getLong(0)) }
        return arr
    }

    fun anzahlPapierkorb() = long("SELECT COUNT(*) FROM papierkorb WHERE endgueltig=0")

    fun papierkorbListe(tage: Int): JSONArray {
        val arr = JSONArray()
        val t = jetzt()
        readableDatabase.rawQuery(
            """SELECT k.image_id, COALESCE(i.name,''), k.zeit FROM papierkorb k LEFT JOIN images i ON i.id=k.image_id
               WHERE k.endgueltig=0 ORDER BY k.zeit DESC""", null
        ).use { c ->
            while (c.moveToNext()) {
                val rest = maxOf(0, tage - ((t - c.getDouble(2)) / 86400.0).toInt())
                arr.put(JSONObject().put("id", c.getLong(0)).put("name", c.getString(1)).put("rest", rest))
            }
        }
        return arr
    }

    // ---------------- Bildschärfe (nur unsortierte Bilder) ----------------
    fun ohneSchaerfe(): List<Pair<Long, String>> =
        readableDatabase.rawQuery(
            """SELECT id, path FROM images WHERE path IS NOT NULL AND id NOT IN (SELECT image_id FROM assign)
               AND id NOT IN (SELECT image_id FROM schaerfe) ORDER BY mtime DESC""", null
        ).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) } }

    fun anzahlOhneSchaerfe() = long(
        """SELECT COUNT(*) FROM images WHERE path IS NOT NULL AND id NOT IN (SELECT image_id FROM assign)
           AND id NOT IN (SELECT image_id FROM schaerfe)"""
    )

    fun schaerfeSpeichern(l: List<Pair<Long, Double>>) = tx { db ->
        for ((id, w) in l) db.execSQL("INSERT OR REPLACE INTO schaerfe(image_id,wert) VALUES(?,?)", arrayOf<Any>(id, w))
    }

    fun schaerfeVon(id: Long): Double? =
        readableDatabase.rawQuery("SELECT wert FROM schaerfe WHERE image_id=? AND wert>=0", arrayOf(id.toString()))
            .use { if (it.moveToFirst()) it.getDouble(0) else null }

    // ---------------- Abgleich mit dem PC ----------------
    /** Was sich am Handy seit dem letzten Abgleich geändert hat. */
    fun syncAusgang(seit: Double): JSONObject {
        val db = readableDatabase
        val pers = JSONArray()
        db.rawQuery("SELECT id, name, n_zeit, weg, w_zeit, unwichtig FROM s_pers WHERE n_zeit>? OR w_zeit>?",
            arrayOf(seit.toString(), seit.toString())).use { c ->
            while (c.moveToNext()) pers.put(JSONObject().put("id", c.getLong(0)).put("name", c.getString(1) ?: "")
                .put("n_zeit", c.getDouble(2)).put("weg", c.getInt(3)).put("w_zeit", c.getDouble(4)).put("unwichtig", c.getInt(5)))
        }
        val zu = JSONArray()
        db.rawQuery("SELECT image_id, person_id, da, zeit FROM s_zuord WHERE zeit>?", arrayOf(seit.toString())).use { c ->
            while (c.moveToNext()) zu.put(JSONArray().put(c.getLong(0)).put(c.getLong(1)).put(c.getInt(2)).put(c.getDouble(3)))
        }
        val nein = JSONArray()
        db.rawQuery("SELECT image_id, person_id FROM nein", null).use { c ->
            while (c.moveToNext()) nein.put(JSONArray().put(c.getLong(0)).put(c.getLong(1)))
        }
        return JSONObject().put("personen", pers).put("zuord", zu).put("abgelehnt", nein)
    }

    /** Änderungen vom PC übernehmen (neuere gewinnt). Gibt die Zahl der übernommenen Änderungen zurück. */
    fun syncAnwenden(r: JSONObject): Int = tx { db ->
        var n = 0
        // neue Bilder vom PC (Pfad wird danach gesucht bzw. geladen)
        val bilder = r.optJSONArray("bilder") ?: JSONArray()
        for (i in 0 until bilder.length()) {
            val b = bilder.getJSONArray(i)
            db.execSQL("INSERT OR IGNORE INTO images(id,name,size,path,mtime) VALUES(?,?,?,NULL,0)", arrayOf(b.getLong(0), b.getString(1), b.getLong(2)))
        }
        val weg = ArrayList<Long>()
        val pers = r.optJSONArray("personen") ?: JSONArray()
        for (i in 0 until pers.length()) {
            val p = pers.getJSONObject(i)
            val id = p.getLong("id"); val name = p.optString("name"); val nz = p.optDouble("n_zeit", 0.0)
            val w = p.optInt("weg", 0) == 1; val wz = p.optDouble("w_zeit", 0.0); val unw = p.optInt("unwichtig", 0)
            val da = db.rawQuery("SELECT 1 FROM persons WHERE id=?", arrayOf(id.toString())).use { it.moveToFirst() }
            val alt = db.rawQuery("SELECT n_zeit, w_zeit FROM s_pers WHERE id=?", arrayOf(id.toString()))
                .use { if (it.moveToFirst()) it.getDouble(0) to it.getDouble(1) else null }
            if (alt == null) {
                db.execSQL("INSERT INTO s_pers(id,name,n_zeit,weg,w_zeit,unwichtig) VALUES(?,?,?,?,?,?)", arrayOf(id, name, nz, if (w) 1 else 0, wz, unw))
                if (!w && !da) { db.execSQL("INSERT INTO persons(id,name,unwichtig) VALUES(?,?,?)", arrayOf(id, name, unw)); n++ }
                if (w) weg += id
                continue
            }
            if (nz > alt.first) {
                db.execSQL("UPDATE s_pers SET name=?, n_zeit=? WHERE id=?", arrayOf(name, nz, id))
                if (da) { db.execSQL("UPDATE persons SET name=? WHERE id=?", arrayOf(name, id)); n++ }
            }
            if (wz > alt.second) {
                db.execSQL("UPDATE s_pers SET weg=?, w_zeit=? WHERE id=?", arrayOf(if (w) 1 else 0, wz, id))
                if (w) weg += id
                else if (!da) { db.execSQL("INSERT OR IGNORE INTO persons(id,name,unwichtig) VALUES(?,?,?)", arrayOf(id, name, unw)); n++ }
            }
        }
        val zu = r.optJSONArray("zuord") ?: JSONArray()
        for (i in 0 until zu.length()) {
            val z = zu.getJSONArray(i)
            val img = z.getLong(0); val p = z.getLong(1); val da = z.getInt(2) == 1; val zeit = z.getDouble(3)
            val alt = db.rawQuery("SELECT zeit FROM s_zuord WHERE image_id=? AND person_id=?", arrayOf(img.toString(), p.toString()))
                .use { if (it.moveToFirst()) it.getDouble(0) else -1.0 }
            if (zeit <= alt) continue
            zMerk(db, img, p, da, zeit)
            if (da) {
                if (!hat(db, img, p)) { db.execSQL("INSERT INTO assign(image_id,person_id) VALUES(?,?)", arrayOf(img, p)); n++ }
                db.execSQL("DELETE FROM vorschlag WHERE image_id=?", arrayOf(img))
            } else if (hat(db, img, p)) {
                db.execSQL("DELETE FROM assign WHERE image_id=? AND person_id=?", arrayOf(img, p)); n++
            }
        }
        for (id in weg) {
            db.execSQL("DELETE FROM assign WHERE person_id=?", arrayOf(id))
            if (db.delete("persons", "id=?", arrayOf(id.toString())) > 0) n++
        }
        // Vorschläge komplett ersetzen
        val vs = r.optJSONArray("vorschlaege")
        if (vs != null) {
            db.execSQL("DELETE FROM vorschlag")
            val st = db.compileStatement("INSERT OR REPLACE INTO vorschlag(image_id,person_id,sim) VALUES(?,?,?)")
            for (i in 0 until vs.length()) {
                val v = vs.getJSONArray(i)
                st.bindLong(1, v.getLong(0)); st.bindLong(2, v.getLong(1)); st.bindDouble(3, v.getDouble(2)); st.executeInsert()
            }
            db.execSQL("DELETE FROM vorschlag WHERE EXISTS (SELECT 1 FROM nein WHERE nein.image_id=vorschlag.image_id AND nein.person_id=vorschlag.person_id)")
        }
        n
    }

    // ---------------- Merkmale & ähnliche Bilder (vom PC berechnet) ----------------
    /** Ersetzt alle Merkmale. zeilen: je Bild eine JSON-Zeile {"id":…,"t":[[tag,%]…],"zs":0/1,"g":[[id,ähnl]…],…} */
    fun merkmaleSpeichern(zeilen: Sequence<String>): Int = tx { db ->
        db.execSQL("DELETE FROM merkmal")
        db.execSQL("DELETE FROM bild_tag")
        val sm = db.compileStatement("INSERT OR REPLACE INTO merkmal(image_id,daten) VALUES(?,?)")
        val st = db.compileStatement("INSERT INTO bild_tag(image_id,tag,p) VALUES(?,?,?)")
        var n = 0
        for (z in zeilen) {
            if (z.isBlank()) continue
            val o = JSONObject(z)
            val id = o.getLong("id")
            sm.bindLong(1, id); sm.bindString(2, z); sm.executeInsert()
            val t = o.optJSONArray("t") ?: JSONArray()
            for (i in 0 until t.length()) {
                val e = t.getJSONArray(i)
                st.bindLong(1, id); st.bindLong(2, e.getLong(0)); st.bindLong(3, e.getLong(1)); st.executeInsert()
            }
            n++
        }
        n
    }

    fun anzahlMerkmale() = long("SELECT COUNT(*) FROM merkmal")

    private fun merkmalJson(id: Long): JSONObject? =
        readableDatabase.rawQuery("SELECT daten FROM merkmal WHERE image_id=?", arrayOf(id.toString()))
            .use { if (it.moveToFirst()) JSONObject(it.getString(0)) else null }

    private fun ordnerVon(id: Long): JSONArray {
        val a = JSONArray()
        readableDatabase.rawQuery("SELECT p.id, p.name FROM assign x JOIN persons p ON p.id=x.person_id WHERE x.image_id=?",
            arrayOf(id.toString())).use { c ->
            while (c.moveToNext()) a.put(JSONObject().put("id", c.getLong(0)).put("name", c.getString(1)))
        }
        return a
    }

    private fun hatPfad(id: Long): Boolean =
        readableDatabase.rawQuery("SELECT 1 FROM images WHERE id=? AND path IS NOT NULL", arrayOf(id.toString())).use { it.moveToFirst() }

    /** Infos zu einem Bild: Merkmale (deutsche Begriffe), Ordner, ob Zähne gut sichtbar sind. */
    fun info(id: Long, begriffe: List<String>): JSONObject {
        val m = merkmalJson(id)
        val tags = JSONArray()
        val t = m?.optJSONArray("t") ?: JSONArray()
        for (i in 0 until t.length()) {
            val e = t.getJSONArray(i)
            val idx = e.getInt(0)
            if (idx in begriffe.indices) tags.put(JSONObject().put("name", begriffe[idx]).put("p", e.getInt(1)))
        }
        val anz = JSONObject()
        for (k in listOf("g", "p", "z", "a")) anz.put(k, m?.optJSONArray(k)?.length() ?: 0)
        return JSONObject().put("id", id).put("vorhanden", m != null).put("tags", tags)
            .put("zaehne", (m?.optInt("zs", 0) ?: 0) == 1).put("ordner", ordnerVon(id)).put("anzahl", anz)
    }

    /** Ähnliche Bilder in einem Bereich: g=Gesamt, p=Person, z=Zähne, a=Augen. */
    fun aehnlich(id: Long, art: String): JSONArray {
        val erg = JSONArray()
        val l = merkmalJson(id)?.optJSONArray(art) ?: return erg
        for (i in 0 until l.length()) {
            val e = l.getJSONArray(i)
            val nid = e.getLong(0)
            if (!hatPfad(nid)) continue
            val o = ordnerVon(nid)
            erg.put(JSONObject().put("id", nid).put("s", e.getDouble(1))
                .put("ordner", if (o.length() > 0) o.getJSONObject(0).getString("name") else ""))
        }
        return erg
    }

    /** Suche über die Merkmale: jedes Wort muss zu einem erkannten Begriff passen. */
    fun suche(text: String, begriffe: List<String>): JSONObject {
        val woerter = text.lowercase().split(Regex("[\\s,;]+")).filter { it.isNotBlank() }
        val treffer = JSONArray()
        val genutzt = JSONArray()
        if (woerter.isEmpty()) return JSONObject().put("bilder", treffer).put("begriffe", genutzt)
        var menge: Map<Long, Int>? = null
        for (w in woerter) {
            val idx = begriffe.indices.filter { begriffe[it].lowercase().contains(w) }
            if (idx.isEmpty()) return JSONObject().put("bilder", treffer).put("begriffe", genutzt).put("unbekannt", w)
            idx.forEach { genutzt.put(begriffe[it]) }
            val m = HashMap<Long, Int>()
            readableDatabase.rawQuery("SELECT image_id, MAX(p) FROM bild_tag WHERE tag IN (${idx.joinToString(",")}) GROUP BY image_id", null)
                .use { c -> while (c.moveToNext()) m[c.getLong(0)] = c.getInt(1) }
            menge = if (menge == null) m else menge.filterKeys { it in m }.mapValues { it.value + m[it.key]!! }
        }
        menge!!.entries.sortedByDescending { it.value }.take(600).forEach { (id, p) ->
            if (hatPfad(id)) {
                val o = ordnerVon(id)
                treffer.put(JSONObject().put("id", id).put("s", p / 100.0 / woerter.size)
                    .put("ordner", if (o.length() > 0) o.getJSONObject(0).getString("name") else ""))
            }
        }
        return JSONObject().put("bilder", treffer).put("begriffe", genutzt)
    }

    /** Für Ergebnisse der KI-Freitextsuche vom PC: nur Bilder, die es in der App gibt. */
    fun mitOrdner(liste: JSONArray): JSONArray {
        val erg = JSONArray()
        for (i in 0 until liste.length()) {
            val e = liste.getJSONArray(i)
            val id = e.getLong(0)
            if (!hatPfad(id)) continue
            val o = ordnerVon(id)
            erg.put(JSONObject().put("id", id).put("s", e.getDouble(1))
                .put("ordner", if (o.length() > 0) o.getJSONObject(0).getString("name") else ""))
        }
        return erg
    }
}
