package de.nico.bildgalerie

import android.content.Context
import android.os.Build
import java.io.File

/**
 * Sicherheitsnetz für App-Updates: Beim ersten Start einer neuen Version wird – BEVOR die Datenbank
 * geöffnet wird – eine Kopie von Datenbank (Ordner, Zuordnungen, noch nicht abgeglichene Änderungen,
 * Papierkorb) und Einstellungen angelegt. Die Fotos selbst werden von der App nie verändert oder
 * gelöscht; sie bleiben, wo sie sind. Es werden die letzten 3 Sicherungen behalten.
 */
object UpdateSicherung {
    private const val PREF = "update_sicherung"

    fun vorStart(ctx: Context) {
        try {
            val sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            val jetzt = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
            val vorher = sp.getLong("version", 0L)
            if (vorher == jetzt) return
            val db = ctx.getDatabasePath("galerie.db")
            if (db.exists()) {
                val ziel = File(ctx.filesDir, "sicherung/vor_update_${System.currentTimeMillis() / 1000}_v${vorher}_auf_v$jetzt")
                ziel.mkdirs()
                for (n in listOf("galerie.db", "galerie.db-wal", "galerie.db-shm")) {
                    val f = File(db.parentFile, n)
                    if (f.exists()) f.copyTo(File(ziel, n), overwrite = true)
                }
                val prefsDir = File(ctx.applicationInfo.dataDir, "shared_prefs")
                prefsDir.listFiles()?.filter { it.name.endsWith(".xml") && !it.name.startsWith(PREF) }?.forEach {
                    it.copyTo(File(ziel, "prefs_" + it.name), overwrite = true)
                }
                // nur die letzten 3 Sicherungen behalten
                File(ctx.filesDir, "sicherung").listFiles()?.filter { it.isDirectory && it.name.startsWith("vor_update_") }
                    ?.sortedByDescending { it.name }?.drop(3)?.forEach { it.deleteRecursively() }
            }
            sp.edit().putLong("version", jetzt).apply()
        } catch (_: Exception) {
            // Eine fehlgeschlagene Sicherung darf den Start der App nie verhindern
        }
    }

    /** Für die Anzeige unter „Einrichten“: vorhandene Update-Sicherungen. */
    fun liste(ctx: Context): List<String> =
        File(ctx.filesDir, "sicherung").listFiles()?.filter { it.isDirectory && it.name.startsWith("vor_update_") }
            ?.sortedByDescending { it.name }?.map { it.name } ?: emptyList()
}
