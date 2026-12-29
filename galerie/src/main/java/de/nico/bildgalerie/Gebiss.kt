package de.nico.bildgalerie

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import androidx.exifinterface.media.ExifInterface
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Gebiss ausschneiden (ab 1.15): findet den Mund auf einem Foto, schneidet ihn höchstens bis zum Lippenrand aus und
 * speichert den Ausschnitt als neues Bild in voller Auflösung. Läuft komplett auf dem Handy; das Original wird nur gelesen.
 *
 * Alle Längen und Lagen, die mit der Oberfläche ausgetauscht werden, sind Anteile der Fotobreite (auch senkrecht) und
 * beziehen sich auf das richtig herum gedrehte Foto. So passt alles unabhängig von der Auflösung zusammen.
 */
object Gebiss {
    /** Ordner in der App, in dem die Ausschnitte landen (wird beim ersten Speichern angelegt) */
    const val ORDNER = "Gebiss-Ausschnitte"

    private const val MODELL_PUNKTE = "gesicht/2d106det.onnx"
    private const val LADEN = 1600               // zum Erkennen reicht eine verkleinerte Fassung
    private const val SICHER = 0.018f            // Streuung, bis zu der die Erkennung im Test immer richtig lag
    private const val GERADE = 2f                // weniger als 2° Neigung: nicht drehen (bleibt schärfer)
    private const val MAX_SPEICHERN = 6000

    private var finder: OrtSession? = null
    private var punkte: OrtSession? = null
    private var suche: MundSuche? = null
    private val speicher = ArrayList<ByteBuffer>()

    private fun bereit(ctx: Context): MundSuche {
        suche?.let { return it }
        try {
            val env = OrtEnvironment.getEnvironment()
            val f = Modelle.sitzung(ctx, env, Modelle.FINDEN, speicher).also { finder = it }
            val p = Modelle.sitzung(ctx, env, MODELL_PUNKTE, speicher).also { punkte = it }
            return MundSuche(env, f, p).also { suche = it }
        } catch (t: Throwable) {
            freigeben()
            throw IllegalStateException("Erkennung ließ sich nicht starten (${t.message ?: t.javaClass.simpleName})")
        }
    }

    /** Modelle wieder aus dem Arbeitsspeicher nehmen (beim Schließen der Ansicht) */
    @Synchronized
    fun freigeben() {
        suche = null
        try { finder?.close() } catch (_: Exception) {}
        try { punkte?.close() } catch (_: Exception) {}
        finder = null
        punkte = null
        speicher.clear()
    }

    // ---------------- Foto ----------------
    /** Foto mit seiner Größe (richtig herum). [teilweise] = es lässt sich ein Stück in voller Auflösung laden. */
    private class Foto(val datei: File, val breite: Int, val hoehe: Int, val drehung: Int, val teilweise: Boolean)

    private fun datei(ctx: Context, id: Long): File {
        val store = Store.get(ctx)
        val gesperrt = store.readableDatabase.rawQuery(
            "SELECT 1 FROM assign a JOIN persons p ON p.id=a.person_id WHERE a.image_id=? AND lower(p.name)='explizit'",
            arrayOf(id.toString())
        ).use { it.moveToFirst() }
        if (gesperrt) throw IllegalArgumentException("Dieses Foto ist gesperrt")
        val f = store.pfad(id)?.let { File(it) }
        if (f == null || !f.isFile) throw IllegalArgumentException("Original nicht gefunden")
        return f
    }

    private fun foto(f: File): Foto {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try { BitmapFactory.decodeFile(f.path, o) } catch (_: Exception) {}
        if (o.outWidth > 0 && o.outHeight > 0 && o.outMimeType in setOf("image/jpeg", "image/png", "image/webp")) {
            val d = try { ExifInterface(f).rotationDegrees } catch (_: Exception) { 0 }
            val quer = d == 90 || d == 270
            return Foto(f, if (quer) o.outHeight else o.outWidth, if (quer) o.outWidth else o.outHeight, d, true)
        }
        // andere Formate (z. B. HEIC): als Ganzes laden
        val b = Bilder.laden(f, 4096) ?: throw IllegalArgumentException("Bild nicht lesbar")
        return Foto(f, b.width, b.height, 0, false).also { b.recycle() }
    }

