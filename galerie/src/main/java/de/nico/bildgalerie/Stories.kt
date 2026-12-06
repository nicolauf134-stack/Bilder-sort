package de.nico.bildgalerie

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import kotlin.random.Random

/**
 * Stories / Highlights für die Startseite (wie die Rückblicke in Google Fotos).
 * Jeden Tag eine neue Auswahl:
 *   „Vor N Jahren“ (Fotos von diesem Tag in früheren Jahren), ♥ Favoriten, Highlights einzelner Personen,
 *   „Zeitreise <Jahr>“, „Diese Woche sortiert“ und „Zuletzt aufgenommen“.
 * Nie dabei: Bilder aus „Unwichtig“, „Explizit“ und den Kategorie-Ordnern als Personen-Story.
 */
object Stories {
    private val KATEGORIEN = setOf("Explizit", "Unwichtig", "Zähne Nahaufnahme", "Zahnspange", "Rauchen", "Random alt")
    private const val PRO_STORY = 24
    private const val AUS = """i.path IS NOT NULL AND i.id NOT IN (SELECT a.image_id FROM assign a JOIN persons p ON p.id=a.person_id
        WHERE p.unwichtig=1 OR p.name='Explizit')"""

    private fun ids(store: Store, sql: String, vararg a: String): List<Long> =
        store.readableDatabase.rawQuery(sql, a).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }

    /** gleichmäßig über die Liste verteilt auswählen (z. B. über die Jahre einer Person) */
    private fun verteilt(l: List<Long>, n: Int): List<Long> =
        if (l.size <= n) l else (0 until n).map { l[(it.toLong() * (l.size - 1) / (n - 1)).toInt()] }

    private fun story(id: String, titel: String, unter: String, bilder: List<Long>, art: String, ordner: Long? = null) =
        JSONObject().put("id", id).put("titel", titel).put("unter", unter).put("art", art)
            .put("cover", bilder.first()).put("bilder", JSONArray(bilder)).put("ordner", ordner ?: JSONObject.NULL)

    fun liste(store: Store): JSONArray {
        val erg = ArrayList<JSONObject>()
        val heute = Calendar.getInstance()
        val jahr = heute.get(Calendar.YEAR)
        val tag = "%04d%02d%02d".format(jahr, heute.get(Calendar.MONTH) + 1, heute.get(Calendar.DAY_OF_MONTH))
        val rnd = Random(tag.toLong())

        // 1) Vor N Jahren – Fotos von heute ± 3 Tagen
        try {
            val jahre = HashMap<Int, MutableList<Long>>()
            store.readableDatabase.rawQuery(
                """SELECT i.id, CAST(strftime('%Y', i.mtime/1000, 'unixepoch', 'localtime') AS INTEGER),
                          CAST(strftime('%j', i.mtime/1000, 'unixepoch', 'localtime') AS INTEGER)
                   FROM images i WHERE i.mtime > 0 AND $AUS ORDER BY i.mtime""", null
            ).use { c ->
                val heuteJ = heute.get(Calendar.DAY_OF_YEAR)
                while (c.moveToNext()) {
                    val j = c.getInt(1)
                    if (j >= jahr) continue
                    val d = Math.abs(c.getInt(2) - heuteJ)
                    if (minOf(d, 365 - d) <= 3) jahre.getOrPut(j) { ArrayList() }.add(c.getLong(0))
                }
            }
            for ((j, l) in jahre.entries.sortedByDescending { it.key }.take(3)) {
                if (l.size < 4) continue
                val n = jahr - j
                erg += story("tag$j", if (n == 1) "Vor einem Jahr" else "Vor $n Jahren", "Um diesen Tag $j",
                    verteilt(l, PRO_STORY), "tag")
            }
        } catch (_: Exception) {
        }

        // 2) Favoriten
        try {
            val fav = ids(store, "SELECT f.image_id FROM favorit f JOIN images i ON i.id=f.image_id WHERE $AUS")
            if (fav.size >= 3) erg += story("fav", "♥ Deine Favoriten", "${fav.size} Fotos", fav.shuffled(rnd).take(PRO_STORY), "fav")
        } catch (_: Exception) {
        }

        // 3) Highlights von Personen (jeden Tag andere aus den 30 größten Ordnern)
        try {
            val gross = ArrayList<Triple<Long, String, Int>>()
            store.readableDatabase.rawQuery(
                """SELECT p.id, p.name, COUNT(*) n FROM persons p JOIN assign a ON a.person_id=p.id JOIN images i ON i.id=a.image_id
                   WHERE p.unwichtig=0 AND i.path IS NOT NULL GROUP BY p.id HAVING n >= 8 ORDER BY n DESC LIMIT 40""", null
            ).use { c -> while (c.moveToNext()) gross += Triple(c.getLong(0), c.getString(1), c.getInt(2)) }
            val benannt = gross.filter { it.second !in KATEGORIEN && !Regex("^(Person|Neu|Ordner)_\\d+$").matches(it.second) }
            for ((pid, name, n) in benannt.take(30).shuffled(rnd).take(4)) {
                val l = ids(store, """SELECT i.id FROM assign a JOIN images i ON i.id=a.image_id
                                      WHERE a.person_id=? AND $AUS ORDER BY i.mtime""", pid.toString())
                if (l.size >= 5) erg += story("p$pid", name, "Highlights · $n Fotos", verteilt(l, PRO_STORY), "person", pid)
            }
        } catch (_: Exception) {
        }

        // 4) Zeitreise in ein früheres Jahr
        try {
            val jahre = ArrayList<Pair<Int, Int>>()
            store.readableDatabase.rawQuery(
                """SELECT CAST(strftime('%Y', i.mtime/1000, 'unixepoch', 'localtime') AS INTEGER) j, COUNT(*) FROM images i
                   WHERE i.mtime > 0 AND $AUS GROUP BY j HAVING COUNT(*) >= 30""", null
            ).use { c -> while (c.moveToNext()) if (c.getInt(0) in 1990 until jahr) jahre += c.getInt(0) to c.getInt(1) }
            if (jahre.isNotEmpty()) {
                val (j, n) = jahre[rnd.nextInt(jahre.size)]
                val l = ids(store, """SELECT i.id FROM images i WHERE $AUS
                                      AND strftime('%Y', i.mtime/1000, 'unixepoch', 'localtime')=? ORDER BY i.mtime""", j.toString())
                erg += story("jahr$j", "Zeitreise $j", "$n Fotos aus diesem Jahr", verteilt(l.shuffled(rnd).take(400).sorted(), PRO_STORY), "jahr")
            }
        } catch (_: Exception) {
        }

        // 5) Diese Woche sortiert
        try {
            val seit = (Store.jetzt() - 7 * 86400).toString()
            val l = ids(store, """SELECT DISTINCT z.image_id FROM s_zuord z JOIN images i ON i.id=z.image_id
                                  JOIN assign a ON a.image_id=z.image_id AND a.person_id=z.person_id
                                  JOIN persons p ON p.id=z.person_id
                                  WHERE z.da=1 AND z.zeit>? AND p.unwichtig=0 AND p.name<>'Explizit' AND $AUS
                                  ORDER BY z.zeit DESC LIMIT 200""", seit)
            if (l.size >= 4) erg += story("woche", "Diese Woche sortiert", "${l.size} Fotos zugeordnet", verteilt(l, PRO_STORY), "woche")
        } catch (_: Exception) {
        }

        // 6) Zuletzt aufgenommen
        try {
            val l = ids(store, "SELECT i.id FROM images i WHERE i.mtime > 0 AND $AUS ORDER BY i.mtime DESC LIMIT $PRO_STORY")
            if (l.size >= 4) erg += story("neu", "Zuletzt aufgenommen", "Die neuesten Fotos", l, "neu")
        } catch (_: Exception) {
        }

        return JSONArray().apply { erg.take(12).forEach { put(it) } }
    }
}
