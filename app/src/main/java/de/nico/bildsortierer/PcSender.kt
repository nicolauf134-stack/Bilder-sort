package de.nico.bildsortierer

import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Schickt Bilder, die der PC noch nicht hat, über das WLAN an das PC-Programm.
 * Die Originale auf dem Handy werden dabei nur GELESEN.
 */
class PcSender(
    private val db: Db,
    adresse: String,
    private val code: String,
    private val stop: () -> Boolean,
    private val progress: (Int, Int, String) -> Unit
) {
    private val base: String = adresse.trim().trimEnd('/').let {
        val mitSchema = if (it.startsWith("http://") || it.startsWith("https://")) it else "http://$it"
        // Port ergänzen, falls nur die IP eingegeben wurde
        if (Regex("^https?://[^/:]+$").matches(mitSchema)) "$mitSchema:8765" else mitSchema
    }

    private fun verbindung(pfad: String, methode: String): HttpURLConnection {
        val c = URL(base + pfad).openConnection() as HttpURLConnection
        c.requestMethod = methode
        c.setRequestProperty("X-Code", code.trim())
        c.connectTimeout = 8000
        c.readTimeout = 120000
        return c
    }

    fun run(): String {
        // 1) Welche Bilder hat der PC schon?
        val bekannt = HashSet<String>()
        try {
            val c = verbindung("/api/sync/bekannt", "GET")
            val rc = c.responseCode
            if (rc == 403) return "Der Code ist falsch. Bitte den Code aus dem schwarzen Fenster am PC eintragen."
            if (rc != 200) return "Der PC antwortet nicht richtig (Fehler $rc)."
            val txt = c.inputStream.bufferedReader().use { it.readText() }
            c.disconnect()
            val arr = JSONObject(txt).getJSONArray("bekannt")
            for (i in 0 until arr.length()) bekannt += arr.getString(i)
        } catch (e: Exception) {
            return "PC nicht erreichbar unter $base.\n" +
                "• Läuft am PC das Programm (schwarzes Fenster offen)?\n" +
                "• Sind Handy und PC im selben WLAN?\n" +
                "• Hat Windows den Netzwerkzugriff erlaubt?\n(${e.javaClass.simpleName}: ${e.message})"
        }

        // 2) Fehlende Bilder bestimmen (gleicher Name + gleiche Größe = schon vorhanden)
        val fehlend = ArrayList<Db.Img>()
        db.forEachImage { img -> if ("${img.name}|${img.size}" !in bekannt) fehlend += img }
        if (fehlend.isEmpty()) return "Der PC hat bereits alle ${bekannt.size} Bilder. Nichts zu senden."

        // 3) Senden
        var ok = 0
        var schon = 0
        var fehler = 0
        var bytes = 0L
        val t0 = System.currentTimeMillis()
        val puffer = ByteArray(256 * 1024)
        for ((i, img) in fehlend.withIndex()) {
            if (stop()) break
            val f = File(img.path)
            if (!f.isFile) { fehler++; continue }
            val len = f.length()
            try {
                val name = URLEncoder.encode(img.name, "UTF-8")
                val c = verbindung("/api/sync/upload?name=$name&size=$len", "POST")
                c.doOutput = true
                c.setFixedLengthStreamingMode(len)
                c.setRequestProperty("Content-Type", "application/octet-stream")
                FileInputStream(f).use { ins ->          // Original: nur lesen
                    c.outputStream.use { out ->
                        while (true) {
                            val r = ins.read(puffer)
                            if (r < 0) break
                            out.write(puffer, 0, r)
                        }
                    }
                }
                val rc = c.responseCode
                val antwort = try { c.inputStream.bufferedReader().use { it.readText() } } catch (e: Exception) { "" }
                c.disconnect()
                if (rc == 200) {
                    if (antwort.contains("vorhanden")) schon++ else { ok++; bytes += len }
                } else fehler++
            } catch (e: Exception) {
                fehler++
                if (fehler >= 20 && ok == 0) return "Senden klappt nicht (${e.message}). Ist der PC noch erreichbar?"
            }
            if (i % 3 == 0 || i == fehlend.size - 1) {
                val secs = (System.currentTimeMillis() - t0) / 1000.0
                val mbs = if (secs > 0) bytes / 1e6 / secs else 0.0
                val rate = if (secs > 0) (i + 1) / secs else 0.0
                val rest = if (rate > 0) ((fehlend.size - i - 1) / rate / 60).toInt() else 0
                progress(i + 1, fehlend.size, "$ok gesendet · %.1f MB/s · ca. $rest min übrig".format(mbs))
            }
        }

        // 4) PC Bescheid geben → er analysiert und sortiert die neuen Bilder ein
        if (!stop() && ok > 0) {
            try {
                val c = verbindung("/api/sync/fertig", "POST")
                c.doOutput = true
                c.outputStream.use { }
                c.responseCode
                c.disconnect()
            } catch (_: Exception) {
            }
        }
        val sb = StringBuilder()
        sb.append(if (stop()) "Angehalten. " else "Fertig! ")
        sb.append("$ok Bilder an den PC gesendet")
        if (schon > 0) sb.append(", $schon waren schon da")
        if (fehler > 0) sb.append(", $fehler fehlgeschlagen (nochmal senden versucht es erneut)")
        sb.append(".")
        if (ok > 0 && !stop()) sb.append("\nDer PC analysiert sie jetzt und ordnet sie deinen Personen zu – das siehst du in der PC-Ansicht.")
        return sb.toString()
    }
}