    // ---------------- Erkennen ----------------
    /** Münder auf dem Foto suchen: {hoehe, breite_px, muender:[{x,y,b,w,aussen,innen,offen,sicher,nah,pixel}]} */
    @Synchronized
    fun erkennen(ctx: Context, id: Long): JSONObject {
        val f = datei(ctx, id)
        val foto = foto(f)
        var bmp = Bilder.laden(f, LADEN) ?: throw IllegalArgumentException("Bild nicht lesbar")
        val m = max(bmp.width, bmp.height)
        if (m > LADEN) {
            val s = LADEN.toFloat() / m
            val k = Bitmap.createScaledBitmap(bmp, max(1, (bmp.width * s).toInt()), max(1, (bmp.height * s).toInt()), true)
            if (k !== bmp) bmp.recycle()
            bmp = k
        }
        val w = bmp.width.toFloat()
        val liste = try { bereit(ctx).finden(bmp) } finally { bmp.recycle() }
        val arr = JSONArray()
        for (mund in liste) {
            fun rel(p: FloatArray) = JSONArray().apply { for (v in p) put((v / w).toDouble()) }
            val grad = mund.winkel * 180f / PI.toFloat()
            arr.put(JSONObject()
                .put("w", if (abs(grad) < GERADE) 0.0 else mund.winkel.toDouble())
                .put("b", (mund.breite / w).toDouble())
                .put("aussen", rel(mund.aussen)).put("innen", rel(mund.innen))
                .put("offen", mund.offen.toDouble())
                .put("sicher", !mund.nah && mund.streuung < SICHER).put("nah", mund.nah)
                .put("pixel", (mund.breite / w * foto.breite).roundToInt()))
        }
        return JSONObject().put("hoehe", foto.hoehe.toDouble() / foto.breite).put("breite_px", foto.breite).put("muender", arr)
    }

