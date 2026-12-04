package de.nico.bildsortierer

import java.util.Calendar

/** Legt fest, in welchen Ordner jede Kopie kommt (ohne etwas zu kopieren). */
class Planner(private val db: Db, private val prefs: Prefs) {

    private val clusters = db.listClusters().associateBy { it.id }

    private fun clean(s: String): String =
        s.replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), "_").trim().trim('.').take(60).ifBlank { "Unbenannt" }

    private fun personName(cid: Int): String? {
        val c = clusters[cid] ?: return null
        val n = c.name.trim()
        if (n.equals("x", true) || n == "-") return null // als "keine Person" markiert
        if (n.isNotEmpty()) return clean(n)
        return if (prefs.unnamedAsPerson || prefs.personOnly) "Person_%03d".format(cid) else null
    }

    private fun year(img: Db.Img): String {
        val t = if (img.dateTaken > 0) img.dateTaken else img.mtime
        if (t <= 0) return "Ohne Datum"
        return Calendar.getInstance().apply { timeInMillis = t }.get(Calendar.YEAR).toString()
    }

    fun plan(): String {
        val total = db.countImages()
        val analyzed = db.countAnalyzed()
        if (total == 0) return "Noch keine Bilder gefunden. Erst Schritt 3 ausführen."
        if (analyzed < total) return "Analyse noch nicht fertig ($analyzed von $total). Bitte erst Schritt 3 abschließen."

        val facesByImage = db.clusterFacesByImage()
        val rows = ArrayList<Pair<Long, String>>()
        db.forEachImage { img ->
            val dirs = ArrayList<String>()
            val persons = facesByImage[img.id].orEmpty()
                .mapNotNull { (cid, area) -> personName(cid)?.let { it to area } }
            if (prefs.personOnly) {
                // Nur Personen: jedes Bild in den Ordner jeder erkannten Person, direkt im Zielordner
                persons.map { it.first }.distinct().forEach { rows += img.id to it }
                return@forEachImage
            }
            if (persons.isNotEmpty()) {
                if (prefs.copyAllPersons) persons.map { it.first }.distinct().forEach { dirs += "Personen/$it" }
                else dirs += "Personen/" + persons.maxBy { it.second }.first
            } else if (img.faceCount >= 3) {
                dirs += "Menschen/Gruppenfotos"
            } else if (img.faceCount >= 1) {
                dirs += "Menschen/Sonstige Personen"
            } else if (img.screenshot) {
                dirs += "Screenshots"
            } else {
                val cat = Categories.categorize(img.labels)
                dirs += if (cat != null) "Themen/$cat" else "Sonstiges/${year(img)}"
            }
            for (d0 in dirs) {
                var d = d0
                if (prefs.yearFolders && !d.startsWith("Sonstiges/")) d += "/" + year(img)
                if (img.private) d = "Privat/$d"
                rows += img.id to d
            }
        }
        db.replacePlan(rows)

        val summary = db.planSummary()
        val gb = db.bytesToCopy() / 1e9
        val sb = StringBuilder()
        sb.append("VORSCHAU (es wurde noch nichts kopiert)\n")
        if (prefs.personOnly) sb.append("Modus: nur Personen – Bilder ohne erkannte Person werden nicht kopiert.\n")
        sb.append("${rows.size} Kopien in ${summary.size} Ordnern, noch zu kopieren: ${"%.2f".format(gb)} GB\n")
        sb.append("Bereits kopiert: ${db.countCopiesDone()}\n\n")
        for ((dir, cnt) in summary.take(400)) sb.append("$cnt\t$dir\n")
        if (summary.size > 400) sb.append("… und ${summary.size - 400} weitere Ordner\n")
        return sb.toString()
    }
}
