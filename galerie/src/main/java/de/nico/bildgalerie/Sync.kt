package de.nico.bildgalerie

import android.content.Context
import org.json.JSONObject
import java.util.zip.GZIPInputStream

/**
 * Abgleich mit dem PC-Programm in beide Richtungen:
 * Änderungen vom Handy gehen an den PC, Änderungen vom PC kommen aufs Handy.
 * Bei Widersprüchen gewinnt die neuere Änderung. Dazu kommen die Vorschläge des PCs
 * ("dieses Bild passt vermutlich zu Ordner X").
 * Der PC erfährt außerdem, welche Bilder am Handy im Papierkorb liegen (er schlägt sie dann nicht mehr vor,
 * löscht aber nichts). Neue Fotos aus der Galerie (Bereich „Neu“) werden vorher an den PC übertragen.
 */
object Sync {
    @Volatile var laeuft = false
    @Volatile var text = ""
    @Volatile var fertig = 0
    @Volatile var gesamt = 0
    @Volatile var zuletztOk = false

    fun start(ctx: Context, restGruppieren: Boolean = false, still: Boolean = false, kategorien: Boolean = false,
              merkmale: Boolean = false, explizit: Boolean = false) {
        if (laeuft || Importer.laeuft) return
        if (Prefs(ctx).pc.isBlank()) { if (!still) text = "Erst unter „Vom PC übernehmen“ Adresse und Code eintragen."; return }
        laeuft = true
        Thread { run(ctx.applicationContext, restGruppieren, kategorien, merkmale, explizit) }.start()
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

    /** Fortschritt der Merkmal-Berechnung am PC abfragen (für die Anzeige unter Einrichten). */
    fun pcMerkmaleStatus(ctx: Context): JSONObject {
        val prefs = Prefs(ctx)
        if (prefs.pc.isBlank()) return JSONObject().put("text", "PC-Adresse fehlt").put("laeuft", false)
        return try {
            val c = Importer.verbindung("${Importer.basis(prefs.pc)}/api/merkmale/status", prefs.code)
            c.connectTimeout = 4000; c.readTimeout = 8000
            val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            c.disconnect(); j
        } catch (e: Exception) {
            JSONObject().put("text", "PC nicht erreichbar").put("laeuft", false)
        }
    }

    /** KI-Freitextsuche am PC (englische Beschreibung). */
    fun pcTextsuche(ctx: Context, text: String): org.json.JSONArray {
        val prefs = Prefs(ctx)
        val c = Importer.verbindung("${Importer.basis(prefs.pc)}/api/textsuche?q=" + java.net.URLEncoder.encode(text, "UTF-8"), prefs.code)
        val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        c.disconnect()
        return j.getJSONArray("bilder")
    }

    private fun merkmaleLaden(ctx: Context, base: String, code: String): Int {
        text = "Lade Merkmale und ähnliche Bilder vom PC …"
        val c = Importer.verbindung("$base/api/merkmale/paket", code)
        if (c.responseCode != 200) { c.disconnect(); return -1 }
        var version = 0L
        var begr: List<String> = emptyList()
        val n = GZIPInputStream(c.inputStream).bufferedReader(Charsets.UTF_8).use { r ->
            val kopf = JSONObject(r.readLine())
            version = kopf.getLong("version")
            val b = kopf.getJSONArray("begriffe")
            begr = (0 until b.length()).map { b.getString(it) }
            Store.get(ctx).merkmaleSpeichern(r.lineSequence())
        }
        c.disconnect()
        val prefs = Prefs(ctx)
        prefs.begriffe = begr
        prefs.merkmaleVersion = version
        return n
    }

    private fun run(ctx: Context, restGruppieren: Boolean, kategorien: Boolean, merkmale: Boolean, explizit: Boolean) {
        val prefs = Prefs(ctx)
        val store = Store.get(ctx)
        fertig = 0; gesamt = 0; zuletztOk = false
        try {
            val base = Importer.basis(prefs.pc)
            var zusatz = ""
            if (restGruppieren) {
                text = "PC gruppiert übrige ähnliche Gesichter … (kann etwas dauern)"
                val (rc, t) = post("$base/api/rest_gruppieren", prefs.code, "{}")
                if (rc == 403) { text = "Falscher Code."; return }
                if (rc != 200) { text = "PC antwortet nicht richtig (Fehler $rc). Läuft die neueste Version des PC-Programms?"; return }
                val j = JSONObject(t)
                zusatz = " ${j.optInt("ordner")} neue Ordner (Neu_…) mit ${j.optInt("bilder")} Bildern."
            }
            if (kategorien || explizit) {
                text = if (explizit) "PC trennt explizite Bilder (nur nicht zugeordnete) …" else "PC sucht Kategorien (Zahnspange, Rauchen) …"
                val (rc, t) = post("$base/api/kategorien", prefs.code, if (explizit) "{\"nur\":[\"Explizit\"]}" else "{}")
                if (rc == 403) { text = "Falscher Code."; return }
                if (rc != 200) { text = "PC antwortet nicht richtig (Fehler $rc). Läuft die neueste Version des PC-Programms?"; return }
                var st = JSONObject(t)
                if (!st.optBoolean("gestartet", true) && !st.optBoolean("laeuft")) { text = "PC: " + st.optString("text"); return }
                val ende = System.currentTimeMillis() + 3 * 60 * 60 * 1000L
                while (System.currentTimeMillis() < ende) {
                    Thread.sleep(2000)
                    val c = Importer.verbindung("$base/api/kategorien/status", prefs.code)
                    st = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                    c.disconnect()
                    fertig = st.optInt("fertig"); gesamt = st.optInt("gesamt")
                    text = "PC: " + st.optString("text")
                    if (!st.optBoolean("laeuft")) break
                }
                zusatz += " " + st.optString("text")
            }
            if (merkmale) {
                val (rc, _) = post("$base/api/merkmale", prefs.code, "{}")
                if (rc == 403) { text = "Falscher Code."; return }
                if (rc != 200) { text = "PC antwortet nicht richtig (Fehler $rc). Läuft die neueste Version des PC-Programms?"; return }
                zusatz += " PC berechnet jetzt die Merkmale im Hintergrund (einmalig mehrere Stunden) – Fortschritt unter Einrichten."
            }
            // Neue Fotos aus der Galerie zuerst an den PC, damit sie dessen Nummern tragen
            try { Neu.uebertragen(ctx, base, prefs.code) { text = it } } catch (_: Exception) {}
            text = "Gleiche mit dem PC ab …"
            Papierkorb.aufraeumen(ctx)
            val tReq = Store.jetzt()
            val raus = store.syncAusgang(prefs.seitLokal)
                .put("seit", prefs.seitPc).put("max_bild", store.maxBild())
                .put("papierkorb", store.papierkorbIds())
            Neu.lokaleWeg(raus)
            val gesendet = raus.getJSONArray("personen").length() + raus.getJSONArray("zuord").length()
            val (rc, t) = post("$base/api/sync2", prefs.code, raus.toString())
            if (rc == 403) { text = "Falscher Code. Bitte den Code aus dem schwarzen Fenster am PC eingeben."; return }
            if (rc != 200) { text = "PC antwortet nicht richtig (Fehler $rc). Läuft die neueste Version des PC-Programms?"; return }
            val antwort = JSONObject(t)
            val empfangen = store.syncAnwenden(antwort)
            prefs.seitPc = antwort.getDouble("zeit")
            prefs.seitLokal = tReq - 1.0  // kleine Reserve
            Importer.fehlendeLaden(ctx, base, prefs.code) { s, f, g -> text = s; fertig = f; gesamt = g }
            val mv = antwort.optLong("merkmale_version", 0L)
            if (mv > 0 && mv != prefs.merkmaleVersion) {
                val n = merkmaleLaden(ctx, base, prefs.code)
                if (n >= 0) zusatz += " Merkmale für $n Bilder geladen."
            }
            val vs = antwort.optJSONArray("vorschlaege")?.length() ?: 0
            text = "Synchronisiert ✓  $gesendet Änderungen gesendet, $empfangen übernommen. $vs Vorschläge.$zusatz"
            zuletztOk = true
            if (store.neuZuPruefen().isNotEmpty()) Neu.start(ctx)
        } catch (e: Exception) {
            text = "PC nicht erreichbar (${e.javaClass.simpleName}). Läuft das PC-Programm, gleiches WLAN?"
        } finally {
            laeuft = false
        }
    }
}
