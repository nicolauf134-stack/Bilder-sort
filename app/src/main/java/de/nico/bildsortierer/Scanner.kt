package de.nico.bildsortierer

import java.io.File

/**
 * Durchsucht die Quellordner rekursiv – auch versteckte Ordner (".xyz") und Ordner mit ".nomedia".
 * NUR LESEN: hier wird nichts erstellt, umbenannt, verschoben oder gelöscht.
 */
class Scanner(
    private val db: Db,
    private val sources: List<String>,
    private val target: String?,
    private val stop: () -> Boolean,
    private val progress: (found: Int, files: Int, dir: String) -> Unit
) {
    fun scan(): Int {
        var found = 0
        var files = 0
        val targetCanon = target?.let { PathUtil.canon(it) }
        for (src in sources) {
            val root = File(src)
            if (!root.isDirectory) continue
            // Stapel: (Ordner, versteckt?)
            val stack = ArrayDeque<Pair<File, Boolean>>()
            stack.add(root to root.name.startsWith("."))
            while (stack.isNotEmpty()) {
                if (stop()) return found
                val (dir, parentHidden) = stack.removeLast()
                // Zielordner nie als Quelle durchsuchen
                if (targetCanon != null && PathUtil.isInside(dir.path, targetCanon)) continue
                val children = dir.listFiles() ?: continue
                val hidden = parentHidden || children.any { it.name.equals(".nomedia", ignoreCase = true) }
                for (f in children) {
                    if (f.isDirectory) {
                        stack.add(f to (hidden || f.name.startsWith(".")))
                        continue
                    }
                    files++
                    val len = f.length()
                    if (len < 100) continue
                    val path = f.absolutePath
                    if (db.hasPath(path)) { found++; continue }
                    val fmt = ImageSniffer.sniff(f) ?: continue
                    val isPrivate = hidden || f.name.startsWith(".") || !ImageSniffer.hasImageExtension(f.name)
                    db.insertImage(path, f.name, len, f.lastModified(), fmt, isPrivate)
                    found++
                    if (found % 100 == 0) progress(found, files, dir.path)
                }
            }
        }
        progress(found, files, "")
        return found
    }
}
