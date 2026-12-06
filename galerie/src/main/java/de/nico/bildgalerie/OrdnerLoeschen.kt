package de.nico.bildgalerie

/**
 * Ordner löschen: Nur der (virtuelle) Ordner und seine Zuordnungen verschwinden.
 * Die Bilder selbst bleiben unangetastet. Liegen sie in keinem anderen Ordner,
 * erscheinen sie wieder unter "Nicht zugeordnet".
 *
 * Für den Abgleich mit dem PC wird das genauso gemerkt wie beim Zusammenführen
 * (Ordner "weg", Zuordnungen "nicht mehr da", jeweils mit Uhrzeit).
 */
fun Store.ordnerLoeschen(pid: Long) {
    val db = writableDatabase
    db.beginTransaction()
    try {
        val t = Store.jetzt()
        val bilder = db.rawQuery("SELECT image_id FROM assign WHERE person_id=?", arrayOf(pid.toString()))
            .use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }
        for (img in bilder) {
            db.execSQL("INSERT OR REPLACE INTO s_zuord(image_id,person_id,da,zeit) VALUES(?,?,0,?)", arrayOf<Any>(img, pid, t))
        }
        db.execSQL("DELETE FROM assign WHERE person_id=?", arrayOf<Any>(pid))
        db.execSQL("DELETE FROM persons WHERE id=?", arrayOf<Any>(pid))
        db.execSQL("INSERT OR IGNORE INTO s_pers(id,name,n_zeit,weg,w_zeit,unwichtig) VALUES(?,'',0,0,0,0)", arrayOf<Any>(pid))
        db.execSQL("UPDATE s_pers SET weg=1, w_zeit=? WHERE id=?", arrayOf<Any>(t, pid))
        db.setTransactionSuccessful()
    } finally {
        db.endTransaction()
    }
}
