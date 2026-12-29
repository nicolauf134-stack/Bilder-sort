package de.nico.bildgalerie

import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject

/**
 * Zusatz ab Version 1.9: neue Fotos aus der normalen Galerie (Bereich „Neu“) und Favoriten.
 *
 * Neue Fotos bekommen zuerst eine negative Nummer (nur am Handy). Sobald sie an den PC übertragen sind,
 * tragen sie die Nummer des PCs (idUmschreiben). So kommen sich Handy und PC nie in die Quere.
 */
private object ZusatzNeu {
    @Volatile var ok = false
}

private fun Store.db(): SQLiteDatabase {
    val db = writableDatabase
    if (!ZusatzNeu.ok) synchronized(ZusatzNeu) {
        if (!ZusatzNeu.ok) {
            db.execSQL("CREATE TABLE IF NOT EXISTS neu(image_id INTEGER PRIMARY KEY, zeit REAL, hochgeladen INTEGER DEFAULT 0, geprueft INTEGER DEFAULT 0)")
            db.execSQL("CREATE TABLE IF NOT EXISTS neu_vorschlag(image_id INTEGER, person_id INTEGER, score REAL, art TEXT, PRIMARY KEY(image_id, person_id))")
            db.execSQL("CREATE TABLE IF NOT EXISTS favorit(image_id INTEGER PRIMARY KEY, zeit REAL)")
            ZusatzNeu.ok = true
        }
    }
    return db
}

private fun SQLiteDatabase.zahl(sql: String, vararg a: String): Long =
    rawQuery(sql, a).use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L }

private inline fun <T> Store.inTx(block: (SQLiteDatabase) -> T): T {
    val db = db()
    db.beginTransaction()
    try {
        val r = block(db)
        db.setTransactionSuccessful()
        return r
    } finally {
        db.endTransaction()
    }
}

fun Store.zusatzBereit() { db() }

// ---------------- Neu ----------------
/** Neues Foto aus der Galerie eintragen → vorläufige (negative) Nummer */
fun Store.neuEinfuegen(name: String, size: Long, pfad: String, mtime: Long): Long = inTx { db ->
    val min = db.zahl("SELECT MIN(id) FROM images")
    val id = if (min >= 0) -1L else min - 1
    db.execSQL("INSERT INTO images(id,name,size,path,mtime) VALUES(?,?,?,?,?)", arrayOf<Any>(id, name, size, pfad, mtime))
    db.execSQL("INSERT OR REPLACE INTO neu(image_id,zeit,hochgeladen,geprueft) VALUES(?,?,0,0)", arrayOf<Any>(id, Store.jetzt()))
    id
}

/** Bilder, die gerade im Bereich „Neu“ stehen (noch in keinem Ordner) */
fun Store.neuOffenIds(): Set<Long> =
    db().rawQuery("""SELECT n.image_id FROM neu n JOIN images i ON i.id=n.image_id
                     WHERE i.path IS NOT NULL AND n.image_id NOT IN (SELECT image_id FROM assign)""", null)
        .use { c -> buildSet { while (c.moveToNext()) add(c.getLong(0)) } }

fun Store.anzahlNeuOffen(): Long = db().zahl(
    """SELECT COUNT(*) FROM neu n JOIN images i ON i.id=n.image_id
       WHERE i.path IS NOT NULL AND n.image_id NOT IN (SELECT image_id FROM assign)"""
)

