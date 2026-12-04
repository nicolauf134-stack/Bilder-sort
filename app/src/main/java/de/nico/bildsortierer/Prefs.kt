package de.nico.bildsortierer

import android.content.Context
import java.io.File

/** Einstellungen der App. */
class Prefs(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("einstellungen", Context.MODE_PRIVATE)

    /** Quellordner – werden ausschließlich gelesen. */
    var sources: List<String>
        get() = p.getString("sources", "")!!.split("\n").filter { it.isNotBlank() }
        set(v) = p.edit().putString("sources", v.joinToString("\n")).apply()

    /** Zielordner – nur hierhin wird geschrieben. */
    var target: String?
        get() = p.getString("target", null)
        set(v) = p.edit().putString("target", v).apply()

    var threshold: Float
        get() = p.getFloat("threshold2", 0.45f)
        set(v) = p.edit().putFloat("threshold2", v).apply()

    var minClusterImages: Int
        get() = p.getInt("minCluster3", 3)
        set(v) = p.edit().putInt("minCluster3", v).apply()

    /** Nur nach Personen sortieren: Ordner Person_001 … direkt im Ziel, Bilder ohne Person werden nicht kopiert. */
    var personOnly: Boolean
        get() = p.getBoolean("personOnly", true)
        set(v) = p.edit().putBoolean("personOnly", v).apply()

    var copyAllPersons: Boolean
        get() = p.getBoolean("copyAll", false)
        set(v) = p.edit().putBoolean("copyAll", v).apply()

    var yearFolders: Boolean
        get() = p.getBoolean("yearFolders", false)
        set(v) = p.edit().putBoolean("yearFolders", v).apply()

    var unnamedAsPerson: Boolean
        get() = p.getBoolean("unnamedAsPerson", true)
        set(v) = p.edit().putBoolean("unnamedAsPerson", v).apply()

    var hideCopies: Boolean
        get() = p.getBoolean("hideCopies", false)
        set(v) = p.edit().putBoolean("hideCopies", v).apply()

    /** Adresse des PC-Programms im WLAN, z. B. 192.168.178.20:8765 */
    var pcAdresse: String
        get() = p.getString("pcAdresse", "")!!
        set(v) = p.edit().putString("pcAdresse", v).apply()

    var pcCode: String
        get() = p.getString("pcCode", "")!!
        set(v) = p.edit().putString("pcCode", v).apply()

    /** true: Modell erwartet Pixel 0..1, false: -1..1 */
    var modelRange01: Boolean
        get() = p.getBoolean("range01", true)
        set(v) = p.edit().putBoolean("range01", v).apply()
}

object PathUtil {
    fun canon(path: String): String = File(path).canonicalPath

    /** Liegt [child] in [parent] (oder ist gleich)? */
    fun isInside(child: String, parent: String): Boolean {
        val c = canon(child)
        val p = canon(parent).trimEnd('/')
        return c == p || c.startsWith("$p/")
    }

    fun modelFile(ctx: Context) = File(ctx.filesDir, "gesichtsmodell.tflite")
    fun clusterThumbDir(ctx: Context) = File(ctx.filesDir, "personen_vorschau")
}

/** Gemeinsamer Fortschritt zwischen Hintergrunddienst und Oberfläche. */
object Status {
    @Volatile var running = false
    @Volatile var phase = "Bereit"
    @Volatile var detail = ""
    @Volatile var done = 0
    @Volatile var total = 0
    @Volatile var result: String? = null
    @Volatile var resultVersion = 0
    @Volatile var clustersVersion = 0

    fun set(phase: String, detail: String = "", done: Int = 0, total: Int = 0) {
        this.phase = phase; this.detail = detail; this.done = done; this.total = total
    }

    fun publishResult(text: String) {
        result = text; resultVersion++
    }
}
