package de.nico.bildgalerie

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** Einstellungen der App. */
class Prefs(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("galerie", Context.MODE_PRIVATE)
    var quellen: List<String>
        get() = p.getString("quellen", "")!!.split("\n").filter { it.isNotBlank() }
        set(v) = p.edit().putString("quellen", v.joinToString("\n")).apply()
    var pc: String
        get() = p.getString("pc", "")!!
        set(v) = p.edit().putString("pc", v).apply()
    var code: String
        get() = p.getString("code", "")!!
        set(v) = p.edit().putString("code", v).apply()
    /** Geheimzahl für den Taschenrechner (danach "=" tippen). */
    var pin: String
        get() = p.getString("pin", "4313")!!
        set(v) = p.edit().putString("pin", v).apply()
    /** Abgleich: Uhrzeit des PCs beim letzten Abgleich / eigene Uhrzeit beim letzten Abgleich */
    var seitPc: Double
        get() = p.getString("seit_pc", "0")!!.toDouble()
        set(v) = p.edit().putString("seit_pc", v.toString()).apply()
    var seitLokal: Double
        get() = p.getString("seit_lokal", "0")!!.toDouble()
        set(v) = p.edit().putString("seit_lokal", v.toString()).apply()
    var merkmaleVersion: Long
        get() = p.getLong("mv", 0L)
        set(v) = p.edit().putLong("mv", v).apply()
    var begriffe: List<String>
        get() = p.getString("begriffe", "")!!.split("\n").filter { it.isNotEmpty() }
        set(v) = p.edit().putString("begriffe", v.joinToString("\n")).apply()
    var coverVersion: Int
        get() = p.getInt("cv", 0)
        set(v) = p.edit().putInt("cv", v).apply()
}

/**
 * Übernimmt die Sortierung vom PC-Programm:
 *  1. Ordner, Namen und Zuordnungen vom PC laden
 *  2. Die Bilder auf dem Handy suchen (gleicher Name + gleiche Größe) – nur lesen
 *  3. Bilder, die auf dem Handy fehlen, vom PC in den privaten App-Speicher laden
 *  4. Gesichts-Cover der Ordner vom PC laden
 */
object Importer {
    @Volatile var laeuft = false
    @Volatile var text = ""
    @Volatile var fertig = 0
    @Volatile var gesamt = 0

    fun basis(adr: String): String {
        val a = adr.trim().trimEnd('/')
        val s = if (a.startsWith("http://") || a.startsWith("https://")) a else "http://$a"
        return if (Regex("^https?://[^/:]+$").matches(s)) "$s:8765" else s
    }

    fun verbindung(url: String, code: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            setRequestProperty("X-Code", code.trim()); connectTimeout = 8000; readTimeout = 120000
        }

    fun start(ctx: Context, fehlendeErzwingen: Boolean = false) {
        if (laeuft || Sync.laeuft) return
        laeuft = true
        Thread { run(ctx.applicationContext, fehlendeErzwingen) }.start()
    }