fun Store.neuListe(): JSONArray {
    val db = db()
    val arr = JSONArray()
    db.rawQuery(
        """SELECT i.id, i.name, i.mtime, s.wert, n.hochgeladen FROM neu n JOIN images i ON i.id=n.image_id
           LEFT JOIN schaerfe s ON s.image_id=i.id
           WHERE i.path IS NOT NULL AND i.id NOT IN (SELECT image_id FROM assign) ORDER BY n.zeit DESC, i.id""", null
    ).use { c ->
        while (c.moveToNext()) {
            val id = c.getLong(0)
            val o = JSONObject().put("id", id).put("name", c.getString(1)).put("t", c.getLong(2) / 1000)
                .put("pc", c.getInt(4) == 1)
            if (!c.isNull(3) && c.getDouble(3) >= 0) o.put("s", c.getDouble(3))
            var alle = JSONArray()
            db.rawQuery(
                """SELECT v.person_id, v.score, v.art FROM neu_vorschlag v JOIN persons p ON p.id=v.person_id AND p.unwichtig=0
                   WHERE v.image_id=? AND NOT EXISTS (SELECT 1 FROM nein x WHERE x.image_id=v.image_id AND x.person_id=v.person_id)
                   ORDER BY v.score DESC""", arrayOf(id.toString())
            ).use { v -> while (v.moveToNext()) alle.put(JSONObject().put("person", v.getLong(0)).put("sim", v.getDouble(1)).put("art", v.getString(2) ?: "")) }
            if (alle.length() == 0) {
                db.rawQuery("SELECT person_id, sim FROM vorschlag WHERE image_id=?", arrayOf(id.toString())).use { v ->
                    if (v.moveToFirst()) alle.put(JSONObject().put("person", v.getLong(0)).put("sim", v.getDouble(1)).put("art", ""))
                }
            }
            // Vorschlag aus der Gesichtserkennung am Handy kommt an die erste Stelle
            gesichtVorschlag(db, id)?.let { gv ->
                val neu = JSONArray().put(gv)
                for (k in 0 until alle.length()) {
                    val x = alle.getJSONObject(k)
                    if (x.getLong("person") != gv.getLong("person")) neu.put(x)
                }
                alle = neu
            }
            if (alle.length() > 0) o.put("vorschlag", alle.getJSONObject(0)).put("alle", alle)
            arr.put(o)
        }
    }
    return arr
}

/** Vorschlag der Gesichtserkennung am Handy für ein Bild (ohne abgelehnte, ohne „Unwichtig“) */
private fun gesichtVorschlag(db: SQLiteDatabase, id: Long): JSONObject? =
    db.rawQuery(
        """SELECT g.person_id, g.sim FROM gesicht_vorschlag g JOIN persons p ON p.id=g.person_id AND p.unwichtig=0
           WHERE g.image_id=? AND NOT EXISTS (SELECT 1 FROM nein x WHERE x.image_id=g.image_id AND x.person_id=g.person_id)""",
        arrayOf(id.toString())
    ).use { if (it.moveToFirst()) JSONObject().put("person", it.getLong(0)).put("sim", it.getDouble(1)).put("art", "Gesicht erkannt") else null }

/** (Nummer, Pfad, Name) der neuen Fotos, die noch nicht beim PC sind */
fun Store.neuNichtHochgeladen(): List<Triple<Long, String, String>> =
    db().rawQuery(
        """SELECT i.id, i.path, i.name FROM neu n JOIN images i ON i.id=n.image_id
           WHERE n.hochgeladen=0 AND i.id<0 AND i.path IS NOT NULL ORDER BY n.zeit""", null
    ).use { c -> buildList { while (c.moveToNext()) add(Triple(c.getLong(0), c.getString(1), c.getString(2))) } }

/** Neue Fotos, die schon beim PC sind, aber noch keine Vorschläge haben */
fun Store.neuZuPruefen(): List<Long> =
    db().rawQuery(
        """SELECT n.image_id FROM neu n JOIN images i ON i.id=n.image_id
           WHERE n.geprueft=0 AND i.id>0 AND i.path IS NOT NULL AND i.id NOT IN (SELECT image_id FROM assign)""", null
    ).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }

fun Store.neuNochmalPruefen() {
    db().execSQL("UPDATE neu SET geprueft=0 WHERE image_id NOT IN (SELECT image_id FROM assign)")
}

/** Vorschläge vom PC speichern: zeilen = [[bild, ordner, punktzahl, begründung], …] */
fun Store.neuVorschlaegeSpeichern(ids: List<Long>, zeilen: JSONArray) = inTx { db ->
    for (id in ids) {
        db.execSQL("DELETE FROM neu_vorschlag WHERE image_id=?", arrayOf<Any>(id))
        db.execSQL("UPDATE neu SET geprueft=1 WHERE image_id=?", arrayOf<Any>(id))
    }
    val bester = HashMap<Long, Pair<Long, Double>>()
    for (i in 0 until zeilen.length()) {
        val z = zeilen.getJSONArray(i)
        val img = z.getLong(0); val p = z.getLong(1); val sc = z.getDouble(2)
        db.execSQL("INSERT OR REPLACE INTO neu_vorschlag(image_id,person_id,score,art) VALUES(?,?,?,?)",
            arrayOf<Any>(img, p, sc, z.optString(3, "")))
        val b = bester[img]
        if (b == null || sc > b.second) bester[img] = p to sc
    }
    // auch fürs Swipen / Unsortiert
    for ((img, b) in bester) db.execSQL("INSERT OR REPLACE INTO vorschlag(image_id,person_id,sim) VALUES(?,?,?)", arrayOf<Any>(img, b.first, b.second))
}

