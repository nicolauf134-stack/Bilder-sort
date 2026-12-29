package de.nico.bildgalerie

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Kleiner Server nur innerhalb des Handys (127.0.0.1) für die Oberfläche in der App.
 * Liefert Daten und verkleinerte Bilder; Originale werden nur gelesen
 * (außer beim Löschen: dann wandert die Datei in den Papierkorb der App,
 *  und beim Übernehmen aus der Galerie: dann wird das Original in den versteckten Ordner verlegt).
 */
class Server(private val ctx: Context) : NanoHTTPD("127.0.0.1", 0) {
    private val store = Store.get(ctx)
    private val prefs = Prefs(ctx)
    private val thumbs = File(ctx.cacheDir, "thumbs")
    private val gthumbs = File(ctx.cacheDir, "gthumbs")

    init {
        Thread {
            store.zusatzBereit(); HandySicherung.init(ctx); Papierkorb.aufraeumen(ctx)
            // Gesichtserkennung: neue Fotos nachprüfen, falls eingeschaltet
            try { Gesichter.start(ctx) } catch (_: Throwable) {}
        }.start()
    }

    private fun json(o: Any, status: Response.Status = Response.Status.OK): Response =
        newFixedLengthResponse(status, "application/json; charset=utf-8", o.toString())

    private fun bild(b: ByteArray, cache: Boolean = true): Response =
        newFixedLengthResponse(Response.Status.OK, "image/jpeg", ByteArrayInputStream(b), b.size.toLong()).apply {
            if (cache) addHeader("Cache-Control", "public, max-age=604800")
        }

