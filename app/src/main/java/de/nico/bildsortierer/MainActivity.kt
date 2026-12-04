package de.nico.bildsortierer

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

class MainActivity : ComponentActivity() {

    private lateinit var prefs: Prefs
    private lateinit var db: Db
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var accessBtn: Button
    private lateinit var statusTv: TextView
    private lateinit var progress: ProgressBar
    private lateinit var countsTv: TextView
    private lateinit var sourcesTv: TextView
    private lateinit var targetTv: TextView
    private lateinit var modelTv: TextView
    private lateinit var clusterBox: LinearLayout
    private lateinit var resultTv: TextView
    private val nameFields = LinkedHashMap<Int, EditText>()

    private var seenResult = -1
    private var seenClusters = -1
    private var tick = 0

    private val pickModel = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importModel(uri)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // ---------------- Aufbau der Oberfläche ----------------
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        db = Db.get(this)

        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(40)) }
        scroll.addView(col)
        setContentView(scroll)
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(b.left, b.top, b.right, b.bottom); insets
        }

        fun text(s: String, size: Float = 15f, bold: Boolean = false) = TextView(this).apply {
            text = s; textSize = size; setTextColor(Color.rgb(30, 30, 30))
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(6), 0, dp(2))
        }.also { col.addView(it) }

        fun header(s: String) = text(s, 17f, true).apply { setPadding(0, dp(20), 0, dp(4)) }
        fun button(s: String, onClick: () -> Unit) = Button(this).apply {
            text = s; isAllCaps = false; setOnClickListener { onClick() }
        }.also { col.addView(it) }

        fun check(s: String, value: Boolean, onChange: (Boolean) -> Unit) = CheckBox(this).apply {
            text = s; isChecked = value; setOnCheckedChangeListener { _, c -> onChange(c) }
        }.also { col.addView(it) }

        fun numberField(label: String, value: String, decimal: Boolean, onChange: (String) -> Unit): EditText {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(TextView(this).apply { text = label; textSize = 14f }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val et = EditText(this).apply {
                setText(value)
                inputType = if (decimal) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL else InputType.TYPE_CLASS_NUMBER
                setOnFocusChangeListener { _, has -> if (!has) onChange(text.toString()) }
            }
            row.addView(et, LinearLayout.LayoutParams(dp(90), ViewGroup.LayoutParams.WRAP_CONTENT))
            col.addView(row)
            return et
        }

        text("Bild-Sortierer", 24f, true)
        text("Originale werden nur gelesen. Es wird ausschließlich in den Zielordner kopiert. Die App hat keinen Internetzugriff.", 13f)

        accessBtn = button("⚠ Speicherzugriff erlauben (nötig)") { requestAccess() }

        statusTv = text("", 14f, true)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
        col.addView(progress)
        countsTv = text("", 13f)
        button("⏸ Anhalten (später fortsetzen)") { WorkService.start(this, WorkService.STOP) }

        header("1. Quellordner – werden NUR gelesen")
        sourcesTv = text("")
        button("Quellordner hinzufügen") { pickFolder("Quellordner wählen", false) { addSource(it) } }
        button("Quellordner-Liste leeren") { clearSources() }

        header("2. Zielordner – hierhin wird kopiert")
        targetTv = text("")
        button("Zielordner wählen / neu anlegen") { pickFolder("Zielordner wählen", true) { setTarget(it) } }

        header("Gesichtsmodell (für Personen-Erkennung)")
        modelTv = text("")
        button("Modell laden (.tflite oder .zip)") { pickModel.launch(arrayOf("*/*")) }
        check("Modell erwartet Pixelwerte 0..1 (sonst -1..1)", prefs.modelRange01) { prefs.modelRange01 = it; updateModelText() }

        header("3. Scannen und analysieren")
        text("Findet alle Bilder (auch versteckte und ohne Endung) und erkennt Inhalte und Gesichter. Kann jederzeit angehalten und fortgesetzt werden.", 13f)
        button("▶ Scannen und analysieren") { startWork(WorkService.ANALYZE) }
        button("Analyse zurücksetzen (z. B. nach Modellwechsel)") {
            confirm("Analyse zurücksetzen?", "Gesichter und Personen-Gruppen werden neu berechnet. Deine Bilder bleiben unberührt.") {
                db.resetAnalysis(); toast("Zurückgesetzt"); renderClusters()
            }
        }

        header("4. Personen gruppieren und benennen")
        numberField("Ähnlichkeit (höher = strenger, 0.35–0.70)", prefs.threshold.toString(), true) {
            it.replace(',', '.').toFloatOrNull()?.let { v -> prefs.threshold = v.coerceIn(0.2f, 0.95f) }
        }
        numberField("Mindestanzahl Bilder pro Person", prefs.minClusterImages.toString(), false) {
            it.toIntOrNull()?.let { v -> prefs.minClusterImages = v.coerceIn(2, 1000) }
        }
        button("▶ Personen gruppieren") { currentFocus?.clearFocus(); startWork(WorkService.CLUSTER) }
        text("Tippe auf ein Gesicht, um alle Bilder dieser Gruppe anzusehen. Namen sind optional (sonst Person_001 …). Gleicher Name bei mehreren Gruppen = gleiche Person. „x“ = ignorieren.", 13f)
        clusterBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(clusterBox)
        button("💾 Namen speichern") { saveNames() }

        header("Optionen")
        check("Nur nach Personen sortieren (Ordner Person_001 … direkt im Zielordner; Bilder ohne Person werden nicht kopiert)", prefs.personOnly) { prefs.personOnly = it }
        check("Bei mehreren Personen in JEDEN Personenordner kopieren (braucht mehr Platz)", prefs.copyAllPersons) { prefs.copyAllPersons = it }
        check("Unterordner nach Jahr", prefs.yearFolders) { prefs.yearFolders = it }
        check("Unbenannte Personen als Person_001 … ablegen", prefs.unnamedAsPerson) { prefs.unnamedAsPerson = it }
        check("Alle Kopien in der Galerie verstecken (.nomedia)", prefs.hideCopies) { prefs.hideCopies = it }
        text("Versteckte Bilder kommen immer in „Privat“ (mit .nomedia) und behalten ihren Namen ohne Endung.", 13f)

        header("5. Vorschau (Testlauf – kopiert nichts)")
        button("▶ Vorschau berechnen") { currentFocus?.clearFocus(); startWork(WorkService.PLAN) }

        header("6. Kopieren")
        button("▶ Kopieren starten / fortsetzen") { confirmCopy() }

        header("📶 Neue Bilder an PC senden (WLAN)")
        text("Am PC das Bild-Sortierer-Programm starten. Im schwarzen Fenster stehen Adresse und Code. Es werden nur Bilder gesendet, die der PC noch nicht hat.", 13f)
        val adrFeld = EditText(this).apply {
            hint = "PC-Adresse, z. B. 192.168.178.20:8765"; setText(prefs.pcAdresse); setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        col.addView(adrFeld)
        val codeFeld = EditText(this).apply {
            hint = "Code (4 Ziffern)"; setText(prefs.pcCode); setSingleLine(); inputType = InputType.TYPE_CLASS_NUMBER
        }
        col.addView(codeFeld)
        button("▶ Neue Bilder an PC senden") {
            prefs.pcAdresse = adrFeld.text.toString().trim()
            prefs.pcCode = codeFeld.text.toString().trim()
            if (prefs.pcAdresse.isBlank() || prefs.pcCode.isBlank()) toast("Bitte Adresse und Code eintragen.")
            else startWork(WorkService.SEND)
        }

        header("Ergebnis")
        resultTv = TextView(this).apply {
            textSize = 12f; typeface = Typeface.MONOSPACE; setTextIsSelectable(true); setTextColor(Color.rgb(20, 20, 20))
        }
        col.addView(resultTv)

        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        }
        renderClusters()
    }

    override fun onResume() {
        super.onResume()
        updateTexts()
        handler.post(poll)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(poll)
    }

    private val poll = object : Runnable {
        override fun run() {
            statusTv.text = (if (Status.running) "⏳ " else "") + Status.phase + if (Status.detail.isNotEmpty()) "\n" + Status.detail else ""
            progress.progress = if (Status.total > 0) (Status.done * 1000L / Status.total).toInt() else 0
            if (Status.resultVersion != seenResult) {
                seenResult = Status.resultVersion
                Status.result?.let { resultTv.text = it }
            }
            if (Status.clustersVersion != seenClusters) {
                seenClusters = Status.clustersVersion
                renderClusters()
            }
            if (tick++ % 4 == 0) updateCounts()
            handler.postDelayed(this, 700)
        }
    }

    // ---------------- Hilfen ----------------
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun confirm(title: String, msg: String, ok: () -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setMessage(msg)
            .setPositiveButton("Ja") { _, _ -> ok() }.setNegativeButton("Abbrechen", null).show()
    }

    private fun hasAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun requestAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
        }
    }

    private fun startWork(action: String) {
        if (!hasAccess()) { toast("Bitte zuerst den Speicherzugriff erlauben."); return }
        if (Status.running) { toast("Es läuft bereits etwas. Erst anhalten oder abwarten."); return }
        WorkService.start(this, action)
    }

    private fun updateTexts() {
        accessBtn.visibility = if (hasAccess()) View.GONE else View.VISIBLE
        val s = prefs.sources
        sourcesTv.text = if (s.isEmpty()) "– noch keiner –" else s.joinToString("\n") { "• " + nice(it) }
        targetTv.text = prefs.target?.let { "• " + nice(it) } ?: "– noch keiner –"
        updateModelText()
        updateCounts()
    }

    private fun updateModelText() {
        val mf = PathUtil.modelFile(this)
        modelTv.text = if (!mf.exists()) "Kein Modell geladen – Gesichter werden erkannt, aber nicht nach Personen unterschieden."
        else try {
            FaceEmbedder(mf, prefs.modelRange01).use { "✔ Modell geladen: ${it.describe()}" }
        } catch (e: Exception) {
            "✖ Modell unbrauchbar: ${e.message}"
        }
    }

    private fun updateCounts() {
        try {
            countsTv.text = "Bilder: ${db.countImages()} (versteckt: ${db.countPrivate()}) · analysiert: ${db.countAnalyzed()} · " +
                "Gesichter: ${db.countFaces()} · Kopien: ${db.countCopiesDone()}/${db.countCopies()}"
        } catch (_: Exception) {
        }
    }

    private fun nice(p: String) = p.replace(Environment.getExternalStorageDirectory().path, "Interner Speicher")

    // ---------------- Ordnerwahl (zeigt auch versteckte Ordner) ----------------
    private fun storageRoots(): List<File> {
        val roots = mutableListOf(Environment.getExternalStorageDirectory())
        getExternalFilesDirs(null).drop(1).filterNotNull().forEach { roots += File(it.path.substringBefore("/Android/data")) }
        return roots
    }

    private fun pickFolder(title: String, allowCreate: Boolean, onPick: (File) -> Unit) {
        if (!hasAccess()) { toast("Bitte zuerst den Speicherzugriff erlauben."); return }
        val roots = storageRoots()
        if (roots.size == 1) { browse(roots[0], roots, title, allowCreate, onPick); return }
        AlertDialog.Builder(this).setTitle(title)
            .setItems(roots.map { if (it == roots[0]) "Interner Speicher" else "SD-Karte (${it.name})" }.toTypedArray()) { _, i ->
                browse(roots[i], roots, title, allowCreate, onPick)
            }.show()
    }

    private fun browse(dir: File, roots: List<File>, title: String, allowCreate: Boolean, onPick: (File) -> Unit) {
        val subs = (dir.listFiles() ?: emptyArray()).filter { it.isDirectory }
            .sortedWith(compareBy<File>({ it.name.startsWith(".") }, { it.name.lowercase() }))
        val atRoot = roots.any { it.path == dir.path }
        val labels = ArrayList<String>()
        if (!atRoot) labels += "⬆  eine Ebene hoch"
        subs.forEach { labels += (if (it.name.startsWith(".")) "🔒 " else "📁 ") + it.name }
        val b = AlertDialog.Builder(this)
            .setTitle(nice(dir.path))
            .setItems(labels.toTypedArray()) { _, which ->
                val idx = if (atRoot) which else which - 1
                if (idx < 0) browse(dir.parentFile ?: dir, roots, title, allowCreate, onPick)
                else browse(subs[idx], roots, title, allowCreate, onPick)
            }
            .setPositiveButton("Diesen Ordner wählen") { _, _ -> onPick(dir) }
            .setNegativeButton("Abbrechen", null)
        if (allowCreate) b.setNeutralButton("Neuer Ordner") { _, _ -> createFolder(dir) { browse(it, roots, title, allowCreate, onPick) } }
        b.show()
    }

    private fun createFolder(parent: File, then: (File) -> Unit) {
        if (prefs.sources.any { PathUtil.isInside(parent.path, it) }) {
            toast("Hier nicht möglich: Das ist ein Quellordner – der bleibt unangetastet.")
            return
        }
        val et = EditText(this).apply { setText("Sortiert") }
        AlertDialog.Builder(this).setTitle("Neuer Ordner in ${nice(parent.path)}").setView(et)
            .setPositiveButton("Anlegen") { _, _ ->
                val name = et.text.toString().trim().replace("/", "_")
                val f = File(parent, name)
                if (name.isEmpty() || !(f.isDirectory || f.mkdirs())) toast("Konnte Ordner nicht anlegen") else then(f)
            }.setNegativeButton("Abbrechen", null).show()
    }

    private fun addSource(f: File) {
        val p = f.canonicalPath
        prefs.target?.let { t ->
            if (PathUtil.isInside(p, t) || PathUtil.isInside(t, p)) {
                toast("Quell- und Zielordner dürfen nicht ineinander liegen."); return
            }
        }
        val cur = prefs.sources
        if (cur.any { PathUtil.isInside(p, it) }) { toast("Ist schon enthalten."); return }
        prefs.sources = cur.filterNot { PathUtil.isInside(it, p) } + p
        updateTexts()
    }

    private fun clearSources() {
        confirm("Quellordner-Liste leeren?", "Die App vergisst die gefundenen Bilder (nicht die Bilder selbst!) und muss neu scannen. Bereits gemachte Kopien bleiben.") {
            prefs.sources = emptyList(); db.resetAll(); renderClusters(); updateTexts()
        }
    }

    private fun setTarget(f: File) {
        val p = f.canonicalPath
        for (s in prefs.sources) if (PathUtil.isInside(p, s) || PathUtil.isInside(s, p)) {
            toast("Der Zielordner darf nicht in einem Quellordner liegen (und umgekehrt). Bitte einen eigenen Ordner wie „Sortiert“ anlegen.")
            return
        }
        // Schreibtest (nur im Zielordner)
        val test = File(f, ".schreibtest_${System.currentTimeMillis()}")
        val ok = try { test.writeText("ok"); test.delete(); true } catch (e: Exception) { false }
        if (!ok) { toast("In diesen Ordner kann nicht geschrieben werden. Bitte internen Speicher wählen."); return }
        prefs.target = p
        updateTexts()
    }

    // ---------------- Gesichtsmodell ----------------
    private fun importModel(uri: Uri) {
        toast("Lade Modell …")
        Thread {
            val out = PathUtil.modelFile(this)
            val msg = try {
                val head = contentResolver.openInputStream(uri)!!.use { s -> ByteArray(2).also { s.read(it) } }
                val isZip = head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
                contentResolver.openInputStream(uri)!!.use { ins ->
                    if (isZip) {
                        var found = false
                        ZipInputStream(ins).use { z ->
                            while (true) {
                                val e = z.nextEntry ?: break
                                if (!e.isDirectory && e.name.endsWith(".tflite", true)) {
                                    FileOutputStream(out).use { z.copyTo(it) }
                                    found = true; break
                                }
                            }
                        }
                        if (!found) throw IllegalArgumentException("Keine .tflite-Datei im ZIP gefunden")
                    } else {
                        FileOutputStream(out).use { ins.copyTo(it) }
                    }
                }
                FaceEmbedder(out, prefs.modelRange01).use { "Modell OK: ${it.describe()}" }
            } catch (e: Exception) {
                out.delete(); "Fehler beim Laden: ${e.message}"
            }
            runOnUiThread { toast(msg); updateModelText() }
        }.start()
    }

    // ---------------- Personen ----------------
    private fun renderClusters() {
        clusterBox.removeAllViews(); nameFields.clear()
        val rows = db.listClusters().take(400)
        val dir = PathUtil.clusterThumbDir(this)
        for (c in rows) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, dp(4))
            }
            val iv = ImageView(this)
            File(dir, "${c.id}.jpg").takeIf { it.exists() }?.let { iv.setImageBitmap(BitmapFactory.decodeFile(it.path)) }
            iv.setOnClickListener { showCluster(c) }
            row.setOnClickListener { showCluster(c) }
            row.addView(iv, LinearLayout.LayoutParams(dp(64), dp(64)))
            row.addView(TextView(this).apply { text = "  #${c.id}\n  ${c.images} Bilder"; textSize = 13f },
                LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.WRAP_CONTENT))
            val et = EditText(this).apply { setText(c.name); hint = "Name"; setSingleLine() }
            row.addView(et, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            nameFields[c.id] = et
            clusterBox.addView(row)
        }
        if (rows.isEmpty()) clusterBox.addView(TextView(this).apply { text = "(noch keine Personen-Gruppen)"; textSize = 13f })
    }

    /** Zeigt bis zu 90 Bilder einer Personen-Gruppe als Raster. Tippen = groß ansehen. */
    private fun showCluster(c: Db.ClusterRow) {
        val cols = 3
        val size = (resources.displayMetrics.widthPixels * 0.78f / cols).toInt()
        val grid = GridLayout(this).apply { columnCount = cols }
        val scroll = ScrollView(this).apply { addView(grid) }
        val name = c.name.ifBlank { "Person_%03d".format(c.id) }
        val dlg = AlertDialog.Builder(this)
            .setTitle("$name · ${c.images} Bilder")
            .setView(scroll)
            .setPositiveButton("Schließen", null)
            .show()
        Thread {
            val paths = db.clusterImagePaths(c.id, 90)
            for (p in paths) {
                if (!dlg.isShowing) break
                val b = Decoder.decodeOriented(File(p), 300) ?: continue
                runOnUiThread {
                    if (dlg.isShowing) {
                        val iv = ImageView(this).apply {
                            setImageBitmap(b)
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            setPadding(dp(2), dp(2), dp(2), dp(2))
                            setOnClickListener { showPhoto(p) }
                        }
                        grid.addView(iv, GridLayout.LayoutParams().apply { width = size; height = size })
                    }
                }
            }
        }.start()
    }

    private fun showPhoto(path: String) {
        val iv = ImageView(this).apply { adjustViewBounds = true }
        AlertDialog.Builder(this).setView(iv).setPositiveButton("Schließen", null).show()
        Thread {
            val b = Decoder.decodeOriented(File(path), 1600)
            runOnUiThread { if (b != null) iv.setImageBitmap(b) }
        }.start()
    }

    private fun saveNames() {
        db.setClusterNames(nameFields.mapValues { it.value.text.toString().trim() })
        toast("Namen gespeichert. Danach Schritt 5 (Vorschau) neu berechnen.")
    }

    // ---------------- Kopieren ----------------
    private fun confirmCopy() {
        if (prefs.target == null) { toast("Bitte erst einen Zielordner wählen."); return }
        val n = db.countCopies() - db.countCopiesDone()
        if (n <= 0) { toast("Nichts zu kopieren – erst Schritt 5 (Vorschau) ausführen."); return }
        confirm(
            "$n Kopien anlegen?",
            "Ziel: ${nice(prefs.target!!)}\n\n• Originale werden nur gelesen, nicht verändert, verschoben oder gelöscht.\n" +
                "• Jede Kopie wird per Prüfsumme kontrolliert.\n• Du kannst jederzeit anhalten und später fortsetzen."
        ) { startWork(WorkService.COPY) }
    }
}