    private fun run(ctx: Context, erzwingen: Boolean) {
        val prefs = Prefs(ctx)
        val store = Store.get(ctx)
        fertig = 0; gesamt = 0
        try {
            val base = basis(prefs.pc)
            if (!erzwingen) {
                text = "Lade Sortierung vom PC …"
                val c = verbindung("$base/api/export", prefs.code)
                val rc = c.responseCode
                if (rc == 403) { text = "Falscher Code. Bitte den Code aus dem schwarzen Fenster am PC eingeben."; return }
                if (rc != 200) { text = "PC antwortet nicht richtig (Fehler $rc). Läuft die neueste Version des PC-Programms?"; return }
                val json = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                c.disconnect()

                text = "Suche die Bilder auf dem Handy …"
                val index = HashMap<String, File>()
                for (q in prefs.quellen) {
                    File(q).walkTopDown().forEach { f ->
                        if (f.isFile) {
                            index["${f.name}|${f.length()}"] = f
                            if (index.size % 2000 == 0) text = "Suche die Bilder auf dem Handy … ${index.size} Dateien"
                        }
                    }
                }
                // bereits früher vom PC geladene Bilder
                File(ctx.filesDir, "bilder").listFiles()?.forEach { f ->
                    val name = f.name.substringAfter('_')
                    index.putIfAbsent("$name|${f.length()}", f)
                }
                val (gef, fehl) = store.importieren(
                    json.getJSONArray("personen"), json.getJSONArray("bilder"), json.getJSONArray("zuordnung"), index
                )
                File(ctx.cacheDir, "thumbs").deleteRecursively()

                // Cover laden
                val personen = json.getJSONArray("personen")
                val covers = File(ctx.filesDir, "covers").apply { deleteRecursively(); mkdirs() }
                gesamt = personen.length()
                for (i in 0 until personen.length()) {
                    val p = personen.getJSONObject(i)
                    fertig = i + 1
                    text = "Lade Ordner-Cover $fertig / $gesamt …"
                    if (p.isNull("rep")) continue
                    try {
                        val cc = verbindung("$base/gesicht/${p.getLong("rep")}", prefs.code)
                        if (cc.responseCode == 200) {
                            cc.inputStream.use { ins -> FileOutputStream(File(covers, "${p.getLong("id")}.jpg")).use { ins.copyTo(it) } }
                        }
                        cc.disconnect()
                    } catch (_: Exception) {
                    }
                }
                prefs.coverVersion = prefs.coverVersion + 1
                // Neu übernommen: ab jetzt wird nur noch abgeglichen, was sich danach ändert
                prefs.seitPc = 0.0
                prefs.seitLokal = Store.jetzt()

                if (fehl > 0 && gef < fehl && fehl > 500) {
                    text = "Übernommen: ${personen.length()} Ordner. Auf dem Handy gefunden: $gef Bilder, es fehlen $fehl. " +
                        "Ist der richtige Bilder-Ordner gewählt? Wenn ja: „Fehlende vom PC laden“ tippen."
                    return
                }
            }

            fehlendeLaden(ctx, base, prefs.code) { t, f, g -> text = t; fertig = f; gesamt = g }
            text = "Fertig! ${store.anzahlBilder()} Bilder, davon ${store.anzahlZugeordnet()} in Ordnern, " +
                "${store.anzahlOhne()} nicht zugeordnet."
        } catch (e: Exception) {
            text = "PC nicht erreichbar (${e.javaClass.simpleName}: ${e.message}). Läuft das PC-Programm, gleiches WLAN, Windows-Zugriff erlaubt?"
        } finally {
            laeuft = false
        }
    }

    /** Bilder ohne Pfad: erst auf dem Handy suchen (Name + Größe), sonst vom PC in den App-Speicher laden. */
    fun fehlendeLaden(ctx: Context, base: String, code: String, status: (String, Int, Int) -> Unit) {
        val store = Store.get(ctx)
        val prefs = Prefs(ctx)
        val offen = store.fehlendeMitGroesse()
        if (offen.isEmpty()) return
        val gesucht = offen.associateBy { "${it.second}|${it.third}" }
        status("Suche ${offen.size} neue Bilder auf dem Handy …", 0, 0)
        for (q in prefs.quellen) {
            File(q).walkTopDown().forEach { f ->
                if (f.isFile) gesucht["${f.name}|${f.length()}"]?.let { store.setzePfad(it.first, f.absolutePath, f.lastModified()) }
            }
        }
        // Original vom PC laden (in den privaten App-Speicher, nicht in die Galerie)
        val fehlende = store.fehlende()
        if (fehlende.isEmpty()) return
        val ziel = File(ctx.filesDir, "bilder").apply { mkdirs() }
        for ((i, f) in fehlende.withIndex()) {
            status("Lade fehlende Bilder vom PC ${i + 1} / ${fehlende.size} …", i + 1, fehlende.size)
            try {
                val cc = verbindung("$base/api/original/${f.first}", code)
                if (cc.responseCode == 200) {
                    val datei = File(ziel, "${f.first}_${f.second.replace('/', '_')}")
                    val tmp = File(ziel, datei.name + ".teil")
                    cc.inputStream.use { ins -> FileOutputStream(tmp).use { ins.copyTo(it) } }
                    tmp.renameTo(datei)
                    store.setzePfad(f.first, datei.absolutePath, datei.lastModified())
                }
                cc.disconnect()
            } catch (_: Exception) {
            }
        }
    }
}
