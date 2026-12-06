package de.nico.bildgalerie

import android.content.Context
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Kleiner Server nur innerhalb des Handys (127.0.0.1) für die Oberfläche in der App.
 * Liefert Daten und verkleinerte Bilder; Originale werden nur gelesen.
 */
class Server(private val ctx: Context) : NanoHTTPD("127.0.0.1", 0) {
    private val store = Store.get(ctx)
    private val prefs = Prefs(ctx)
    private val thumbs = File(ctx.cacheDir, "thumbs")

    private fun json(o: Any, status: Response.Status = Response.Status.OK): Response =
        newFixedLengthResponse(status, "application/json; charset=utf-8", o.toString())

    private fun bild(b: ByteArray, cache: Boolean = true): Response =
        newFixedLengthResponse(Response.Status.OK, "image/jpeg", ByteArrayInputStream(b), b.size.toLong()).apply {
            if (cache) addHeader("Cache-Control", "public, max-age=604800")
        }

    private fun nichtGefunden() = newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "")

    private fun ids(o: JSONObject, key: String = "bilder"): List<Long> {
        val a = o.optJSONArray(key) ?: JSONArray()
        return (0 until a.length()).map { a.getLong(it) }
    }

    override fun serve(s: IHTTPSession): Response {
        val uri = s.uri
        return try {
            when {
                uri == "/" || uri == "/index.html" -> {
                    // Die Oberfläche bleibt unverändert; der Zusatz (Ordner löschen) wird nur angehängt.
                    val zusatz = ctx.assets.open("ordner_loeschen.js").use { it.readBytes() }.toString(Charsets.UTF_8)
                    val html = ctx.assets.open("index.html").use { it.readBytes() }.toString(Charsets.UTF_8)
                        .replace("</body></html>", "<script>\n$zusatz</script></body></html>")
                        .toByteArray(Charsets.UTF_8)
                    newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", ByteArrayInputStream(html), html.size.toLong())
                }
                uri.startsWith("/thumb/") -> thumb(uri.removePrefix("/thumb/").toLong())
                uri.startsWith("/bild/") -> {
                    val p = store.pfad(uri.removePrefix("/bild/").toLong()) ?: return nichtGefunden()
                    Bilder.jpeg(File(p), 1800, 88)?.let { bild(it, false) } ?: nichtGefunden()
                }
                uri.startsWith("/cover/") -> {
                    val pid = uri.removePrefix("/cover/").toLong()
                    val f = File(ctx.filesDir, "covers/$pid.jpg")
                    if (f.exists()) bild(f.readBytes())
                    else store.erstesBild(pid)?.let { thumb(it) } ?: nichtGefunden()
                }
                uri.startsWith("/api/") -> {
                    val body = if (s.method == Method.POST) {
                        val m = HashMap<String, String>()
                        s.parseBody(m)
                        JSONObject(m["postData"] ?: "{}")
                    } else JSONObject()
                    json(api(uri, s.parameters, body))
                }
                else -> nichtGefunden()
            }
        } catch (e: Exception) {
            json(JSONObject().put("fehler", e.message ?: e.javaClass.simpleName))
        }
    }

    private fun thumb(id: Long): Response {
        val cache = File(thumbs, "$id.jpg")
        if (!cache.exists()) {
            val p = store.pfad(id) ?: return nichtGefunden()
            val b = Bilder.jpeg(File(p), 360, 78) ?: return nichtGefunden()
            thumbs.mkdirs()
            cache.writeBytes(b)
            return bild(b)
        }
        return bild(cache.readBytes())
    }

    private fun api(uri: String, params: Map<String, List<String>>, d: JSONObject): Any {
        fun param(n: String) = params[n]?.firstOrNull()
        return when (uri) {
            "/api/status" -> JSONObject()
                .put("zugriff", MainActivity.hatZugriff())
                .put("quellen", JSONArray(prefs.quellen))
                .put("pc", prefs.pc).put("code", prefs.code)
                .put("bilder", store.anzahlBilder()).put("fehlend", store.anzahlFehlend())
                .put("zugeordnet", store.anzahlZugeordnet()).put("ohne", store.anzahlOhne())
                .put("import", JSONObject().put("laeuft", Importer.laeuft).put("text", Importer.text)
                    .put("fertig", Importer.fertig).put("gesamt", Importer.gesamt))
                .put("sync", JSONObject().put("laeuft", Sync.laeuft).put("text", Sync.text)
                    .put("fertig", Sync.fertig).put("gesamt", Sync.gesamt).put("ok", Sync.zuletztOk))
                .put("merkmale", JSONObject().put("version", prefs.merkmaleVersion).put("anzahl", store.anzahlMerkmale()))
            "/api/entsperren" -> JSONObject().put("ok", d.optString("pin") == prefs.pin)
            "/api/pin" -> {
                if (d.optString("alt") != prefs.pin) throw IllegalArgumentException("Alte Geheimzahl stimmt nicht")
                val neu = d.optString("neu").trim()
                if (!Regex("^[0-9]{4,10}$").matches(neu)) throw IllegalArgumentException("Neue Geheimzahl: 4 bis 10 Ziffern")
                prefs.pin = neu
                JSONObject().put("ok", true)
            }
            "/api/einstellungen" -> {
                if (d.has("pc")) prefs.pc = d.getString("pc").trim()
                if (d.has("code")) prefs.code = d.getString("code").trim()
                JSONObject().put("ok", true)
            }
            "/api/quelle_entfernen" -> {
                prefs.quellen = prefs.quellen.filter { it != d.getString("pfad") }
                JSONObject().put("ok", true)
            }
            "/api/sync" -> {
                Sync.start(ctx, d.optBoolean("rest", false), d.optBoolean("still", false), d.optBoolean("kategorien", false),
                    d.optBoolean("merkmale", false), d.optBoolean("explizit", false))
                JSONObject().put("ok", true)
            }
            "/api/info" -> store.info(param("id")!!.toLong(), prefs.begriffe)
            "/api/aehnlich" -> JSONObject().put("bilder", store.aehnlich(param("id")!!.toLong(), param("art") ?: "g"))
            "/api/suche" -> store.suche(param("q") ?: "", prefs.begriffe).put("alle", JSONArray(prefs.begriffe))
            "/api/textsuche" -> JSONObject().put("bilder", store.mitOrdner(Sync.pcTextsuche(ctx, param("q") ?: "")))
            "/api/pc_merkmale" -> Sync.pcMerkmaleStatus(ctx)
            "/api/ablehnen" -> { store.ablehnen(d.getLong("bild"), d.getLong("person")); JSONObject().put("ok", true) }
            "/api/ablehnen_zurueck" -> {
                store.ablehnenZurueck(d.getLong("bild"), d.getLong("person"), d.optDouble("sim", 0.5)); JSONObject().put("ok", true)
            }
            "/api/import" -> {
                Importer.start(ctx, d.optBoolean("fehlende", false))
                JSONObject().put("ok", true)
            }
            "/api/personen" -> JSONObject()
                .put("personen", store.personen())
                .put("bilder", store.anzahlBilder()).put("zugeordnet", store.anzahlZugeordnet())
                .put("ohne", store.anzahlOhne()).put("cv", prefs.coverVersion)
            "/api/person" -> JSONObject().put("bilder", store.bilderVon(param("id")!!.toLong()))
            "/api/ohne" -> JSONObject().put("bilder", store.ohne())
            "/api/umbenennen" -> {
                val name = d.getString("name").trim().replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), "_").take(80)
                if (name.isEmpty()) throw IllegalArgumentException("Name fehlt")
                store.umbenennen(d.getLong("id"), name); JSONObject().put("ok", true).put("name", name)
            }
            "/api/zusammen" -> {
                if (d.getLong("von") == d.getLong("nach")) throw IllegalArgumentException("Gleicher Ordner")
                store.zusammen(d.getLong("von"), d.getLong("nach")); JSONObject().put("ok", true)
            }
            "/api/ordner_loeschen" -> {
                // Nur der Ordner wird gelöscht, die Bilder bleiben erhalten
                val pid = d.getLong("id")
                store.ordnerLoeschen(pid)
                File(ctx.filesDir, "covers/$pid.jpg").delete()
                JSONObject().put("ok", true)
            }
            "/api/verschieben" -> { store.verschieben(d.getLong("von"), d.getLong("nach"), ids(d)); JSONObject().put("ok", true) }
            "/api/entfernen" -> { store.entfernen(d.getLong("person"), ids(d)); JSONObject().put("ok", true) }
            "/api/hinzufuegen" -> { store.hinzufuegen(d.getLong("nach"), ids(d)); JSONObject().put("ok", true) }
            "/api/neue_person" -> {
                val (id, name) = store.neuePerson(d.optString("name", ""))
                store.hinzufuegen(id, ids(d))
                JSONObject().put("ok", true).put("id", id).put("name", name)
            }
            "/api/unwichtig" -> {
                val id = store.unwichtigId()
                store.hinzufuegen(id, ids(d))
                JSONObject().put("ok", true).put("id", id)
            }
            else -> JSONObject().put("fehler", "Unbekannt: $uri")
        }
    }
}
