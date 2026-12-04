package de.nico.bildsortierer

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.StatFs
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Kopiert Bilder in den Zielordner.
 *
 * SICHERHEIT:
 *  - Originale werden ausschließlich mit FileInputStream GELESEN.
 *  - Jeder Schreib- oder Löschvorgang läuft durch [guard]: Er ist nur erlaubt,
 *    wenn der Pfad im Zielordner liegt UND in keinem Quellordner. Sonst bricht die App ab.
 *  - Jede Kopie wird per SHA-256 mit dem Original verglichen.
 */
class Copier(private val ctx: Context, private val db: Db, private val prefs: Prefs) {

    private val targetRoot: String = PathUtil.canon(prefs.target ?: throw IllegalStateException("Kein Zielordner gewählt"))
    private val sources: List<String> = prefs.sources.map { PathUtil.canon(it) }
    private val buf = ByteArray(512 * 1024)
    private val nomediaDone = HashSet<String>()
    private val hideRoot: Boolean = prefs.hideCopies || (prefs.personOnly && db.countPrivate() > 0)

    private fun guard(f: File) {
        val p = f.canonicalPath
        if (!PathUtil.isInside(p, targetRoot) || p == targetRoot && f.isFile)
            throw SecurityException("Sicherheitsstopp: $p liegt nicht im Zielordner")
        for (s in sources) if (PathUtil.isInside(p, s))
            throw SecurityException("Sicherheitsstopp: $p liegt in einem Quellordner")
    }

    private fun ensureNomedia(dir: File) {
        if (!nomediaDone.add(dir.path)) return
        guard(dir)
        dir.mkdirs()
        val nm = File(dir, ".nomedia")
        guard(nm)
        if (!nm.exists()) nm.createNewFile()
    }

    private fun uniqueDest(dir: File, name: String): File {
        var f = File(dir, name)
        if (!f.exists()) return f
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 2
        while (true) {
            f = File(dir, "${base}_$i$ext")
            if (!f.exists()) return f
            i++
        }
    }

    private fun sha(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { ins ->
            while (true) {
                val r = ins.read(buf)
                if (r < 0) break
                md.update(buf, 0, r)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun copyOne(job: Db.CopyJob): String {
        val src = File(job.path)
        if (!src.isFile) throw IOException("Original nicht mehr vorhanden")
        if (job.targetDir.contains("..")) throw SecurityException("Ungültiger Zielpfad")

        val root = File(targetRoot)
        if (hideRoot) ensureNomedia(root)
        if (job.targetDir == "Privat" || job.targetDir.startsWith("Privat/")) ensureNomedia(File(root, "Privat"))

        val dir = File(root, job.targetDir)
        guard(dir)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Ordner konnte nicht erstellt werden")

        val dest = uniqueDest(dir, job.name)
        guard(dest)
        db.markPending(job.copyId, dest.path)

        val md = MessageDigest.getInstance("SHA-256")
        var n = 0L
        FileInputStream(src).use { ins ->               // Original: nur lesen
            FileOutputStream(dest).use { out ->         // Kopie: schreiben (nur im Zielordner)
                while (true) {
                    val r = ins.read(buf)
                    if (r < 0) break
                    md.update(buf, 0, r)
                    out.write(buf, 0, r)
                    n += r
                }
                out.flush()
                out.fd.sync()
            }
        }
        val shaSrc = md.digest().joinToString("") { "%02x".format(it) }
        if (dest.length() != n || sha(dest) != shaSrc) {
            guard(dest); dest.delete()
            throw IOException("Prüfsumme stimmt nicht – Kopie verworfen")
        }
        dest.setLastModified(src.lastModified()) // Datum beibehalten (Kopie, nicht Original)
        db.markDone(job.copyId, dest.path, shaSrc)
        return dest.path
    }

    fun run(stop: () -> Boolean, progress: (Int, Int, String) -> Unit): String {
        // Abgebrochene Kopien vom letzten Mal aufräumen (nur im Zielordner!)
        for ((id, dest) in db.pendingCopies()) {
            val f = File(dest)
            try {
                guard(f)
                if (f.exists()) f.delete()
            } catch (_: SecurityException) {
            }
            db.resetCopy(id)
        }
        db.retryFailed()

        val total = db.countCopies()
        if (total == 0) return "Kein Plan vorhanden. Bitte erst Schritt 5 (Vorschau) ausführen."

        File(targetRoot).mkdirs()
        val need = db.bytesToCopy()
        val free = StatFs(targetRoot).availableBytes
        if (need > free - 500L * 1024 * 1024) {
            return "Nicht genug Speicher: benötigt %.2f GB, frei %.2f GB. Es wurde nichts kopiert.".format(need / 1e9, free / 1e9)
        }

        var done = db.countCopiesDone()
        val toScan = ArrayList<String>()
        val start = System.currentTimeMillis()
        var thisRun = 0
        while (!stop()) {
            val batch = db.nextCopies(200)
            if (batch.isEmpty()) break
            for (job in batch) {
                if (stop()) break
                try {
                    val p = copyOne(job)
                    if (Build.VERSION.SDK_INT < 30 && !job.targetDir.startsWith("Privat") && !hideRoot) toScan += p
                    done++; thisRun++
                } catch (e: SecurityException) {
                    db.markFailed(job.copyId, e.message ?: "Sicherheitsstopp")
                    return "ABGEBROCHEN: ${e.message}"
                } catch (e: Exception) {
                    db.markFailed(job.copyId, e.message ?: e.javaClass.simpleName)
                }
                if (done % 20 == 0) {
                    val secs = (System.currentTimeMillis() - start) / 1000.0
                    val rate = if (secs > 0) thisRun / secs else 0.0
                    val eta = if (rate > 0) ((total - done) / rate / 60).toInt() else 0
                    progress(done, total, "Kopiere … ca. $eta min übrig")
                }
            }
        }
        if (toScan.isNotEmpty()) MediaScannerConnection.scanFile(ctx, toScan.toTypedArray(), null, null)

        // Protokolle schreiben
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        try {
            val log = File(targetRoot, "_protokoll_$stamp.csv"); guard(log)
            log.bufferedWriter().use { db.exportLog(false, it) }
            if (db.countPrivate() > 0) {
                val privDir = File(targetRoot, "Privat")
                ensureNomedia(privDir)
                val plog = File(privDir, "_protokoll_$stamp.csv"); guard(plog)
                plog.bufferedWriter().use { db.exportLog(true, it) }
            }
        } catch (_: Exception) {
        }

        val failed = db.countCopiesFailed()
        val sb = StringBuilder()
        sb.append(if (stop()) "Pausiert. " else "Fertig! ")
        sb.append("$done von $total Kopien erledigt und per Prüfsumme bestätigt.\n")
        if (failed > 0) {
            sb.append("$failed fehlgeschlagen (Originale unverändert):\n")
            db.failedList(30).forEach { sb.append("• ").append(it).append('\n') }
        }
        sb.append("Protokoll: _protokoll_$stamp.csv im Zielordner.")
        return sb.toString()
    }
}
