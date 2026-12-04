package de.nico.bildgalerie

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Datenbank der Galerie: Bilder (Pfad auf dem Handy), Personen-Ordner und Zuordnungen.
 * Die Ordner sind "virtuell": Die Originale bleiben, wo sie sind, und werden nur gelesen.
 */
class Store private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "galerie.db", null, 1) {

    companion object {
        @Volatile private var inst: Store? = null
        fun get(ctx: Context): Store = inst ?: synchronized(this) {
            inst ?: Store(ctx.applicationContext).also { inst = it }
        }
    }

    override fun onConfigure(db: SQLiteDatabase) {
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE images(id INTEGER PRIMARY KEY, name TEXT, size INTEGER, path TEXT, mtime INTEGER DEFAULT 0)")
        db.execSQL("CREATE TABLE persons(id INTEGER PRIMARY KEY, name TEXT, unwichtig INTEGER DEFAULT 0)")
        db.execSQL("CREATE TABLE assign(image_id INTEGER, person_id INTEGER, PRIMARY KEY(image_id, person_id))")
        db.execSQL("CREATE INDEX a_p ON assign(person_id)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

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

    // ---------------- Import ----------------
    /** Ersetzt alles durch die Sortierung vom PC. index: "name|größe" → Datei auf dem Handy. */
    fun importieren(personen: JSONArray, bilder: JSONArray, zuordnung: JSONArray, index: Map<String, File>): Pair<Int, Int> =
        tx { db ->
            db.execSQL("DELETE FROM assign"); db.execSQL("DELETE FROM persons"); db.execSQL("DELETE FROM images")
            for (i in 0 until personen.length()) {
                val p = personen.getJSONObject(i)
                db.insert("persons", null, ContentValues().apply { put("id", p.getLong("id")); put("name", p.getString("name")) })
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
            val sa = db.compileStatement("INSERT OR IGNORE INTO assign(image_id,person_id) VALUES(?,?)")
            for (i in 0 until zuordnung.length()) {
                val z = zuordnung.getJSONArray(i)
                sa.bindLong(1, z.getLong(0)); sa.bindLong(2, z.getLong(1)); sa.executeInsert()
            }
            gefunden to fehlend
        }

    fun fehlende(): List<Pair<Long, String>> =
        readableDatabase.rawQuery("SELECT id, name FROM images WHERE path IS NULL", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) } }

    fun setzePfad(id: Long, path: String, mtime: Long) {
        writableDatabase.update("images", ContentValues().apply { put("path", path); put("mtime", mtime) }, "id=?", arrayOf(id.toString()))
    }

    // ---------------- Abfragen ----------------
    fun anzahlBilder() = long("SELECT COUNT(*) FROM images WHERE path IS NOT NULL")
    fun anzahlFehlend() = long("SELECT COUNT(*) FROM images WHERE path IS NULL")
    fun anzahlZugeordnet() = long("SELECT COUNT(DISTINCT a.image_id) FROM assign a JOIN persons p ON p.id=a.person_id WHERE p.unwichtig=0")
    fun anzahlOhne() = long("SELECT COUNT(*) FROM images WHERE path IS NOT NULL AND id NOT IN (SELECT image_id FROM assign)")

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

    fun ohne() = liste("SELECT id, name FROM images WHERE path IS NOT NULL AND id NOT IN (SELECT image_id FROM assign) ORDER BY mtime DESC")

    fun pfad(id: Long): String? =
        readableDatabase.rawQuery("SELECT path FROM images WHERE id=?", arrayOf(id.toString()))
            .use { if (it.moveToFirst()) it.getString(0) else null }

    fun erstesBild(pid: Long): Long? =
        readableDatabase.rawQuery(
            "SELECT i.id FROM assign a JOIN images i ON i.id=a.image_id WHERE a.person_id=? AND i.path IS NOT NULL ORDER BY i.mtime DESC LIMIT 1",
            arrayOf(pid.toString())
        ).use { if (it.moveToFirst()) it.getLong(0) else null }

    // ---------------- Änderungen (nur in der App-Datenbank) ----------------
    fun umbenennen(pid: Long, name: String) {
        writableDatabase.update("persons", ContentValues().apply { put("name", name) }, "id=?", arrayOf(pid.toString()))
    }

    fun zusammen(von: Long, nach: Long) = tx { db ->
        db.execSQL("INSERT OR IGNORE INTO assign(image_id,person_id) SELECT image_id, ? FROM assign WHERE person_id=?", arrayOf(nach, von))
        db.execSQL("DELETE FROM assign WHERE person_id=?", arrayOf(von))
        db.execSQL("DELETE FROM persons WHERE id=?", arrayOf(von))
    }

    fun verschieben(von: Long, nach: Long, ids: List<Long>) = tx { db ->
        for (id in ids) {
            db.execSQL("DELETE FROM assign WHERE image_id=? AND person_id=?", arrayOf(id, von))
            db.execSQL("INSERT OR IGNORE INTO assign(image_id,person_id) VALUES(?,?)", arrayOf(id, nach))
        }
    }

    fun entfernen(pid: Long, ids: List<Long>) = tx { db ->
        for (id in ids) db.execSQL("DELETE FROM assign WHERE image_id=? AND person_id=?", arrayOf(id, pid))
    }

    fun hinzufuegen(nach: Long, ids: List<Long>) = tx { db ->
        for (id in ids) {
            // aus "Unwichtig" herausnehmen, falls es dort lag
            db.execSQL("DELETE FROM assign WHERE image_id=? AND person_id IN (SELECT id FROM persons WHERE unwichtig=1)", arrayOf(id))
            db.execSQL("INSERT OR IGNORE INTO assign(image_id,person_id) VALUES(?,?)", arrayOf(id, nach))
        }
    }

    fun neuePerson(name: String?): Pair<Long, String> = tx { db ->
        val id = (db.rawQuery("SELECT MAX(id) FROM persons", null).use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L }) + 1
        val n = name?.trim()?.takeIf { it.isNotEmpty() } ?: "Person_%03d".format(id)
        db.insert("persons", null, ContentValues().apply { put("id", id); put("name", n) })
        id to n
    }

    fun unwichtigId(): Long {
        val vorhanden = long("SELECT id FROM persons WHERE unwichtig=1 LIMIT 1")
        if (vorhanden > 0) return vorhanden
        return tx { db ->
            val id = (db.rawQuery("SELECT MAX(id) FROM persons", null).use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L }) + 1
            db.insert("persons", null, ContentValues().apply { put("id", id); put("name", "Unwichtig"); put("unwichtig", 1) })
            id
        }
    }
}