fun Store.neuEntfernen(ids: List<Long>) = inTx { db ->
    for (id in ids) db.execSQL("DELETE FROM neu WHERE image_id=?", arrayOf<Any>(id))
}

/** Nach dem Übertragen: vorläufige Nummer → Nummer des PCs (in allen Tabellen). */
fun Store.idUmschreiben(alt: Long, neu: Long) = inTx { db ->
    if (alt == neu) return@inTx
    db.execSQL("DELETE FROM images WHERE id=? AND path IS NULL", arrayOf<Any>(neu))
    for (t in listOf("assign", "s_zuord", "neu", "neu_vorschlag", "schaerfe", "favorit", "vorschlag", "nein",
        "papierkorb", "merkmal", "bild_tag", "gesicht_vorschlag")) {
        db.execSQL("UPDATE OR REPLACE $t SET image_id=? WHERE image_id=?", arrayOf<Any>(neu, alt))
    }
    db.execSQL("UPDATE OR REPLACE images SET id=? WHERE id=?", arrayOf<Any>(neu, alt))
    // Zuordnungen, die schon vorher am Handy gemacht wurden, beim nächsten Abgleich mitschicken
    db.execSQL("UPDATE s_zuord SET zeit=? WHERE image_id=?", arrayOf<Any>(Store.jetzt(), neu))
    db.execSQL("UPDATE neu SET hochgeladen=1 WHERE image_id=?", arrayOf<Any>(neu))
}

// ---------------- Favoriten ----------------
fun Store.favoritSetzen(ids: List<Long>, an: Boolean) = inTx { db ->
    for (id in ids) {
        if (an) db.execSQL("INSERT OR REPLACE INTO favorit(image_id,zeit) VALUES(?,?)", arrayOf<Any>(id, Store.jetzt()))
        else db.execSQL("DELETE FROM favorit WHERE image_id=?", arrayOf<Any>(id))
    }
}

fun Store.istFavorit(id: Long): Boolean =
    db().rawQuery("SELECT 1 FROM favorit WHERE image_id=?", arrayOf(id.toString())).use { it.moveToFirst() }

fun Store.favoriten(): JSONArray {
    val arr = JSONArray()
    db().rawQuery(
        "SELECT i.id, i.name FROM favorit f JOIN images i ON i.id=f.image_id WHERE i.path IS NOT NULL ORDER BY f.zeit DESC", null
    ).use { c -> while (c.moveToNext()) arr.put(JSONObject().put("id", c.getLong(0)).put("name", c.getString(1))) }
    return arr
}

fun Store.anzahlFavoriten(): Long =
    db().zahl("SELECT COUNT(*) FROM favorit f JOIN images i ON i.id=f.image_id WHERE i.path IS NOT NULL")

// ---------------- Details ----------------
fun Store.details(id: Long): JSONObject {
    val o = JSONObject()
    db().rawQuery("SELECT name, size, mtime, path FROM images WHERE id=?", arrayOf(id.toString())).use { c ->
        if (c.moveToFirst()) o.put("name", c.getString(0) ?: "").put("groesse", c.getLong(1)).put("zeit", c.getLong(2))
            .put("pfad", c.getString(3) ?: "")
    }
    return o
}

/** Bester Vorschlag für ein Bild (Gesichtserkennung am Handy zuerst, sonst vom PC mit Begründung) */
fun Store.vorschlagVon(id: Long): JSONObject? {
    val db = db()
    gesichtVorschlag(db, id)?.let { return it }
    db.rawQuery(
        """SELECT v.person_id, v.score, v.art FROM neu_vorschlag v JOIN persons p ON p.id=v.person_id
           WHERE v.image_id=? AND NOT EXISTS (SELECT 1 FROM nein x WHERE x.image_id=v.image_id AND x.person_id=v.person_id)
           ORDER BY v.score DESC LIMIT 1""", arrayOf(id.toString())
    ).use { if (it.moveToFirst()) return JSONObject().put("person", it.getLong(0)).put("sim", it.getDouble(1)).put("art", it.getString(2) ?: "") }
    db.rawQuery("SELECT person_id, sim FROM vorschlag WHERE image_id=?", arrayOf(id.toString())).use {
        if (it.moveToFirst()) return JSONObject().put("person", it.getLong(0)).put("sim", it.getDouble(1)).put("art", "")
    }
    return null
}