    /** Zwischenspeicher der umgerechneten Großbilder (höchstens 30, die zuletzt benutzten bleiben) */
    private val bildCache = object : LinkedHashMap<String, ByteArray>(40, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?): Boolean = size > 30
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
                    val html = ctx.assets.open("index.html").use { it.readBytes() }
                    newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", ByteArrayInputStream(html), html.size.toLong())
                }
                uri.startsWith("/thumb/") -> thumb(uri.removePrefix("/thumb/").toLong())
                uri.startsWith("/bild/") -> {
                    val p = store.pfad(uri.removePrefix("/bild/").toLong()) ?: return nichtGefunden()
                    // Zuletzt angesehene Großbilder im Speicher halten: Blättern und erneutes Öffnen gehen sofort.
                    // Schlüssel mit Änderungszeit und Größe – wird die Datei geändert, wird neu umgerechnet.
                    val f = File(p)
                    val key = "$p|${f.lastModified()}|${f.length()}"
                    val fertig = synchronized(bildCache) { bildCache[key] }
                    (fertig ?: Bilder.jpeg(f, 1800, 88)?.also { b -> synchronized(bildCache) { bildCache[key] = b } })
                        ?.let { bild(it, false) } ?: nichtGefunden()
                }
                uri.startsWith("/gthumb/") -> {
                    // Vorschau der normalen Galerie (Bereich „Neu“ → Fotos auswählen)
                    val m = uri.removePrefix("/gthumb/").toLong()
                    val cache = File(gthumbs, "$m.jpg")
                    if (cache.exists()) return bild(cache.readBytes())
                    val p = Neu.pfad(ctx, m) ?: return nichtGefunden()
                    val b = Bilder.jpeg(File(p), 300, 75) ?: return nichtGefunden()
                    gthumbs.mkdirs()
                    cache.writeBytes(b)
                    bild(b)
                }
                uri.startsWith("/pthumb/") -> {
                    // Vorschau im Papierkorb
                    val id = uri.removePrefix("/pthumb/").toLong()
                    val cache = File(thumbs, "$id.jpg")
                    if (cache.exists()) return bild(cache.readBytes())
                    val p = store.papierkorbPfad(id) ?: return nichtGefunden()
                    Bilder.jpeg(File(p), 360, 78)?.let { bild(it) } ?: nichtGefunden()
                }
                uri.startsWith("/pbild/") -> {
                    val p = store.papierkorbPfad(uri.removePrefix("/pbild/").toLong()) ?: return nichtGefunden()
                    Bilder.jpeg(File(p), 1800, 88)?.let { bild(it, false) } ?: nichtGefunden()
                }
                uri.startsWith("/cover/") -> {
                    val pid = uri.removePrefix("/cover/").toLong()
                    val f = File(ctx.filesDir, "covers/$pid.jpg")
                    if (f.exists()) bild(f.readBytes())
                    else store.erstesBild(pid)?.let { thumb(it) } ?: nichtGefunden()
                }
                uri == "/gebiss" -> {
                    // Gebiss ausschneiden: gedrehter Ausschnitt eines Fotos für die Ansicht
                    fun z(n: String) = s.parameters[n]!!.first().toDouble()
                    bild(Gebiss.ansicht(ctx, z("id").toLong(), z("x"), z("y"), z("w"), z("b"), z("h"), z("max").toInt()), false)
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

    /** Unsortiert ohne die Bilder, die gerade im Bereich „Neu“ stehen */
    private fun anzahlOhne(): Long = maxOf(0L, store.anzahlOhne() - store.anzahlNeuOffen())

    /** Ordner-Bild aus einem Foto: quadratischer Ausschnitt (eher oben, wo meist das Gesicht ist) */
    private fun coverSetzen(pid: Long, bildId: Long) {
        val p = store.pfad(bildId) ?: throw IllegalArgumentException("Bild nicht gefunden")
        val bmp = Bilder.laden(File(p), 900) ?: throw IllegalArgumentException("Bild nicht lesbar")
        val s = minOf(bmp.width, bmp.height)
        val quad = Bitmap.createBitmap(bmp, (bmp.width - s) / 2, (bmp.height - s) / 4, s, s)
        val klein = Bitmap.createScaledBitmap(quad, 320, 320, true)
        val d = File(ctx.filesDir, "covers").apply { mkdirs() }
        File(d, "$pid.jpg").outputStream().use { klein.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        if (klein !== quad) klein.recycle()
        if (quad !== bmp) quad.recycle()
        bmp.recycle()
        prefs.coverVersion = prefs.coverVersion + 1
    }

    private fun api(uri: String, params: Map<String, List<String>>, d: JSONObject): Any {
        fun param(n: String) = params[n]?.firstOrNull()
        return when (uri) {
            "/api/status" -> {
                val zv = store.anzahlZaehneVorschlaege()
                JSONObject()
                .put("zugriff", MainActivity.hatZugriff())
                .put("quellen", JSONArray(prefs.quellen))
                .put("pc", prefs.pc).put("code", prefs.code)
                .put("bilder", store.anzahlBilder()).put("fehlend", store.anzahlFehlend())
                .put("zugeordnet", store.anzahlZugeordnet()).put("ohne", anzahlOhne())
                .put("vorschlaege", store.anzahlVorschlaege() + zv).put("zaehne_vorschlaege", zv)
                .put("papierkorb", store.anzahlPapierkorb())
                .put("neu", store.anzahlNeuOffen()).put("favoriten", store.anzahlFavoriten())
                .put("neu_ziel", Neu.zielOrdner(ctx).absolutePath.replace("/storage/emulated/0", "Interner Speicher"))
                .put("begriffe", JSONArray(prefs.begriffe))
                .put("import", JSONObject().put("laeuft", Importer.laeuft).put("text", Importer.text)
                    .put("fertig", Importer.fertig).put("gesamt", Importer.gesamt))
                .put("sync", JSONObject().put("laeuft", Sync.laeuft).put("text", Sync.text)
                    .put("fertig", Sync.fertig).put("gesamt", Sync.gesamt).put("ok", Sync.zuletztOk))
                .put("handy", JSONObject().put("laeuft", HandySicherung.laeuft).put("text", HandySicherung.text)
                    .put("zuletzt", HandySicherung.zuletzt(ctx)).put("erlaubt", HandySicherung.erlaubt(ctx)))
                .put("merkmale", JSONObject().put("version", prefs.merkmaleVersion).put("anzahl", store.anzahlMerkmale()))
                .put("schaerfe", JSONObject().put("laeuft", Schaerfe.laeuft).put("fertig", Schaerfe.fertig)
                    .put("gesamt", Schaerfe.gesamt).put("fehlt", store.anzahlOhneSchaerfe()))
            }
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
                // Danach die Handy-Einstellungen am PC sichern (höchstens alle 10 Minuten)
                HandySicherung.nachSync(ctx)
                JSONObject().put("ok", true)
            }
            "/api/handy_sicherung" -> HandySicherung.infoVomPc(ctx)
            "/api/handy_sichern" -> { HandySicherung.jetztStart(ctx); JSONObject().put("ok", true) }
            "/api/handy_wiederherstellen" -> {
                HandySicherung.wiederherstellenStart(ctx, d.optString("datei", "")); JSONObject().put("ok", true)
            }
            "/api/stories" -> JSONObject().put("stories", Stories.liste(store))
            "/api/info" -> {
                val id = param("id")!!.toLong()
                val det = store.details(id)
                val p = det.optString("pfad")
                if (p.isNotEmpty()) {
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    try { BitmapFactory.decodeFile(p, o) } catch (_: Exception) {}
                    if (o.outWidth > 0) det.put("breite", o.outWidth).put("hoehe", o.outHeight)
                }
                store.info(id, prefs.begriffe).put("schaerfe", store.schaerfeVon(id) ?: JSONObject.NULL)
                    .put("details", det).put("favorit", store.istFavorit(id))
                    .put("vorschlag", store.vorschlagVon(id) ?: JSONObject.NULL)
            }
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
                .put("ohne", anzahlOhne()).put("cv", prefs.coverVersion)
            "/api/person" -> JSONObject().put("bilder", store.bilderVon(param("id")!!.toLong()))
            "/api/ohne" -> {
                Gesichter.vorschlaegeBeiBedarf(ctx)
                val neu = store.neuOffenIds()
                val alle = store.ohne()
                val arr = JSONArray()
                for (i in 0 until alle.length()) { val o = alle.getJSONObject(i); if (o.getLong("id") !in neu) arr.put(o) }
                // Swipen: Bilder, die nur im Ordner „Zähne Nahaufnahme“ liegen, kommen mit dazu
                JSONObject().put("bilder", if (param("swipe") == "1") swipeMischen(arr, store.nurZaehne()) else arr)
            }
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
            "/api/cover" -> { coverSetzen(d.getLong("person"), d.getLong("bild")); JSONObject().put("ok", true) }
            "/api/favorit" -> {
                if (d.has("bild") || d.has("bilder")) {
                    val l = if (d.has("bilder")) ids(d) else listOf(d.getLong("bild"))
                    store.favoritSetzen(l, d.optBoolean("an", true))
                    JSONObject().put("ok", true)
                } else JSONObject().put("an", store.istFavorit(param("id")!!.toLong()))
            }
            "/api/favoriten" -> JSONObject().put("bilder", store.favoriten())
            "/api/galerie" -> JSONObject().put("bilder", Neu.galerie(ctx))
            "/api/neu_uebernehmen" -> {
                val (ok, f, sichtbar) = Neu.uebernehmen(ctx, ids(d, "medien"))
                if (ok > 0) { Neu.start(ctx); Schaerfe.start(ctx); Gesichter.start(ctx) }
                JSONObject().put("ok", true).put("anzahl", ok).put("fehler_anzahl", f).put("sichtbar", sichtbar)
            }
            "/api/neu" -> {
                Gesichter.vorschlaegeBeiBedarf(ctx)
                if (!Neu.laeuft && prefs.pc.isNotBlank() &&
                    (store.neuNichtHochgeladen().isNotEmpty() || store.neuZuPruefen().isNotEmpty())) Neu.start(ctx)
                JSONObject().put("bilder", store.neuListe()).put("laeuft", Neu.laeuft).put("text", Neu.text)
            }
            "/api/neu_unsortiert" -> { store.neuEntfernen(ids(d)); JSONObject().put("ok", true) }
            "/api/neu_pruefen" -> { store.neuNochmalPruefen(); Neu.start(ctx); JSONObject().put("ok", true) }
            "/api/loeschen" -> {
                val (n, f) = Papierkorb.wegwerfen(ctx, ids(d))
                JSONObject().put("ok", true).put("anzahl", n).put("fehler_anzahl", f)
            }
            "/api/wiederherstellen" -> JSONObject().put("ok", true).put("anzahl", Papierkorb.wiederherstellen(ctx, ids(d)))
            "/api/endgueltig" -> JSONObject().put("ok", true).put("anzahl", Papierkorb.endgueltig(ctx, ids(d)))
            "/api/papierkorb" -> {
                Papierkorb.aufraeumen(ctx)
                JSONObject().put("bilder", store.papierkorbListe(Papierkorb.TAGE)).put("tage", Papierkorb.TAGE)
            }
            "/api/schaerfe" -> { Schaerfe.start(ctx); JSONObject().put("ok", true) }
            // Gesichtserkennung auf dem Handy
            "/api/gesichter" -> Gesichter.status(ctx)
            "/api/gesichter_start" -> { Gesichter.einschalten(ctx); JSONObject().put("ok", true) }
            "/api/gesichter_pause" -> { Gesichter.pause(ctx); JSONObject().put("ok", true) }
            "/api/gesichter_neu_rechnen" -> { Gesichter.neuRechnenStart(ctx); JSONObject().put("ok", true) }
            // Gebiss ausschneiden
            "/api/gebiss" -> Gebiss.erkennen(ctx, param("id")!!.toLong())
            "/api/gebiss_speichern" -> Gebiss.speichern(ctx, d)
            "/api/gebiss_zu" -> { Gebiss.freigeben(); JSONObject().put("ok", true) }
            "/api/export" -> Export.status(ctx)
            "/api/export_start" -> { Export.start(ctx, d.optBoolean("unsortiert", true)); JSONObject().put("ok", true) }
            "/api/export_stopp" -> { Export.stoppen(); JSONObject().put("ok", true) }
            "/api/export_unsortiert" -> { Export.unsortiertSetzen(ctx, d.optBoolean("an", true)); JSONObject().put("ok", true) }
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
