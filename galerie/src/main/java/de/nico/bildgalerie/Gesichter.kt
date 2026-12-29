package de.nico.bildgalerie

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Bitmap
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.channels.FileChannel
import java.util.Locale
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Eigene kleine Datenbank nur für die Gesichter. Sie gehört nicht zur Handy-Sicherung am PC –
 * die Fingerabdrücke bleiben auf dem Handy. Schlüssel ist der Dateipfad (bleibt gleich, auch wenn
 * ein Foto vom PC eine neue Nummer bekommt).
 */
private class GesichterDb(ctx: Context) : SQLiteOpenHelper(ctx, "gesichter.db", null, 1) {
    override fun onConfigure(db: SQLiteDatabase) {
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE bild(pfad TEXT PRIMARY KEY, mtime INTEGER, n INTEGER)")
        db.execSQL(
            """CREATE TABLE gesicht(id INTEGER PRIMARY KEY AUTOINCREMENT, pfad TEXT, x REAL, y REAL, b REAL, h REAL,
               score REAL, px REAL, rest REAL, emb BLOB)"""
        )
        db.execSQL("CREATE INDEX g_pfad ON gesicht(pfad)")
    }

    override fun onUpgrade(db: SQLiteDatabase, alt: Int, neu: Int) {}
}

/**
 * Gesichtserkennung direkt auf dem Handy – ohne Internet und ohne PC.
 *
 * Modelle (InsightFace „buffalo_l“): SCRFD-10G findet die Gesichter, ArcFace R50 (trainiert auf WebFace600K)
 * macht aus jedem Gesicht einen Fingerabdruck aus 512 Zahlen. Ähnliche Gesichter → ähnliche Fingerabdrücke.
 *
 * Ablauf: Foto verkleinert laden → Gesichter finden → jedes Gesicht an Augen, Nase und Mundwinkeln ausrichten
 * (112×112) → Fingerabdruck. Aus den Fotos in den Personen-Ordnern lernt die App, wie jede Person aussieht
 * (nur Ordner, in denen eine Person klar überwiegt), und schlägt für unsortierte Fotos den passenden Ordner vor.
 * Die Fotos selbst werden nur gelesen, nie verändert.
 */
object Gesichter {
    @Volatile var laeuft = false
        private set
    @Volatile private var stopp = false
    @Volatile var fertig = 0
        private set
    @Volatile var gesamt = 0
        private set
    @Volatile var text = ""
        private set
    @Volatile var fehler = ""
        private set
    @Volatile private var rechnet = false
    @Volatile private var stand = ""
    private val pruefend = java.util.concurrent.atomic.AtomicBoolean(false)
    private val startend = java.util.concurrent.atomic.AtomicBoolean(false)

    private const val MODELL_FINDEN = "gesicht/det_10g.onnx"
    private const val MODELL_ABDRUCK = "gesicht/w600k_r50.onnx"
    private const val GROESSE = 640          // Eingabe des Such-Modells (640×640)
    private const val LADEN = 1600           // Fotos werden auf höchstens 1600 Pixel verkleinert
    private const val SCHWELLE = 0.5f        // ab hier gilt etwas als Gesicht
    private const val UEBERLAPP = 0.4f       // doppelte Funde zusammenfassen
    private const val MIN_PIXEL = 24f        // kleinere Gesichter werden nicht ausgewertet
    private const val MAX_JE_BILD = 20
    private const val PRO_ORDNER_ERST = 20   // erst je Ordner die 20 neuesten Fotos lernen …
    private const val PRO_ORDNER = 80        // … später bis zu 80
    private const val LEER = (0f - 127.5f) / 128f

    // Qualität: Vorbilder (aus den Ordnern) müssen gut sein, Fotos mit Vorschlag dürfen etwas schwächer sein
    private const val VB_SCORE = 0.6f
    private const val VB_PIXEL = 32f
    private const val VB_REST = 8f
    private const val KA_SCORE = 0.55f
    private const val KA_PIXEL = 28f
    private const val KA_REST = 10f

    // Ähnlichkeit zweier Fingerabdrücke (Kosinus: 1 = gleich, um 0 = fremd)
    private const val NACHBAR = 0.40f        // gleiche Person (beim Lernen der Ordner)
    private const val KERN = 0.35f
    private const val VORSCHLAG_MIN = 0.40f  // ab hier gibt es einen Vorschlag …
    private const val ABSTAND_MIN = 0.05f    // … wenn kein anderer Ordner fast genauso gut passt

    private val AUSGESCHLOSSEN = setOf(SwipeOrdner.NAME, "Explizit")

