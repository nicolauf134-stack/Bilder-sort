package de.nico.bildgalerie

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Kopiert alle Fotos der App 1:1 mit ihren Ordnern auf einen Datenträger (USB-Stick, Festplatte, SD-Karte …).
 *
 * Sicherheit:
 * - Die Fotos auf dem Handy werden nur gelesen – nie verändert, verschoben oder gelöscht.
 * - Auf dem Datenträger wird kein Foto gelöscht oder überschrieben. Fotos, die es in der App nicht mehr gibt,
 *   kommen in „_Aus der App entfernt“; ein geändertes Foto behält seine alte Fassung als „… (vorher).jpg“.
 * - Jede Datei wird erst als „….teil“ geschrieben, die Größe geprüft und erst dann umbenannt:
 *   eine Datei mit fertigem Namen ist immer vollständig.
 * - Anhalten geht jederzeit. Beim nächsten Start wird nur kopiert, was noch fehlt – kein Foto doppelt.
 *
 * Auf dem Datenträger entsteht der Ordner „Galerie“ mit einem Unterordner je App-Ordner, „Unsortiert“ und
 * „Fotos ansehen.html“ – eine Ansicht wie in der App, die ohne Installation in jedem Browser läuft.
 */
object Export {
    private const val HAUPT = "Galerie"
    private const val DATEN = "_Galerie-Daten"
    private const val ANSICHT = "Fotos ansehen.html"
    private const val ENTFERNT = "_Aus der App entfernt"
    private const val UNSORTIERT = -1L
    private const val WEG = -2L
    private const val RECHTE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    @Volatile var laeuft = false
    @Volatile private var stopp = false
    @Volatile var fertig = 0
    @Volatile var gesamt = 0
    @Volatile var neu = 0
    @Volatile var bytes = 0L
    @Volatile var text = ""
    @Volatile var fehler = ""

    private class Abbruch : Exception()
    private class Eintrag(val id: String, val name: String, val groesse: Long, val ordner: Boolean)
    private class Foto(val pfad: String, val mtime: Long, val groesse: Long)
    private class Je(val pid: Long, val pfad: String, val name: String, val groesse: Long)

