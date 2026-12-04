package de.nico.bildsortierer

import android.content.ContentValues

/*
 * Absturzschutz: Bevor ein Bild analysiert wird, wird es als "in Arbeit" (analyzed=2) markiert.
 * Stürzt die App bei genau diesem Bild ab, wird es beim nächsten Start übersprungen,
 * statt immer wieder an derselben Stelle hängen zu bleiben.
 */

fun Db.markInProgress(imageId: Long) {
    writableDatabase.update("images", ContentValues().apply { put("analyzed", 2) }, "id=?", arrayOf(imageId.toString()))
}

/** Bilder, bei denen die App zuletzt abgestürzt ist, als "übersprungen" markieren. Gibt die Anzahl zurück. */
fun Db.skipCrashedImages(): Int {
    val cv = ContentValues().apply {
        put("analyzed", 1)
        put("error", "Beim Analysieren abgestürzt – übersprungen (wird trotzdem kopiert)")
    }
    return writableDatabase.update("images", cv, "analyzed=2", null)
}

/** Pfade der Bilder, in denen eine Person (Gruppe) vorkommt – für die Bildansicht. */
fun Db.clusterImagePaths(cid: Int, limit: Int): List<String> =
    readableDatabase.rawQuery(
        "SELECT DISTINCT i.path FROM faces f JOIN images i ON i.id=f.image_id WHERE f.cluster=? LIMIT $limit",
        arrayOf(cid.toString())
    ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