    // Lage von Augen, Nase und Mundwinkeln im ausgerichteten 112×112-Bild (wie beim Training)
    private val ZIEL = floatArrayOf(
        38.2946f, 51.6963f, 73.5318f, 51.5014f, 56.0252f, 71.7366f, 41.5493f, 92.3655f, 70.7299f, 92.2041f
    )

    private var dbInst: GesichterDb? = null
    private fun gdb(ctx: Context): SQLiteDatabase = synchronized(this) {
        (dbInst ?: GesichterDb(ctx.applicationContext).also { dbInst = it }).writableDatabase
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("gesichter", Context.MODE_PRIVATE)
    fun an(ctx: Context): Boolean = prefs(ctx).getBoolean("an", false)
    private fun zahl(n: Int) = String.format(Locale.GERMANY, "%,d", n)

    // ---------------- Steuerung ----------------
    fun einschalten(ctx: Context) {
        prefs(ctx).edit().putBoolean("an", true).apply()
        start(ctx)
    }

    fun pause(ctx: Context) {
        prefs(ctx).edit().putBoolean("an", false).apply()
        stopp = true
    }

    /** Arbeit nur kurz anhalten (z. B. Zeitlimit von Android) – bleibt eingeschaltet und macht später weiter. */
    fun unterbrechen() {
        stopp = true
    }

    /**
     * Startet die Arbeit, wenn die Erkennung eingeschaltet ist und noch Fotos fehlen – möglichst als Hintergrund-Dienst,
     * damit sie auch bei gesperrter App weiterläuft. Nicht aus dem Hauptthread aufrufen (liest die Datenbank).
     */
    fun start(ctx: Context) {
        if (!an(ctx) || laeuft || !startend.compareAndSet(false, true)) return
        try {
            val app = ctx.applicationContext
            val offen = try { arbeitsliste(app).size } catch (_: Throwable) { 0 }
            if (offen == 0) {
                vorschlaegeBeiBedarf(app)
                return
            }
            try {
                ContextCompat.startForegroundService(app, Intent(app, GesichterDienst::class.java))
            } catch (_: Throwable) {
                arbeitStarten(app)   // Android erlaubt den Dienst gerade nicht: dann nur, solange die App offen ist
            }
        } finally {
            startend.set(false)
        }
    }

    /** Die eigentliche Arbeit im Hintergrund-Thread starten (prüft nur Fotos, die noch fehlen). */
    fun arbeitStarten(ctx: Context) {
        if (!an(ctx)) return
        synchronized(this) {
            if (laeuft) return
            laeuft = true
            stopp = false
        }
        val app = ctx.applicationContext
        Thread {
            try {
                arbeiten(app)
            } catch (t: Throwable) {
                fehler = "Fehler: " + (t.message ?: t.javaClass.simpleName)
                text = "Angehalten."
            } finally {
                modelleFreigeben()
                laeuft = false
            }
        }.apply { name = "Gesichter"; priority = Thread.NORM_PRIORITY - 1 }.start()
    }

    fun neuRechnenStart(ctx: Context) {
        val app = ctx.applicationContext
        Thread { try { vorschlaegeRechnen(app) } catch (_: Throwable) {} }.apply { priority = Thread.MIN_PRIORITY }.start()
    }

    /** Nach Änderungen an Ordnern/Zuordnungen die Vorschläge im Hintergrund neu berechnen (schnell, ohne Modelle). */
    fun vorschlaegeBeiBedarf(ctx: Context) {
        if (rechnet || laeuft || !pruefend.compareAndSet(false, true)) return
        val app = ctx.applicationContext
        Thread {
            try {
                if (anzahlGesichter(app) > 0 && standJetzt(app) != stand) vorschlaegeRechnen(app)
            } catch (_: Throwable) {
            } finally {
                pruefend.set(false)
            }
        }.apply { priority = Thread.MIN_PRIORITY }.start()
    }

    fun status(ctx: Context): JSONObject {
        val g = gdb(ctx)
        val bilder = g.rawQuery("SELECT COUNT(*) FROM bild WHERE n>=0", null).use { if (it.moveToFirst()) it.getLong(0) else 0L }
        val vorschlaege = Store.get(ctx).readableDatabase.rawQuery(
            """SELECT COUNT(*) FROM gesicht_vorschlag v JOIN images i ON i.id=v.image_id AND i.path IS NOT NULL""", null
        ).use { if (it.moveToFirst()) it.getLong(0) else 0L }
        return JSONObject().put("an", an(ctx)).put("laeuft", laeuft).put("dienst", GesichterDienst.aktiv)
            .put("fertig", fertig).put("gesamt", gesamt)
            .put("text", text).put("problem", fehler)   // nicht „fehler“: das würde die Oberfläche als Fehlermeldung zeigen
            .put("bilder", bilder).put("gesichter", anzahlGesichter(ctx))
            .put("personen", prefs(ctx).getInt("personen", 0)).put("vorschlaege", vorschlaege)
    }

    private fun anzahlGesichter(ctx: Context): Long =
        gdb(ctx).rawQuery("SELECT COUNT(*) FROM gesicht", null).use { if (it.moveToFirst()) it.getLong(0) else 0L }

    // ---------------- Arbeitsliste ----------------
    private class Auftrag(val pfad: String, val mtime: Long)

    /**
     * Reihenfolge: je Ordner die 20 neuesten Fotos (damit früh Vorschläge möglich sind), dann alle unsortierten
     * Fotos und die nur im Zähne-Ordner, dann je Ordner bis zu 80 Fotos. Fotos aus „Explizit“ werden nicht geprüft.
     */
    private fun arbeitsliste(ctx: Context): List<Auftrag> {
        val db = Store.get(ctx).readableDatabase
        val erledigt = HashMap<String, Long>()
        gdb(ctx).rawQuery("SELECT pfad, mtime FROM bild", null).use { c ->
            while (c.moveToNext()) erledigt[c.getString(0)] = c.getLong(1)
        }
        val auslassen = HashSet<String>()
        db.rawQuery(
            """SELECT i.path FROM assign a JOIN persons p ON p.id=a.person_id JOIN images i ON i.id=a.image_id
               WHERE p.name='Explizit' AND i.path IS NOT NULL""", null
        ).use { c -> while (c.moveToNext()) auslassen += c.getString(0) }
        val gesehen = HashSet<String>()
        val liste = ArrayList<Auftrag>()
        fun nimm(pfad: String?, mtime: Long) {
            if (pfad == null || pfad in auslassen || !gesehen.add(pfad)) return
            if (erledigt[pfad] == mtime) return
            liste += Auftrag(pfad, mtime)
        }
        val ordner = db.rawQuery("SELECT id, name FROM persons WHERE unwichtig=0", null).use { c ->
            buildList { while (c.moveToNext()) if ((c.getString(1) ?: "") !in AUSGESCHLOSSEN) add(c.getLong(0)) }
        }
        fun ausOrdner(pid: Long, anzahl: Int) {
            db.rawQuery(
                """SELECT i.path, i.mtime FROM assign a JOIN images i ON i.id=a.image_id
                   WHERE a.person_id=? AND i.path IS NOT NULL ORDER BY i.mtime DESC LIMIT $anzahl""",
                arrayOf(pid.toString())
            ).use { c -> while (c.moveToNext()) nimm(c.getString(0), c.getLong(1)) }
        }
        for (p in ordner) ausOrdner(p, PRO_ORDNER_ERST)
        db.rawQuery(
            """SELECT i.path, i.mtime FROM images i WHERE i.path IS NOT NULL AND (
                 i.id NOT IN (SELECT image_id FROM assign)
                 OR (i.id IN (SELECT a.image_id FROM assign a JOIN persons p ON p.id=a.person_id WHERE p.name=?)
                     AND i.id NOT IN (SELECT a.image_id FROM assign a JOIN persons p ON p.id=a.person_id WHERE p.name<>?)))
               ORDER BY i.mtime DESC""", arrayOf(SwipeOrdner.NAME, SwipeOrdner.NAME)
        ).use { c -> while (c.moveToNext()) nimm(c.getString(0), c.getLong(1)) }
        for (p in ordner) ausOrdner(p, PRO_ORDNER)
        return liste
    }

    private fun arbeiten(ctx: Context) {
        fehler = ""
        fertig = 0
        gesamt = 0
        text = "Suche Fotos, die noch geprüft werden müssen …"
        val liste = arbeitsliste(ctx)
        gesamt = liste.size
        if (liste.isNotEmpty()) {
            text = "Lade die Erkennungs-Modelle …"
            modelleLaden(ctx)
            val db = gdb(ctx)
            var seitVorschlag = 0
            for (a in liste) {
                if (stopp) break
                text = "Prüfe Fotos: ${zahl(fertig)} von ${zahl(gesamt)}"
                val ergebnis = try {
                    pruefen(File(a.pfad))
                } catch (e: OutOfMemoryError) {
                    null
                } catch (e: Exception) {
                    null
                }
                speichern(db, a, ergebnis)
                fertig++
                if (++seitVorschlag >= 300) {
                    seitVorschlag = 0
                    vorschlaegeRechnen(ctx)
                }
            }
            modelleFreigeben()
        }
        text = "Berechne Vorschläge …"
        vorschlaegeRechnen(ctx)
        text = when {
            stopp -> "Pausiert – ${zahl(fertig)} von ${zahl(gesamt)} Fotos geprüft."
            gesamt == 0 -> "Alle Fotos sind geprüft ✓"
            else -> "Fertig ✓ ${zahl(gesamt)} Fotos geprüft."
        }
    }

    private fun speichern(db: SQLiteDatabase, a: Auftrag, e: List<Ergebnis>?) {
        db.beginTransaction()
        try {
            db.delete("gesicht", "pfad=?", arrayOf(a.pfad))
            if (e != null) for (g in e) {
                db.insert("gesicht", null, ContentValues().apply {
                    put("pfad", a.pfad); put("x", g.x); put("y", g.y); put("b", g.b); put("h", g.h)
                    put("score", g.score); put("px", g.px); put("rest", g.rest); put("emb", zuBytes(g.emb))
                })
            }
            db.insertWithOnConflict("bild", null, ContentValues().apply {
                put("pfad", a.pfad); put("mtime", a.mtime); put("n", e?.size ?: -1)
            }, SQLiteDatabase.CONFLICT_REPLACE)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ---------------- Modelle ----------------
    private var umgebung: OrtEnvironment? = null
    private var finder: OrtSession? = null
    private var abdruck: OrtSession? = null
    private var finderEingang = ""
    private var abdruckEingang = ""
    private val speicher = ArrayList<ByteBuffer>()
    private var findDaten: FloatArray? = null
    private var findPuffer: FloatBuffer? = null

    private fun modelleLaden(ctx: Context) {
        if (finder != null && abdruck != null) return
        val env = OrtEnvironment.getEnvironment()
        umgebung = env
        val kerne = Runtime.getRuntime().availableProcessors()
        fun sitzung(name: String): OrtSession {
            val opt = OrtSession.SessionOptions()
            try {
                opt.setIntraOpNumThreads((kerne / 2).coerceIn(2, 4))
                opt.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                // Modell direkt aus dem App-Paket lesen (liegt dort ungepackt) – kein zweites Exemplar nötig
                val puffer: ByteBuffer? = try {
                    ctx.assets.openFd(name).use { fd ->
                        FileInputStream(fd.fileDescriptor).channel
                            .map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length)
                    }
                } catch (e: Exception) {
                    null
                }
                if (puffer != null) {
                    speicher += puffer
                    return env.createSession(puffer, opt)
                }
                // Notlösung: einmal in den App-Speicher kopieren
                val datei = File(ctx.noBackupFilesDir, name.substringAfterLast('/'))
                if (!datei.isFile) {
                    val tmp = File(datei.path + ".tmp")
                    ctx.assets.open(name).use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                    tmp.renameTo(datei)
                }
                return env.createSession(datei.absolutePath, opt)
            } finally {
                opt.close()
            }
        }
        val f = sitzung(MODELL_FINDEN)
        finder = f
        finderEingang = f.inputNames.first()
        val a = sitzung(MODELL_ABDRUCK)
        abdruck = a
        abdruckEingang = a.inputNames.first()
    }

    private fun modelleFreigeben() {
        try { finder?.close() } catch (_: Exception) {}
        try { abdruck?.close() } catch (_: Exception) {}
        finder = null
        abdruck = null
        speicher.clear()
        findDaten = null
        findPuffer = null
    }

    // ---------------- Ein Foto prüfen ----------------
    private class Fund(val score: Float, val x1: Float, val y1: Float, val x2: Float, val y2: Float, val k: FloatArray)
    private class Ergebnis(
        val x: Float, val y: Float, val b: Float, val h: Float,
        val score: Float, val px: Float, val rest: Float, val emb: FloatArray
    )

    /** null = Foto ließ sich nicht lesen; leere Liste = keine Gesichter */
    private fun pruefen(f: File): List<Ergebnis>? {
        var bmp = Bilder.laden(f, LADEN) ?: return null
        val m = max(bmp.width, bmp.height)
        if (m > LADEN) {
            val s = LADEN.toFloat() / m
            val k = Bitmap.createScaledBitmap(bmp, max(1, (bmp.width * s).toInt()), max(1, (bmp.height * s).toInt()), true)
            if (k !== bmp) bmp.recycle()
            bmp = k
        }
        val w = bmp.width
        val h = bmp.height
        if (w < 32 || h < 32) {
            bmp.recycle(); return emptyList()
        }
        val funde = finden(bmp).filter { min(it.x2 - it.x1, it.y2 - it.y1) >= MIN_PIXEL }.take(MAX_JE_BILD)
        if (funde.isEmpty()) {
            bmp.recycle(); return emptyList()
        }
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        bmp.recycle()
        val n = funde.size
        val flaeche = 3 * 112 * 112
        val eingabe = FloatArray(n * flaeche)
        val reste = FloatArray(n)
        for (i in 0 until n) reste[i] = ausrichten(px, w, h, funde[i].k, eingabe, i * flaeche)
        val emb = fingerabdruecke(eingabe, n)
        return List(n) { i ->
            val g = funde[i]
            Ergebnis(
                g.x1 / w, g.y1 / h, (g.x2 - g.x1) / w, (g.y2 - g.y1) / h,
                g.score, min(g.x2 - g.x1, g.y2 - g.y1), reste[i], emb[i]
            )
        }
    }

    /** Gesichter finden (SCRFD): Foto oben links in ein 640×640-Feld einpassen, Ausgaben auswerten, Doppelte entfernen */
    private fun finden(bmp: Bitmap): List<Fund> {
        val w = bmp.width
        val h = bmp.height
        val nw: Int
        val nh: Int
        if (h > w) {
            nh = GROESSE; nw = max(1, (GROESSE.toLong() * w / h).toInt())
        } else {
            nw = GROESSE; nh = max(1, (GROESSE.toLong() * h / w).toInt())
        }
        val skala = nh.toFloat() / h
        val klein = Bitmap.createScaledBitmap(bmp, nw, nh, true)
        val px = IntArray(nw * nh)
        klein.getPixels(px, 0, nw, 0, 0, nw, nh)
        if (klein !== bmp) klein.recycle()

        val fl = GROESSE * GROESSE
        val daten = findDaten ?: FloatArray(3 * fl).also { findDaten = it }
        java.util.Arrays.fill(daten, LEER)
        for (y in 0 until nh) {
            val von = y * nw
            val nach = y * GROESSE
            for (x in 0 until nw) {
                val c = px[von + x]
                val o = nach + x
                daten[o] = (((c shr 16) and 255) - 127.5f) / 128f
                daten[fl + o] = (((c shr 8) and 255) - 127.5f) / 128f
                daten[2 * fl + o] = ((c and 255) - 127.5f) / 128f
            }
        }
        val puffer = findPuffer
            ?: ByteBuffer.allocateDirect(3 * fl * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().also { findPuffer = it }
        puffer.clear()
        puffer.put(daten)
        puffer.flip()

        // Ausgaben nach ihrer Form zuordnen: Anzahl Ankerpunkte × (1 = Wert, 4 = Rahmen, 10 = fünf Punkte)
        val aus = HashMap<String, FloatArray>()
        OnnxTensor.createTensor(umgebung!!, puffer, longArrayOf(1, 3, GROESSE.toLong(), GROESSE.toLong())).use { t ->
            finder!!.run(mapOf(finderEingang to t)).use { r ->
                for (i in 0 until r.size()) {
                    val v = r.get(i) as? OnnxTensor ?: continue
                    val form = v.info.shape
                    val d = if (form.isEmpty()) 1 else form[form.size - 1].toInt()
                    val fb = v.floatBuffer
                    val a = FloatArray(fb.remaining())
                    fb.get(a)
                    if (d > 0) aus["${a.size / d}:$d"] = a
                }
            }
        }

        val funde = ArrayList<Fund>()
        for (s in intArrayOf(8, 16, 32)) {
            val fw = GROESSE / s
            val n = fw * fw * 2
            val sc = aus["$n:1"] ?: continue
            val bb = aus["$n:4"] ?: continue
            val kp = aus["$n:10"] ?: continue
            for (i in 0 until n) {
                val score = sc[i]
                if (score < SCHWELLE) continue
                val zelle = i / 2
                val cx = ((zelle % fw) * s).toFloat()
                val cy = ((zelle / fw) * s).toFloat()
                val k = FloatArray(10)
                for (j in 0 until 5) {
                    k[2 * j] = (cx + kp[i * 10 + 2 * j] * s) / skala
                    k[2 * j + 1] = (cy + kp[i * 10 + 2 * j + 1] * s) / skala
                }
                funde += Fund(
                    score,
                    (cx - bb[i * 4] * s) / skala, (cy - bb[i * 4 + 1] * s) / skala,
                    (cx + bb[i * 4 + 2] * s) / skala, (cy + bb[i * 4 + 3] * s) / skala, k
                )
            }
        }
        funde.sortByDescending { it.score }
        val behalten = ArrayList<Fund>()
        for (f in funde) {
            var ok = true
            for (g in behalten) {
                val xx1 = max(f.x1, g.x1)
                val yy1 = max(f.y1, g.y1)
                val xx2 = min(f.x2, g.x2)
                val yy2 = min(f.y2, g.y2)
                val schnitt = max(0f, xx2 - xx1 + 1) * max(0f, yy2 - yy1 + 1)
                val a1 = (f.x2 - f.x1 + 1) * (f.y2 - f.y1 + 1)
                val a2 = (g.x2 - g.x1 + 1) * (g.y2 - g.y1 + 1)
                if (schnitt / (a1 + a2 - schnitt) > UEBERLAPP) {
                    ok = false; break
                }
            }
            if (ok) behalten += f
        }
        return behalten
    }

    /**
     * Gesicht an seinen 5 Punkten ausrichten (Drehung, Größe, Verschiebung) und als 112×112 normiert in [ziel] ab [off]
     * schreiben. Rückgabe: mittlere Abweichung der Punkte – groß bei Profil oder verdecktem Gesicht.
     */
    private fun ausrichten(px: IntArray, w: Int, h: Int, k: FloatArray, ziel: FloatArray, off: Int): Float {
        var mpx = 0f; var mpy = 0f; var mqx = 0f; var mqy = 0f
        for (j in 0 until 5) {
            mpx += k[2 * j]; mpy += k[2 * j + 1]; mqx += ZIEL[2 * j]; mqy += ZIEL[2 * j + 1]
        }
        mpx /= 5f; mpy /= 5f; mqx /= 5f; mqy /= 5f
        var sxx = 0f; var na = 0f; var nb = 0f
        for (j in 0 until 5) {
            val x = k[2 * j] - mpx
            val y = k[2 * j + 1] - mpy
            val u = ZIEL[2 * j] - mqx
            val v = ZIEL[2 * j + 1] - mqy
            sxx += x * x + y * y
            na += x * u + y * v
            nb += x * v - y * u
        }
        if (sxx <= 1e-6f) return 999f
        val a = na / sxx
        val b = nb / sxx
        val tx = mqx - (a * mpx - b * mpy)
        val ty = mqy - (b * mpx + a * mpy)
        var rest = 0f
        for (j in 0 until 5) {
            rest += hypot(a * k[2 * j] - b * k[2 * j + 1] + tx - ZIEL[2 * j], b * k[2 * j] + a * k[2 * j + 1] + ty - ZIEL[2 * j + 1])
        }
        val d = a * a + b * b
        val fl = 112 * 112
        for (y in 0 until 112) {
            for (x in 0 until 112) {
                val dx = x - tx
                val dy = y - ty
                val sx = (a * dx + b * dy) / d
                val sy = (-b * dx + a * dy) / d
                val x0 = floor(sx).toInt()
                val y0 = floor(sy).toInt()
                val fx = sx - x0
                val fy = sy - y0
                var r = 0f; var g = 0f; var bl = 0f
                for (q in 0 until 4) {
                    val ox = q and 1
                    val oy = q shr 1
                    val xx = x0 + ox
                    val yy = y0 + oy
                    if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue
                    val gew = (if (ox == 1) fx else 1f - fx) * (if (oy == 1) fy else 1f - fy)
                    val c = px[yy * w + xx]
                    r += ((c shr 16) and 255) * gew
                    g += ((c shr 8) and 255) * gew
                    bl += (c and 255) * gew
                }
                val o = off + y * 112 + x
                ziel[o] = (r - 127.5f) / 127.5f
                ziel[o + fl] = (g - 127.5f) / 127.5f
                ziel[o + 2 * fl] = (bl - 127.5f) / 127.5f
            }
        }
        return rest / 5f
    }

    /** Fingerabdrücke (ArcFace) für n ausgerichtete Gesichter auf einmal, auf Länge 1 gebracht */
    private fun fingerabdruecke(eingabe: FloatArray, n: Int): Array<FloatArray> {
        val puffer = ByteBuffer.allocateDirect(eingabe.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        puffer.put(eingabe)
        puffer.flip()
        OnnxTensor.createTensor(umgebung!!, puffer, longArrayOf(n.toLong(), 3, 112, 112)).use { t ->
            abdruck!!.run(mapOf(abdruckEingang to t)).use { r ->
                val fb = (r.get(0) as OnnxTensor).floatBuffer
                val alle = FloatArray(fb.remaining())
                fb.get(alle)
                val dim = alle.size / n
                return Array(n) { i ->
                    val e = alle.copyOfRange(i * dim, (i + 1) * dim)
                    var s = 0f
                    for (v in e) s += v * v
                    val l = sqrt(s).coerceAtLeast(1e-6f)
                    for (j in e.indices) e[j] /= l
                    e
                }
            }
        }
    }

    // ---------------- Vorschläge ----------------
    private val sperre = Any()

    private fun standJetzt(ctx: Context): String {
        val db = Store.get(ctx).readableDatabase
        fun z(sql: String) = db.rawQuery(sql, null).use { if (it.moveToFirst() && !it.isNull(0)) it.getString(0) else "0" }
        return listOf(
            z("SELECT COUNT(*) FROM assign"), z("SELECT MAX(zeit) FROM s_zuord"), z("SELECT COUNT(*) FROM nein"),
            z("SELECT COUNT(*) FROM persons"), z("SELECT COUNT(*) FROM images WHERE path IS NOT NULL"),
            anzahlGesichter(ctx).toString()
        ).joinToString("|")
    }

    private class Gs(val bild: Long, val e: FloatArray)

    fun vorschlaegeRechnen(ctx: Context) {
        synchronized(sperre) {
            rechnet = true
            try {
                rechnen(ctx)
            } finally {
                rechnet = false
            }
        }
    }

    private fun rechnen(ctx: Context) {
        val stand0 = standJetzt(ctx)
        val store = Store.get(ctx)
        val db = store.readableDatabase
        val nummer = HashMap<String, Long>()
        db.rawQuery("SELECT id, path FROM images WHERE path IS NOT NULL", null).use { c ->
            while (c.moveToNext()) nummer[c.getString(1)] = c.getLong(0)
        }
        val ordnerName = HashMap<Long, String>()
        db.rawQuery("SELECT id, name FROM persons WHERE unwichtig=0", null).use { c ->
            while (c.moveToNext()) ordnerName[c.getLong(0)] = c.getString(1) ?: ""
        }
        val zahnOrdner = ordnerName.entries.firstOrNull { it.value == SwipeOrdner.NAME }?.key
        val zuordnung = HashMap<Long, MutableList<Long>>()
        db.rawQuery("SELECT image_id, person_id FROM assign", null).use { c ->
            while (c.moveToNext()) zuordnung.getOrPut(c.getLong(0)) { ArrayList() }.add(c.getLong(1))
        }
        val nein = HashSet<String>()
        db.rawQuery("SELECT image_id, person_id FROM nein", null).use { c ->
            while (c.moveToNext()) nein += "${c.getLong(0)}:${c.getLong(1)}"
        }

        // Gesichter einlesen: aus Ordnern → Vorbilder, aus unsortierten / nur-Zähne-Fotos → brauchen Vorschlag
        val vorbilder = HashMap<Long, MutableList<Gs>>()
        val kandidaten = ArrayList<Gs>()
        gdb(ctx).rawQuery("SELECT pfad, score, px, rest, emb FROM gesicht", null).use { c ->
            while (c.moveToNext()) {
                val bild = nummer[c.getString(0)] ?: continue
                val score = c.getFloat(1)
                val px = c.getFloat(2)
                val rest = c.getFloat(3)
                val ord = zuordnung[bild]
                val offen = ord == null || ord.isEmpty() || (zahnOrdner != null && ord.all { it == zahnOrdner })
                if (offen) {
                    if (score >= KA_SCORE && px >= KA_PIXEL && rest <= KA_REST) kandidaten += Gs(bild, ausBytes(c.getBlob(4)))
                } else if (score >= VB_SCORE && px >= VB_PIXEL && rest <= VB_REST) {
                    var e: FloatArray? = null
                    for (p in ord!!) {
                        val name = ordnerName[p] ?: continue
                        if (name in AUSGESCHLOSSEN) continue
                        val liste = vorbilder.getOrPut(p) { ArrayList() }
                        if (liste.size >= 200) continue
                        val emb = e ?: ausBytes(c.getBlob(4))
                        e = emb
                        liste += Gs(bild, emb)
                    }
                }
            }
        }

        // Je Ordner: Gibt es eine Person, die klar überwiegt? Dann sind ihre Gesichter die Vorbilder.
        val vorbild = HashMap<Long, Array<FloatArray>>()
        val mitte = HashMap<Long, FloatArray>()
        for ((p, liste) in vorbilder) {
            val n = liste.size
            if (n < 3) continue
            val nachbarn = IntArray(n)
            for (i in 0 until n) for (j in i + 1 until n) {
                if (liste[i].bild == liste[j].bild) continue
                if (punkt(liste[i].e, liste[j].e) >= NACHBAR) {
                    nachbarn[i]++; nachbarn[j]++
                }
            }
            var anker = 0
            for (i in 1 until n) if (nachbarn[i] > nachbarn[anker]) anker = i
            if (nachbarn[anker] < 2) continue
            val kern = (0 until n).filter {
                it == anker || (liste[it].bild != liste[anker].bild && punkt(liste[it].e, liste[anker].e) >= NACHBAR)
            }
            val z1 = mittel(kern.map { liste[it].e })
            val mitglieder = (0 until n).filter { punkt(liste[it].e, z1) >= KERN }
            val bilderMit = mitglieder.map { liste[it].bild }.toSet().size
            val bilderAlle = liste.map { it.bild }.toSet().size
            if (bilderMit < 3 || bilderMit < 0.3 * bilderAlle) continue
            val z2 = mittel(mitglieder.map { liste[it].e })
            val beste = mitglieder.sortedByDescending { punkt(liste[it].e, z2) }.take(40)
            vorbild[p] = Array(beste.size) { liste[beste[it]].e }
            mitte[p] = z2
        }
        prefs(ctx).edit().putInt("personen", vorbild.size).apply()

        // Für jedes Gesicht ohne Ordner: bester Ordner (Mittel der 3 ähnlichsten Vorbilder), mit Abstand zum zweitbesten
        val ergebnis = HashMap<Long, Pair<Long, Float>>()
        val ordnerListe = vorbild.keys.toList()
        if (ordnerListe.isNotEmpty()) for (k in kandidaten) {
            val grob = ordnerListe.map { it to punkt(k.e, mitte[it]!!) }.sortedByDescending { it.second }.take(6)
            var p1 = -1L
            var s1 = -1f
            var s2 = -1f
            for ((p, _) in grob) {
                if ("${k.bild}:$p" in nein) continue
                if (zuordnung[k.bild]?.contains(p) == true) continue
                val r = vorbild[p]!!
                var a = -1f; var b = -1f; var c3 = -1f
                for (e in r) {
                    val s = punkt(k.e, e)
                    if (s > a) {
                        c3 = b; b = a; a = s
                    } else if (s > b) {
                        c3 = b; b = s
                    } else if (s > c3) c3 = s
                }
                val m = when {
                    r.size >= 3 -> (a + b + c3) / 3f
                    r.size == 2 -> (a + b) / 2f
                    else -> a
                }
                if (m > s1) {
                    s2 = s1; s1 = m; p1 = p
                } else if (m > s2) s2 = m
            }
            if (p1 < 0 || s1 < VORSCHLAG_MIN || s1 - s2 < ABSTAND_MIN) continue
            val alt = ergebnis[k.bild]
            if (alt == null || s1 > alt.second) ergebnis[k.bild] = p1 to s1
        }

        val w = store.writableDatabase
        w.beginTransaction()
        try {
            w.execSQL("DELETE FROM gesicht_vorschlag")
            val st = w.compileStatement("INSERT OR REPLACE INTO gesicht_vorschlag(image_id,person_id,sim) VALUES(?,?,?)")
            for ((bild, t) in ergebnis) {
                st.clearBindings()
                st.bindLong(1, bild)
                st.bindLong(2, t.first)
                st.bindDouble(3, Math.round(t.second * 1000.0) / 1000.0)
                st.executeInsert()
            }
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
        stand = stand0
    }

    private fun punkt(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in a.indices) s += a[i] * b[i]
        return s
    }

    private fun mittel(l: List<FloatArray>): FloatArray {
        val m = FloatArray(l[0].size)
        for (e in l) for (i in m.indices) m[i] += e[i]
        var s = 0f
        for (v in m) s += v * v
        val n = sqrt(s).coerceAtLeast(1e-6f)
        for (i in m.indices) m[i] /= n
        return m
    }

    private fun zuBytes(f: FloatArray): ByteArray {
        val b = ByteBuffer.allocate(f.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (v in f) b.putFloat(v)
        return b.array()
    }

    private fun ausBytes(b: ByteArray): FloatArray {
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(b.size / 4) { bb.getFloat() }
    }
}