    // ---------------- Merkliste: was liegt geprüft auf welchem Datenträger ----------------
    private class Journal(ctx: Context) : SQLiteOpenHelper(ctx, "export.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE ordner(ziel TEXT, pid INTEGER, name TEXT, PRIMARY KEY(ziel, pid))")
            db.execSQL("CREATE TABLE datei(ziel TEXT, pid INTEGER, pfad TEXT, name TEXT, groesse INTEGER, PRIMARY KEY(ziel, pid, pfad))")
        }

        override fun onUpgrade(db: SQLiteDatabase, alt: Int, neu: Int) {}
    }

    private var jInst: Journal? = null
    private fun jdb(ctx: Context): SQLiteDatabase = synchronized(this) {
        (jInst ?: Journal(ctx.applicationContext).also { jInst = it }).writableDatabase
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("export", Context.MODE_PRIVATE)
    fun ziel(ctx: Context): String? = prefs(ctx).getString("ziel", null)

    /** Vom Nutzer gewählten Ordner/Datenträger merken (Zugriff bleibt auch nach Neustart erhalten). */
    fun zielSetzen(ctx: Context, baum: Uri) {
        val cr = ctx.contentResolver
        try { cr.takePersistableUriPermission(baum, RECHTE) } catch (_: Exception) {}
        val alt = ziel(ctx)
        if (alt != null && alt != baum.toString()) try { cr.releasePersistableUriPermission(Uri.parse(alt), RECHTE) } catch (_: Exception) {}
        val name = try {
            anzeigeName(cr, DocumentsContract.buildDocumentUriUsingTree(baum, DocumentsContract.getTreeDocumentId(baum)))
        } catch (_: Exception) { null }
        prefs(ctx).edit().putString("ziel", baum.toString()).putString("zielname", name ?: "Datenträger").apply()
    }

    fun status(ctx: Context): JSONObject {
        val p = prefs(ctx)
        return JSONObject().put("ziel", ziel(ctx) != null).put("zielname", p.getString("zielname", "") ?: "")
            .put("laeuft", laeuft).put("dienst", ExportDienst.aktiv).put("fertig", fertig).put("gesamt", gesamt)
            .put("neu", neu).put("bytes", bytes).put("text", text).put("problem", fehler)
            .put("zuletzt", p.getLong("zuletzt", 0L)).put("unsortiert", p.getBoolean("unsortiert", true))
    }

    /** Startet das Kopieren – möglichst als Hintergrund-Dienst, damit es auch bei gesperrtem Handy weiterläuft. */
    fun start(ctx: Context, unsortiert: Boolean) {
        if (laeuft || ziel(ctx) == null) return
        prefs(ctx).edit().putBoolean("unsortiert", unsortiert).apply()
        val app = ctx.applicationContext
        try {
            ContextCompat.startForegroundService(app, Intent(app, ExportDienst::class.java))
        } catch (_: Throwable) {
            arbeitStarten(app)
        }
    }

    fun stoppen() {
        stopp = true
    }

    fun arbeitStarten(ctx: Context) {
        synchronized(this) {
            if (laeuft) return
            laeuft = true
            stopp = false
        }
        val app = ctx.applicationContext
        Thread {
            try {
                arbeiten(app)
            } catch (_: Abbruch) {
                text = "Angehalten – ${zahl(fertig)} von ${zahl(gesamt)} erledigt. „Weiter“ macht genau dort weiter."
            } catch (t: Throwable) {
                fehler = t.message ?: t.javaClass.simpleName
                text = "Unterbrochen. Beim nächsten Start geht es weiter – ohne doppelte Fotos."
            } finally {
                laeuft = false
            }
        }.apply { name = "Export"; priority = Thread.NORM_PRIORITY - 1 }.start()
    }

    private fun zahl(n: Int) = String.format(Locale.GERMANY, "%,d", n)

    // ---------------- die eigentliche Arbeit ----------------
    private fun arbeiten(ctx: Context) {
        fehler = ""; fertig = 0; gesamt = 0; neu = 0; bytes = 0L
        text = "Prüfe den Datenträger …"
        val zielStr = ziel(ctx) ?: throw IllegalStateException("Noch kein Datenträger gewählt")
        val baum = Uri.parse(zielStr)
        val cr = ctx.contentResolver
        val wurzel = DocumentsContract.getTreeDocumentId(baum)
        val oben = try {
            kinder(cr, baum, wurzel)
        } catch (e: Exception) {
            throw IllegalStateException("Datenträger nicht erreichbar – ist er angesteckt? Sonst unter „Ziel“ neu wählen.")
        }

        // 1) Was gehört wohin? Alle Ordner der App und „Unsortiert“
        text = "Lese die Ordner der App …"
        val store = Store.get(ctx)
        try { store.anzahlNeuOffen() } catch (_: Exception) {}   // legt die Tabellen für „Neu“ an, falls nötig
        val db = store.readableDatabase
        val appName = LinkedHashMap<Long, String>()
        db.rawQuery("SELECT id, name FROM persons ORDER BY id", null).use { c ->
            while (c.moveToNext()) appName[c.getLong(0)] = (c.getString(1) ?: "").ifBlank { "Ordner ${c.getLong(0)}" }
        }
        val inhalt = LinkedHashMap<Long, ArrayList<Foto>>()
        for (pid in appName.keys) inhalt[pid] = ArrayList()
        val gewollt = HashSet<String>()   // „Ordner|Pfad“ – jedes Foto je Ordner genau einmal
        val gelesen = HashMap<String, Foto?>()
        fun foto(pfad: String, mtime: Long): Foto? =
            gelesen.getOrPut(pfad) { File(pfad).let { if (it.isFile) Foto(pfad, mtime, it.length()) else null } }
        db.rawQuery(
            """SELECT a.person_id, i.path, i.mtime FROM assign a JOIN images i ON i.id=a.image_id
               WHERE i.path IS NOT NULL ORDER BY i.mtime DESC, i.id DESC""", null
        ).use { c ->
            while (c.moveToNext()) {
                val pid = c.getLong(0)
                val l = inhalt[pid] ?: continue
                val f = foto(c.getString(1), c.getLong(2)) ?: continue
                if (gewollt.add("$pid|${f.pfad}")) l += f
            }
        }
        if (prefs(ctx).getBoolean("unsortiert", true)) {
            appName[UNSORTIERT] = "Unsortiert"
            val l = ArrayList<Foto>()
            inhalt[UNSORTIERT] = l
            db.rawQuery(
                """SELECT i.path, i.mtime FROM images i WHERE i.path IS NOT NULL
                   AND i.id NOT IN (SELECT image_id FROM assign) AND i.id NOT IN (SELECT image_id FROM neu)
                   ORDER BY i.mtime DESC, i.id DESC""", null
            ).use { c ->
                while (c.moveToNext()) {
                    val f = foto(c.getString(0), c.getLong(1)) ?: continue
                    if (gewollt.add("$UNSORTIERT|${f.pfad}")) l += f
                }
            }
        }
        gesamt = gewollt.size

        // 2) Merkliste dieses Datenträgers
        val j = jdb(ctx)
        val journal = HashMap<String, Je>()
        j.rawQuery("SELECT pid, pfad, name, groesse FROM datei WHERE ziel=?", arrayOf(zielStr)).use { c ->
            while (c.moveToNext()) Je(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3)).let { journal["${it.pid}|${it.pfad}"] = it }
        }
        val gemerkt = HashMap<Long, String>()
        j.rawQuery("SELECT pid, name FROM ordner WHERE ziel=?", arrayOf(zielStr)).use { c ->
            while (c.moveToNext()) gemerkt[c.getLong(0)] = c.getString(1)
        }
        fun merken(e: Je) {
            j.insertWithOnConflict("datei", null, ContentValues().apply {
                put("ziel", zielStr); put("pid", e.pid); put("pfad", e.pfad); put("name", e.name); put("groesse", e.groesse)
            }, SQLiteDatabase.CONFLICT_REPLACE)
            journal["${e.pid}|${e.pfad}"] = e
        }
        fun vergessen(e: Je) {
            j.delete("datei", "ziel=? AND pid=? AND pfad=?", arrayOf(zielStr, e.pid.toString(), e.pfad))
            journal.remove("${e.pid}|${e.pfad}")
        }

        // 3) Hauptordner „Galerie“ und je App-Ordner ein Unterordner (Namen bleiben gleich, Umbenennungen werden übernommen)
        val galerieId = oben[HAUPT.lowercase()]?.takeIf { it.ordner }?.id ?: ordnerAnlegen(cr, baum, wurzel, HAUPT)
        val unter = kinder(cr, baum, galerieId)
        val belegt = hashSetOf(DATEN.lowercase(), ANSICHT.lowercase(), ENTFERNT.lowercase())
        for (n in gemerkt.values) belegt += n.lowercase()
        fun frei(wunsch: String): String {
            var n = wunsch
            var k = 2
            while (n.lowercase() in belegt) n = "$wunsch (${k++})"
            return n
        }
        val zielOrdner = HashMap<Long, String>()
        // Ordner, die es in der App nicht mehr gibt: Name behalten, damit ihre Fotos umziehen können
        for ((pid, n) in gemerkt) if (pid !in appName) zielOrdner[pid] = n
        zielOrdner[WEG] = ENTFERNT
        for ((pid, name) in appName) {
            val wunsch = sauber(name, "Ordner")
            val alt = gemerkt[pid]
            val n = when {
                alt == null -> frei(wunsch)
                alt.equals(wunsch, ignoreCase = true) -> alt
                else -> {
                    // In der App umbenannt → Ordner auf dem Datenträger mit umbenennen
                    belegt -= alt.lowercase()
                    val neuName = frei(wunsch)
                    val e = unter[alt.lowercase()]
                    if (e == null || !e.ordner) neuName
                    else try {
                        val u = DocumentsContract.renameDocument(cr, kind(baum, e.id), neuName) ?: kind(baum, e.id)
                        val echt = anzeigeName(cr, u) ?: neuName
                        unter.remove(alt.lowercase())
                        unter[echt.lowercase()] = Eintrag(DocumentsContract.getDocumentId(u), echt, -1, true)
                        echt
                    } catch (_: Exception) {
                        alt
                    }
                }
            }
            belegt += n.lowercase()
            zielOrdner[pid] = n
            j.insertWithOnConflict("ordner", null, ContentValues().apply {
                put("ziel", zielStr); put("pid", pid); put("name", n)
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
        val ordnerIds = HashMap<Long, String>()
        fun ordnerId(pid: Long): String = ordnerIds.getOrPut(pid) {
            val n = zielOrdner[pid]!!
            unter[n.lowercase()]?.takeIf { it.ordner }?.id ?: ordnerAnlegen(cr, baum, galerieId, n).also {
                unter[n.lowercase()] = Eintrag(it, n, -1, true)
            }
        }
        val listen = HashMap<Long, HashMap<String, Eintrag>>()
        fun liste(pid: Long): HashMap<String, Eintrag> = listen.getOrPut(pid) {
            val m = kinder(cr, baum, ordnerId(pid))
            // Reste abgebrochener Kopien (nie vollständige Fotos) wegräumen
            for (k in m.keys.filter { it.endsWith(".teil") }) {
                try { DocumentsContract.deleteDocument(cr, kind(baum, m[k]!!.id)) } catch (_: Exception) {}
                m.remove(k)
            }
            m
        }

        try {
            // 4) Fotos, die in der App den Ordner gewechselt haben, auf dem Datenträger verschieben statt neu kopieren
            text = "Gleiche Änderungen aus der App ab …"
            for (e in ArrayList(journal.values)) {
                if (stopp) throw Abbruch()
                if ("${e.pid}|${e.pfad}" in gewollt) continue
                val nach = inhalt.keys.firstOrNull { "$it|${e.pfad}" in gewollt && "$it|${e.pfad}" !in journal } ?: WEG
                if (nach == e.pid) continue
                if (e.pid != WEG && e.pid !in zielOrdner) { vergessen(e); continue }
                val von = liste(e.pid)
                val datei = von[e.name.lowercase()]
                if (datei == null || datei.ordner) { vergessen(e); continue }
                val dort = liste(nach)
                var name = datei.name
                if (name.lowercase() in dort) name = mitKuerzel(name, e.pfad)
                if (name.lowercase() in dort) continue
                try {
                    var u = DocumentsContract.moveDocument(cr, kind(baum, datei.id), kind(baum, ordnerId(e.pid)), kind(baum, ordnerId(nach)))
                        ?: continue
                    if (name != datei.name) u = DocumentsContract.renameDocument(cr, u, name) ?: u
                    val echt = anzeigeName(cr, u) ?: name
                    von.remove(datei.name.lowercase())
                    dort[echt.lowercase()] = Eintrag(DocumentsContract.getDocumentId(u), echt, datei.groesse, false)
                    vergessen(e)
                    merken(Je(nach, e.pfad, echt, datei.groesse))
                } catch (_: Exception) {
                    // Verschieben geht hier nicht – dann bleibt die alte Kopie, wo sie ist
                }
            }

            // 5) Kopieren, was noch fehlt
            for ((pid, fotos) in inhalt) {
                if (stopp) throw Abbruch()
                val da = liste(pid)
                val oid = ordnerId(pid)
                val anzahl = HashMap<String, Int>()
                for (f in fotos) File(f.pfad).name.lowercase().let { anzahl[it] = (anzahl[it] ?: 0) + 1 }
                val vergeben = HashSet<String>()
                for (f in fotos) {
                    if (stopp) throw Abbruch()
                    text = "„${appName[pid]}“ · ${zahl(fertig)} von ${zahl(gesamt)} Fotos"
                    val je = journal["$pid|${f.pfad}"]
                    val original = File(f.pfad).name
                    var name = je?.name ?: sauber(original, "Foto").let { if ((anzahl[original.lowercase()] ?: 0) > 1) mitKuerzel(it, f.pfad) else it }
                    if (je == null && name.lowercase() in vergeben) name = mitKuerzel(name, f.pfad)
                    var vorhanden = da[name.lowercase()]
                    if (vorhanden != null && (vorhanden.ordner || je == null) && vorhanden.groesse != f.groesse) {
                        // Gleicher Name, aber eine andere Datei, die nicht von hier stammt → eigener Name
                        name = mitKuerzel(name, f.pfad)
                        vorhanden = da[name.lowercase()]
                    }
                    if (vorhanden != null && !vorhanden.ordner && vorhanden.groesse == f.groesse) {
                        if (je == null || je.name != vorhanden.name) merken(Je(pid, f.pfad, vorhanden.name, f.groesse))
                    } else {
                        if (vorhanden != null && !vorhanden.ordner) {
                            // Das Foto wurde auf dem Handy geändert: alte Fassung behalten, neue daneben
                            val alt = freiIn(vorher(vorhanden.name), da)
                            try {
                                val u = DocumentsContract.renameDocument(cr, kind(baum, vorhanden.id), alt) ?: kind(baum, vorhanden.id)
                                da.remove(vorhanden.name.lowercase())
                                val echt = anzeigeName(cr, u) ?: alt
                                da[echt.lowercase()] = Eintrag(DocumentsContract.getDocumentId(u), echt, vorhanden.groesse, false)
                            } catch (_: Exception) {
                                name = mitKuerzel(name, f.pfad + "|" + f.groesse)
                            }
                        }
                        val e = kopieren(cr, baum, oid, da, File(f.pfad), name)
                        da[e.name.lowercase()] = e
                        merken(Je(pid, f.pfad, e.name, e.groesse))
                        neu++
                    }
                    vergeben += (journal["$pid|${f.pfad}"]?.name ?: name).lowercase()
                    fertig++
                }
            }
            prefs(ctx).edit().putLong("zuletzt", System.currentTimeMillis()).apply()
            text = if (neu == 0) "Alles ist schon auf dem Datenträger ✓ (${zahl(gesamt)} Fotos)"
            else "Fertig ✓ ${zahl(neu)} Fotos neu kopiert – insgesamt ${zahl(gesamt)} Fotos auf dem Datenträger."
        } finally {
            // Die Ansicht immer auf den Stand bringen – auch nach dem Anhalten (zeigt nur, was wirklich da ist)
            try {
                ansichtSchreiben(ctx, cr, baum, galerieId, unter, appName, inhalt, zielOrdner, journal)
            } catch (_: Exception) {
            }
        }
    }

    // ---------------- Ansicht „Fotos ansehen.html“ ----------------
    private fun ansichtSchreiben(
        ctx: Context, cr: ContentResolver, baum: Uri, galerieId: String, unter: HashMap<String, Eintrag>,
        appName: Map<Long, String>, inhalt: Map<Long, List<Foto>>, zielOrdner: Map<Long, String>, journal: Map<String, Je>
    ) {
        val ordner = JSONArray()
        val reihenfolge = appName.keys.filter { it >= 0 }.sortedBy { appName[it]!!.lowercase(Locale.GERMANY) } +
            appName.keys.filter { it < 0 }
        for (pid in reihenfolge) {
            val fotos = JSONArray()
            for (f in inhalt[pid] ?: emptyList()) {
                val e = journal["$pid|${f.pfad}"] ?: continue
                fotos.put(JSONArray().put(e.name).put(f.mtime))
            }
            ordner.put(JSONObject().put("name", appName[pid]).put("dir", zielOrdner[pid]).put("fotos", fotos))
        }
        val weg = JSONArray()
        for (e in journal.values) if (e.pid == WEG) weg.put(JSONArray().put(e.name).put(0))
        if (weg.length() > 0) ordner.put(JSONObject().put("name", ENTFERNT).put("dir", ENTFERNT).put("fotos", weg).put("weg", true))
        val stand = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(Date())
        val daten = "window.GALERIE=" + JSONObject().put("stand", stand).put("ordner", ordner).toString() + ";\n"

        val datenId = unter[DATEN.lowercase()]?.takeIf { it.ordner }?.id
            ?: ordnerAnlegen(cr, baum, galerieId, DATEN).also { unter[DATEN.lowercase()] = Eintrag(it, DATEN, -1, true) }
        dateiErsetzen(cr, baum, datenId, "daten.js", daten.toByteArray())
        val html = ctx.assets.open("ansicht.html").use { it.readBytes() }
        dateiErsetzen(cr, baum, galerieId, ANSICHT, html)
    }

    /** Eigene kleine Datei (Ansicht/Liste) sicher ersetzen: erst vollständig schreiben, dann tauschen. */
    private fun dateiErsetzen(cr: ContentResolver, baum: Uri, ordnerId: String, name: String, inhalt: ByteArray) {
        val da = kinder(cr, baum, ordnerId)
        da["$name.teil".lowercase()]?.let { try { DocumentsContract.deleteDocument(cr, kind(baum, it.id)) } catch (_: Exception) {} }
        val u = DocumentsContract.createDocument(cr, kind(baum, ordnerId), "application/octet-stream", "$name.teil") ?: return
        (cr.openOutputStream(u, "w") ?: return).use { it.write(inhalt) }
        if (groesse(cr, u) != inhalt.size.toLong()) { try { DocumentsContract.deleteDocument(cr, u) } catch (_: Exception) {}; return }
        da[name.lowercase()]?.let { DocumentsContract.deleteDocument(cr, kind(baum, it.id)) }
        DocumentsContract.renameDocument(cr, u, name)
    }

    // ---------------- Datenträger-Hilfen (Speicherzugriffs-Framework) ----------------
    private fun kind(baum: Uri, id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(baum, id)

    private fun kinder(cr: ContentResolver, baum: Uri, id: String): HashMap<String, Eintrag> {
        val m = HashMap<String, Eintrag>()
        val u = DocumentsContract.buildChildDocumentsUriUsingTree(baum, id)
        val spalten = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        (cr.query(u, spalten, null, null, null) ?: throw IllegalStateException("Ordner nicht lesbar")).use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                m[name.lowercase()] = Eintrag(
                    c.getString(0), name, if (c.isNull(2)) -1L else c.getLong(2),
                    c.getString(3) == DocumentsContract.Document.MIME_TYPE_DIR
                )
            }
        }
        return m
    }

    private fun ordnerAnlegen(cr: ContentResolver, baum: Uri, elternId: String, name: String): String {
        val u = DocumentsContract.createDocument(cr, kind(baum, elternId), DocumentsContract.Document.MIME_TYPE_DIR, name)
            ?: throw IllegalStateException("Ordner „$name“ lässt sich auf dem Datenträger nicht anlegen")
        return DocumentsContract.getDocumentId(u)
    }

    private fun anzeigeName(cr: ContentResolver, u: Uri): String? =
        cr.query(u, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    private fun groesse(cr: ContentResolver, u: Uri): Long =
        cr.query(u, arrayOf(DocumentsContract.Document.COLUMN_SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
        } ?: -1L

    /** Ein Foto byte-genau kopieren: erst „….teil“, Größe prüfen, dann umbenennen. */
    private fun kopieren(cr: ContentResolver, baum: Uri, ordnerId: String, da: HashMap<String, Eintrag>, quelle: File, name: String): Eintrag {
        val teil = "$name.teil"
        da.remove(teil.lowercase())?.let { try { DocumentsContract.deleteDocument(cr, kind(baum, it.id)) } catch (_: Exception) {} }
        val u = DocumentsContract.createDocument(cr, kind(baum, ordnerId), "application/octet-stream", teil)
            ?: throw IllegalStateException("Auf dem Datenträger lässt sich keine Datei anlegen – voll oder schreibgeschützt?")
        var ok = false
        try {
            val laenge = quelle.length()
            (cr.openOutputStream(u, "w") ?: throw IllegalStateException("Datenträger nicht beschreibbar")).use { o ->
                FileInputStream(quelle).use { i ->
                    val b = ByteArray(1 shl 18)
                    while (true) {
                        if (stopp) throw Abbruch()
                        val n = i.read(b)
                        if (n < 0) break
                        o.write(b, 0, n)
                        bytes += n
                    }
                }
            }
            if (groesse(cr, u) != laenge) throw IllegalStateException("Die Kopie von „${quelle.name}“ ist unvollständig – Datenträger voll?")
            val fertigU = DocumentsContract.renameDocument(cr, u, name) ?: u
            val echt = anzeigeName(cr, fertigU) ?: name
            ok = true
            return Eintrag(DocumentsContract.getDocumentId(fertigU), echt, laenge, false)
        } finally {
            if (!ok) try { DocumentsContract.deleteDocument(cr, u) } catch (_: Exception) {}
        }
    }

    // ---------------- Namen ----------------
    private val VERBOTEN = Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]")
    private val RESERVIERT = Regex("^(con|prn|aux|nul|com[1-9]|lpt[1-9])(\\..*)?$", RegexOption.IGNORE_CASE)

    /** Name, der auf USB-Sticks (FAT32/exFAT) und unter Windows erlaubt ist */
    private fun sauber(name: String, ersatz: String): String {
        var n = name.replace(VERBOTEN, "_").trim().trimEnd('.', ' ')
        if (n.length > 120) {
            val p = n.lastIndexOf('.')
            n = if (p > 0 && n.length - p <= 6) n.substring(0, 120 - (n.length - p)) + n.substring(p) else n.substring(0, 120)
        }
        if (n.isEmpty()) n = ersatz
        if (RESERVIERT.matches(n)) n = "_$n"
        return n
    }

    /** Gleicher Name im selben Ordner: festes Kürzel aus dem Pfad auf dem Handy (bleibt bei jedem Lauf gleich) */
    private fun mitKuerzel(name: String, schluessel: String): String {
        val h = MessageDigest.getInstance("SHA-1").digest(schluessel.toByteArray()).joinToString("") { "%02x".format(it) }.take(6)
        val p = name.lastIndexOf('.')
        return if (p > 0) "${name.substring(0, p)}~$h${name.substring(p)}" else "$name~$h"
    }

    private fun vorher(name: String): String {
        val p = name.lastIndexOf('.')
        return if (p > 0) "${name.substring(0, p)} (vorher)${name.substring(p)}" else "$name (vorher)"
    }

    private fun freiIn(wunsch: String, da: Map<String, Eintrag>): String {
        if (wunsch.lowercase() !in da) return wunsch
        val p = wunsch.lastIndexOf('.')
        var k = 2
        while (true) {
            val n = if (p > 0) "${wunsch.substring(0, p)} $k${wunsch.substring(p)}" else "$wunsch $k"
            if (n.lowercase() !in da) return n
            k++
        }
    }
}