    // ---------------- Ausschneiden ----------------
    /**
     * Gedrehtes Rechteck aus dem Original holen: Mitte ([x],[y]), Neigung [w], Größe [b]×[h] (Anteile der Fotobreite).
     * Es wird nur das nötige Stück des Originals geladen, in voller Auflösung, höchstens [maxSeite] Pixel groß.
     * [form] = Umriss innerhalb des Ausschnitts (0…1, x0,y0,x1,y1 …); außerhalb bleibt es durchsichtig.
     */
    private fun ausschnitt(q: Foto, x: Double, y: Double, w: Double, b: Double, h: Double, maxSeite: Int, form: FloatArray?): Bitmap {
        val breite = q.breite.toDouble()
        val bp = b * breite
        val hp = h * breite
        if (!(bp >= 2 && hp >= 2) || bp > 60000 || hp > 60000 || listOf(x, y, w).any { it.isNaN() || abs(it) > 100 })
            throw IllegalArgumentException("Ausschnitt ist zu klein")
        val s = min(1.0, maxSeite / max(bp, hp))
        val ow = max(1, (bp * s).roundToInt())
        val oh = max(1, (hp * s).roundToInt())
        val mx = x * breite
        val my = y * breite

        val stueck: Bitmap
        val zuFoto = Matrix()     // Pixel des geladenen Stücks → Pixel des richtig herum gedrehten Fotos
        if (q.teilweise) {
            val quer = q.drehung == 90 || q.drehung == 270
            val rb = if (quer) q.hoehe else q.breite
            val rh = if (quer) q.breite else q.hoehe
            val drehen = Matrix().apply {
                postRotate(q.drehung.toFloat())
                when (q.drehung) {
                    90 -> postTranslate(rh.toFloat(), 0f)
                    180 -> postTranslate(rb.toFloat(), rh.toFloat())
                    270 -> postTranslate(0f, rb.toFloat())
                }
            }
            // Ecken des Ausschnitts → Lage in der Datei
            val c = cos(w); val n = sin(w)
            val ecken = FloatArray(8)
            for (i in 0 until 4) {
                val u = (if (i == 0 || i == 3) -.5 else .5) * bp
                val v = (if (i < 2) -.5 else .5) * hp
                ecken[2 * i] = (mx + c * u - n * v).toFloat()
                ecken[2 * i + 1] = (my + n * u + c * v).toFloat()
            }
            Matrix().also { drehen.invert(it) }.mapPoints(ecken)
            var probe = 1
            while (probe * 2 * s <= 1.0) probe *= 2
            val rand = 2 * probe
            val r = Rect(
                (floor(min(min(ecken[0], ecken[2]), min(ecken[4], ecken[6]))).toInt() - rand).coerceAtLeast(0),
                (floor(min(min(ecken[1], ecken[3]), min(ecken[5], ecken[7]))).toInt() - rand).coerceAtLeast(0),
                (ceil(max(max(ecken[0], ecken[2]), max(ecken[4], ecken[6]))).toInt() + rand).coerceAtMost(rb),
                (ceil(max(max(ecken[1], ecken[3]), max(ecken[5], ecken[7]))).toInt() + rand).coerceAtMost(rh)
            )
            if (r.width() < 1 || r.height() < 1) throw IllegalArgumentException("Ausschnitt liegt außerhalb des Fotos")
            val teil = stueckLaden(q.datei, r, probe)
            if (teil != null) {
                stueck = teil
                zuFoto.postScale(r.width().toFloat() / teil.width, r.height().toFloat() / teil.height)
                zuFoto.postTranslate(r.left.toFloat(), r.top.toFloat())
                zuFoto.postConcat(drehen)
            } else {
                stueck = ganzesFoto(q, zuFoto)
            }
        } else {
            stueck = ganzesFoto(q, zuFoto)
        }

        val aus = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888)
        val cv = Canvas(aus)
        zuFoto.postTranslate(-mx.toFloat(), -my.toFloat())
        zuFoto.postRotate((-w * 180 / PI).toFloat())
        zuFoto.postScale((ow / bp).toFloat(), (oh / hp).toFloat())
        zuFoto.postTranslate(ow / 2f, oh / 2f)
        if (form == null) cv.drawColor(Color.BLACK)
        cv.drawBitmap(stueck, zuFoto, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        stueck.recycle()
        if (form == null) return aus

        // Entlang des Umrisses freistellen: Umriss weich füllen, dann nur dort das Foto zeichnen
        val frei = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888)
        val pfad = Path()
        for (i in 0 until form.size / 2) {
            val px = form[2 * i] * ow
            val py = form[2 * i + 1] * oh
            if (i == 0) pfad.moveTo(px, py) else pfad.lineTo(px, py)
        }
        pfad.close()
        val fc = Canvas(frei)
        fc.drawPath(pfad, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK })
        fc.drawBitmap(aus, 0f, 0f, Paint().apply {
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN)
        })
        aus.recycle()
        return frei
    }

    private fun stueckLaden(f: File, r: Rect, probe: Int): Bitmap? = try {
        @Suppress("DEPRECATION")
        val dec = BitmapRegionDecoder.newInstance(f.path, false)
        try {
            dec?.decodeRegion(r, BitmapFactory.Options().apply { inSampleSize = probe })
        } finally {
            dec?.recycle()
        }
    } catch (_: Exception) {
        null
    }

    private fun ganzesFoto(q: Foto, zuFoto: Matrix): Bitmap {
        val g = Bilder.laden(q.datei, 4096) ?: throw IllegalArgumentException("Bild nicht lesbar")
        zuFoto.reset()
        zuFoto.postScale(q.breite.toFloat() / g.width, q.hoehe.toFloat() / g.height)
        return g
    }

    /** Ansicht für die Oberfläche (JPEG) */
    fun ansicht(ctx: Context, id: Long, x: Double, y: Double, w: Double, b: Double, h: Double, maxSeite: Int): ByteArray {
        val bmp = ausschnitt(foto(datei(ctx, id)), x, y, w, b, h, maxSeite.coerceIn(40, 1600), null)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 88, out)
        bmp.recycle()
        return out.toByteArray()
    }

    // ---------------- Speichern ----------------
    /**
     * Ausschnitt als neues Bild speichern (im versteckten Bilder-Ordner, wie neue Fotos) und in einen Ordner legen:
     * „nach“ = Nummer eines Ordners, „name“ = neuer Ordner, sonst „Gebiss-Ausschnitte“.
     */
    fun speichern(ctx: Context, d: JSONObject): JSONObject {
        val f = datei(ctx, d.getLong("id"))
        val form = d.optJSONArray("form")?.let { a -> FloatArray(a.length()) { a.getDouble(it).toFloat() } }?.takeIf { it.size >= 6 }
        val bmp = ausschnitt(foto(f), d.getDouble("x"), d.getDouble("y"), d.getDouble("w"), d.getDouble("b"), d.getDouble("h"),
            MAX_SPEICHERN, form)
        val breite = bmp.width
        val hoehe = bmp.height
        val ziel = Neu.zielOrdner(ctx)
        val endung = if (form != null) "png" else "jpg"
        val stamm = f.nameWithoutExtension.take(100) + "_gebiss"
        val datei: File
        synchronized(this) {
            var neu = File(ziel, "$stamm.$endung")
            var k = 2
            while (neu.exists()) { neu = File(ziel, "${stamm}_$k.$endung"); k++ }
            // Erst vollständig unter vorläufigem Namen schreiben – so bleibt nie ein halbes Bild liegen
            val tmp = File(ziel, neu.name + ".teil")
            val ok = try {
                tmp.outputStream().use {
                    bmp.compress(if (form != null) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 95, it)
                } && tmp.renameTo(neu)
            } catch (_: Exception) {
                false
            } finally {
                bmp.recycle()
            }
            if (!ok) {
                tmp.delete()
                throw IllegalStateException("Speichern nicht möglich (Speicherzugriff erlaubt? Genug Platz frei?)")
            }
            datei = neu
        }
        val store = Store.get(ctx)
        val bild = store.neuEinfuegen(datei.name, datei.length(), datei.absolutePath, datei.lastModified())
        val name = d.optString("name").trim()
        val ordner: Long = when {
            d.optLong("nach") > 0 -> d.getLong("nach")
            name.isNotEmpty() -> store.neuePerson(name.take(80)).first
            else -> store.readableDatabase.rawQuery("SELECT id FROM persons WHERE name=?", arrayOf(ORDNER))
                .use { if (it.moveToFirst()) it.getLong(0) else null } ?: store.neuePerson(ORDNER).first
        }
        store.hinzufuegen(ordner, listOf(bild))
        if (Prefs(ctx).pc.isNotBlank()) Neu.start(ctx)   // wie jedes neue Bild mit dem eigenen PC abgleichen
        return JSONObject().put("ok", true).put("ordner", ordner).put("breite", breite).put("hoehe", hoehe)
    }
}
