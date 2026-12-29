package de.nico.bildgalerie

import org.json.JSONArray
import org.json.JSONObject

/**
 * Swipen gekoppelt mit dem Ordner „Zähne Nahaufnahme“:
 * Bilder, die NUR in diesem Ordner liegen (in keinem Personen-Ordner und nicht in „Unwichtig“),
 * kommen beim Swipen mit dazu – mit dem ⭐ Vorschlag vom PC, wo sie hinpassen könnten.
 * Ordnet man sie zu, verlassen sie den Zähne-Ordner (seit 1.11.3, in extra.js).
 */
object SwipeOrdner {
    const val NAME = "Zähne Nahaufnahme"
}

private const val NUR_ZAEHNE = """i.id IN (SELECT a.image_id FROM assign a JOIN persons p ON p.id=a.person_id WHERE p.name=?)
    AND i.id NOT IN (SELECT a.image_id FROM assign a JOIN persons p ON p.id=a.person_id WHERE p.name<>?)"""

/** Bilder nur im Zähne-Ordner, mit Vorschlag zuerst. Gleiches Format wie ohne(), zusätzlich "z":1. */
fun Store.nurZaehne(): JSONArray {
    val arr = JSONArray()
    readableDatabase.rawQuery(
        """SELECT i.id, i.name, COALESCE(g.person_id, v.person_id), COALESCE(g.sim, v.sim), i.mtime, s.wert, g.person_id
           FROM images i
           LEFT JOIN vorschlag v ON v.image_id=i.id AND v.person_id IN (SELECT id FROM persons WHERE name<>?)
           LEFT JOIN gesicht_vorschlag g ON g.image_id=i.id AND g.person_id IN (SELECT id FROM persons WHERE name<>?)
           LEFT JOIN schaerfe s ON s.image_id=i.id
           WHERE i.path IS NOT NULL AND $NUR_ZAEHNE
           ORDER BY COALESCE(g.sim, v.sim) IS NULL, COALESCE(g.sim, v.sim) DESC, i.mtime DESC""",
        arrayOf(SwipeOrdner.NAME, SwipeOrdner.NAME, SwipeOrdner.NAME, SwipeOrdner.NAME)
    ).use { c ->
        while (c.moveToNext()) {
            val o = JSONObject().put("id", c.getLong(0)).put("name", c.getString(1)).put("t", c.getLong(4) / 1000).put("z", 1)
            if (!c.isNull(2)) o.put("vorschlag", JSONObject().put("person", c.getLong(2)).put("sim", c.getDouble(3))
                .put("art", if (c.isNull(6)) "" else "Gesicht erkannt"))
            if (!c.isNull(5) && c.getDouble(5) >= 0) o.put("s", c.getDouble(5))
            arr.put(o)
        }
    }
    return arr
}

/** Zahl der Zähne-Bilder mit ⭐ Vorschlag (für die Kachel „Vorschläge zum Swipen“) */
fun Store.anzahlZaehneVorschlaege(): Long =
    readableDatabase.rawQuery(
        """SELECT COUNT(*) FROM images i WHERE i.path IS NOT NULL AND $NUR_ZAEHNE
           AND (EXISTS (SELECT 1 FROM vorschlag v WHERE v.image_id=i.id
                        AND v.person_id IN (SELECT id FROM persons WHERE unwichtig=0 AND name<>?))
             OR EXISTS (SELECT 1 FROM gesicht_vorschlag g WHERE g.image_id=i.id
                        AND g.person_id IN (SELECT id FROM persons WHERE unwichtig=0 AND name<>?)))""",
        arrayOf(SwipeOrdner.NAME, SwipeOrdner.NAME, SwipeOrdner.NAME, SwipeOrdner.NAME)
    ).use { if (it.moveToFirst()) it.getLong(0) else 0L }

/** Liste fürs Swipen: Unsortierte und Zähne-Bilder zusammen – mit Vorschlag zuerst (beste oben), dann der Rest. */
fun swipeMischen(ohne: JSONArray, zaehne: JSONArray): JSONArray {
    val alle = ArrayList<JSONObject>()
    for (i in 0 until ohne.length()) alle += ohne.getJSONObject(i)
    for (i in 0 until zaehne.length()) alle += zaehne.getJSONObject(i)
    val sortiert = alle.sortedWith(
        compareBy<JSONObject> { if (it.has("vorschlag")) 0 else 1 }
            .thenByDescending { it.optJSONObject("vorschlag")?.optDouble("sim", 0.0) ?: 0.0 }
            .thenByDescending { it.optLong("t", 0L) }
    )
    return JSONArray().apply { sortiert.forEach { put(it) } }
}
