package de.nico.bildsortierer

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.Writer
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Interne Datenbank der App (liegt im App-Speicher, nicht bei deinen Bildern). */
class Db private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "sortierer.db", null, 1) {

    companion object {
        @Volatile private var inst: Db? = null
        fun get(ctx: Context): Db = inst ?: synchronized(this) {
            inst ?: Db(ctx.applicationContext).also { inst = it }
        }

        fun embToBlob(v: FloatArray): ByteArray {
            val bb = ByteBuffer.allocate(v.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (f in v) bb.putFloat(f)
            return bb.array()
        }

        fun blobToEmb(b: ByteArray): FloatArray {
            val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
            return FloatArray(b.size / 4) { bb.getFloat() }
        }
    }

    data class Img(
        val id: Long, val path: String, val name: String, val size: Long, val mtime: Long,
        val fmt: String, val private: Boolean, val dateTaken: Long, val labels: String,
        val faceCount: Int, val screenshot: Boolean
    )

    data class FaceEmb(val id: Long, val imageId: Long, val area: Float, val emb: FloatArray)
    data class FaceRow(val emb: FloatArray?, val l: Float, val t: Float, val r: Float, val b: Float, val area: Float)
    data class ClusterRow(val id: Int, val name: String, val images: Int, val repFace: Long)
    data class CopyJob(val copyId: Long, val imageId: Long, val path: String, val name: String, val targetDir: String)

    override fun onConfigure(db: SQLiteDatabase) {
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE images(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                path TEXT UNIQUE NOT NULL, name TEXT NOT NULL,
                size INTEGER, mtime INTEGER, fmt TEXT, private INTEGER,
                analyzed INTEGER DEFAULT 0, date_taken INTEGER DEFAULT 0,
                labels TEXT DEFAULT '', face_count INTEGER DEFAULT 0,
                screenshot INTEGER DEFAULT 0, error TEXT)"""
        )
        db.execSQL("CREATE INDEX idx_img_an ON images(analyzed)")
        db.execSQL(
            """CREATE TABLE faces(
                id INTEGER PRIMARY KEY AUTOINCREMENT, image_id INTEGER NOT NULL,
                emb BLOB, l REAL, t REAL, r REAL, b REAL, area REAL,
                cluster INTEGER DEFAULT -1)"""
        )
        db.execSQL("CREATE INDEX idx_faces_img ON faces(image_id)")
        db.execSQL("CREATE TABLE clusters(id INTEGER PRIMARY KEY, name TEXT DEFAULT '', images INTEGER, rep_face INTEGER)")
        db.execSQL(
            """CREATE TABLE copies(
                id INTEGER PRIMARY KEY AUTOINCREMENT, image_id INTEGER NOT NULL,
                target_dir TEXT NOT NULL, state INTEGER DEFAULT 0,
                dest TEXT, sha TEXT, err TEXT, UNIQUE(image_id, target_dir))"""
        )
        db.execSQL("CREATE INDEX idx_copies_state ON copies(state)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    private fun long(sql: String, vararg args: String): Long =
        readableDatabase.rawQuery(sql, args).use { if (it.moveToFirst()) it.getLong(0) else 0L }

    // ---------- Scan ----------
    fun hasPath(path: String) = long("SELECT COUNT(*) FROM images WHERE path=?", path) > 0

    fun insertImage(path: String, name: String, size: Long, mtime: Long, fmt: String, private: Boolean) {
        val cv = ContentValues().apply {
            put("path", path); put("name", name); put("size", size); put("mtime", mtime)
            put("fmt", fmt); put("private", if (private) 1 else 0)
        }
        writableDatabase.insertWithOnConflict("images", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun countImages() = long("SELECT COUNT(*) FROM images").toInt()
    fun countPrivate() = long("SELECT COUNT(*) FROM images WHERE private=1").toInt()
    fun countAnalyzed() = long("SELECT COUNT(*) FROM images WHERE analyzed=1").toInt()
    fun countFaces() = long("SELECT COUNT(*) FROM faces").toInt()
    fun countEmbeddings() = long("SELECT COUNT(*) FROM faces WHERE emb IS NOT NULL").toInt()

    // ---------- Analyse ----------
    private val imgCols = "id,path,name,size,mtime,fmt,private,date_taken,labels,face_count,screenshot"

    private fun readImg(c: android.database.Cursor) = Img(
        c.getLong(0), c.getString(1), c.getString(2), c.getLong(3), c.getLong(4),
        c.getString(5) ?: "", c.getInt(6) == 1, c.getLong(7), c.getString(8) ?: "",
        c.getInt(9), c.getInt(10) == 1
    )

    fun nextUnanalyzed(limit: Int): List<Img> =
        readableDatabase.rawQuery("SELECT $imgCols FROM images WHERE analyzed=0 ORDER BY id LIMIT $limit", null)
            .use { c -> buildList { while (c.moveToNext()) add(readImg(c)) } }

    fun forEachImage(block: (Img) -> Unit) {
        readableDatabase.rawQuery("SELECT $imgCols FROM images ORDER BY id", null)
            .use { c -> while (c.moveToNext()) block(readImg(c)) }
    }

    fun saveAnalysis(
        imageId: Long, dateTaken: Long, labels: String, faceCount: Int,
        screenshot: Boolean, faces: List<FaceRow>, error: String?
    ) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("faces", "image_id=?", arrayOf(imageId.toString()))
            for (f in faces) {
                db.insert("faces", null, ContentValues().apply {
                    put("image_id", imageId)
                    if (f.emb != null) put("emb", embToBlob(f.emb))
                    put("l", f.l); put("t", f.t); put("r", f.r); put("b", f.b); put("area", f.area)
                })
            }
            db.update("images", ContentValues().apply {
                put("analyzed", 1); put("date_taken", dateTaken); put("labels", labels)
                put("face_count", faceCount); put("screenshot", if (screenshot) 1 else 0)
                put("error", error)
            }, "id=?", arrayOf(imageId.toString()))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun resetAnalysis() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM faces")
            db.execSQL("DELETE FROM clusters")
            db.execSQL("UPDATE images SET analyzed=0")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Vergisst alle gescannten Bilder (z. B. nach Änderung der Quellordner). Kopien bleiben erhalten. */
    fun resetAll() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM faces"); db.execSQL("DELETE FROM clusters")
            db.execSQL("DELETE FROM copies WHERE state<>2")
            db.execSQL("DELETE FROM images WHERE id NOT IN (SELECT image_id FROM copies)")
            db.execSQL("UPDATE images SET analyzed=0")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ---------- Personen ----------
    fun loadEmbeddings(): List<FaceEmb> =
        readableDatabase.rawQuery("SELECT id,image_id,area,emb FROM faces WHERE emb IS NOT NULL", null)
            .use { c -> buildList { while (c.moveToNext()) add(FaceEmb(c.getLong(0), c.getLong(1), c.getFloat(2), blobToEmb(c.getBlob(3)))) } }

    fun faceAssignments(): Map<Long, Int> =
        readableDatabase.rawQuery("SELECT id,cluster FROM faces WHERE cluster>0", null)
            .use { c -> buildMap { while (c.moveToNext()) put(c.getLong(0), c.getInt(1)) } }

    fun saveClusters(assign: Map<Long, Int>, clusters: List<ClusterRow>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("UPDATE faces SET cluster=-1")
            val st = db.compileStatement("UPDATE faces SET cluster=? WHERE id=?")
            for ((faceId, cid) in assign) {
                st.bindLong(1, cid.toLong()); st.bindLong(2, faceId); st.executeUpdateDelete()
            }
            db.execSQL("DELETE FROM clusters")
            for (c in clusters) {
                db.insert("clusters", null, ContentValues().apply {
                    put("id", c.id); put("name", c.name); put("images", c.images); put("rep_face", c.repFace)
                })
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun listClusters(): List<ClusterRow> =
        readableDatabase.rawQuery("SELECT id,name,images,rep_face FROM clusters ORDER BY images DESC", null)
            .use { c -> buildList { while (c.moveToNext()) add(ClusterRow(c.getInt(0), c.getString(1) ?: "", c.getInt(2), c.getLong(3))) } }

    fun setClusterNames(names: Map<Int, String>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for ((id, n) in names) db.update("clusters", ContentValues().apply { put("name", n) }, "id=?", arrayOf(id.toString()))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Pfad + Gesichtsrahmen (0..1) eines Gesichts */
    fun faceInfo(faceId: Long): Pair<String, FloatArray>? =
        readableDatabase.rawQuery(
            "SELECT i.path,f.l,f.t,f.r,f.b FROM faces f JOIN images i ON i.id=f.image_id WHERE f.id=?",
            arrayOf(faceId.toString())
        ).use { c ->
            if (c.moveToFirst()) c.getString(0) to floatArrayOf(c.getFloat(1), c.getFloat(2), c.getFloat(3), c.getFloat(4)) else null
        }

    /** imageId -> Liste (Cluster, Fläche) */
    fun clusterFacesByImage(): Map<Long, List<Pair<Int, Float>>> {
        val m = HashMap<Long, MutableList<Pair<Int, Float>>>()
        readableDatabase.rawQuery("SELECT image_id,cluster,area FROM faces WHERE cluster>0", null).use { c ->
            while (c.moveToNext()) m.getOrPut(c.getLong(0)) { mutableListOf() }.add(c.getInt(1) to c.getFloat(2))
        }
        return m
    }

    // ---------- Plan & Kopieren ----------
    fun replacePlan(rows: List<Pair<Long, String>>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM copies WHERE state<>2")
            val st = db.compileStatement("INSERT OR IGNORE INTO copies(image_id,target_dir) VALUES(?,?)")
            for ((id, dir) in rows) {
                st.bindLong(1, id); st.bindString(2, dir); st.executeInsert()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun planSummary(): List<Pair<String, Int>> =
        readableDatabase.rawQuery("SELECT target_dir,COUNT(*) FROM copies GROUP BY target_dir ORDER BY target_dir", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0) to c.getInt(1)) } }

    fun countCopies() = long("SELECT COUNT(*) FROM copies").toInt()
    fun countCopiesDone() = long("SELECT COUNT(*) FROM copies WHERE state=2").toInt()
    fun countCopiesFailed() = long("SELECT COUNT(*) FROM copies WHERE state=3").toInt()
    fun bytesToCopy() = long("SELECT COALESCE(SUM(i.size),0) FROM copies c JOIN images i ON i.id=c.image_id WHERE c.state<>2")

    fun pendingCopies(): List<Pair<Long, String>> =
        readableDatabase.rawQuery("SELECT id,dest FROM copies WHERE state=1 AND dest IS NOT NULL", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) } }

    fun retryFailed() = writableDatabase.execSQL("UPDATE copies SET state=0, err=NULL WHERE state IN (1,3)")

    fun nextCopies(limit: Int): List<CopyJob> =
        readableDatabase.rawQuery(
            "SELECT c.id,i.id,i.path,i.name,c.target_dir FROM copies c JOIN images i ON i.id=c.image_id WHERE c.state=0 ORDER BY c.id LIMIT $limit",
            null
        ).use { c -> buildList { while (c.moveToNext()) add(CopyJob(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getString(4))) } }

    private fun setCopy(id: Long, cv: ContentValues) =
        writableDatabase.update("copies", cv, "id=?", arrayOf(id.toString()))

    fun markPending(id: Long, dest: String) = setCopy(id, ContentValues().apply { put("state", 1); put("dest", dest) })
    fun markDone(id: Long, dest: String, sha: String) = setCopy(id, ContentValues().apply { put("state", 2); put("dest", dest); put("sha", sha) })
    fun markFailed(id: Long, err: String) = setCopy(id, ContentValues().apply { put("state", 3); put("err", err); putNull("dest") })
    fun resetCopy(id: Long) = setCopy(id, ContentValues().apply { put("state", 0); putNull("dest") })

    fun failedList(limit: Int): List<String> =
        readableDatabase.rawQuery(
            "SELECT i.path,c.err FROM copies c JOIN images i ON i.id=c.image_id WHERE c.state=3 LIMIT $limit", null
        ).use { c -> buildList { while (c.moveToNext()) add("${c.getString(0)} → ${c.getString(1)}") } }

    /** Protokoll: Original;Kopie;Größe;SHA-256 */
    fun exportLog(private: Boolean, w: Writer): Int {
        var n = 0
        w.write("original;kopie;bytes;sha256\n")
        readableDatabase.rawQuery(
            "SELECT i.path,c.dest,i.size,c.sha FROM copies c JOIN images i ON i.id=c.image_id WHERE c.state=2 AND i.private=?",
            arrayOf(if (private) "1" else "0")
        ).use { c ->
            while (c.moveToNext()) {
                w.write("\"${c.getString(0)}\";\"${c.getString(1)}\";${c.getLong(2)};${c.getString(3)}\n"); n++
            }
        }
        return n
    }
}
