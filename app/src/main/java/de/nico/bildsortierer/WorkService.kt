package de.nico.bildsortierer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Hintergrunddienst: läuft weiter, auch wenn der Bildschirm aus ist. */
class WorkService : Service() {

    companion object {
        const val ANALYZE = "analyze"
        const val CLUSTER = "cluster"
        const val PLAN = "plan"
        const val COPY = "copy"
        const val SEND = "send"
        const val STOP = "stop"
        private const val CHANNEL = "arbeit"
        private const val NOTIF_ID = 1

        @Volatile var stopRequested = false

        fun start(ctx: Context, action: String) {
            val i = Intent(ctx, WorkService::class.java).setAction(action)
            if (action == STOP) ctx.startService(i) else ctx.startForegroundService(i)
        }
    }

    private val executor = Executors.newSingleThreadExecutor()
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastNotif = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: return START_NOT_STICKY
        if (action == STOP) {
            stopRequested = true
            if (!Status.running) stopSelf()
            return START_NOT_STICKY
        }
        startFg(notification("Startet …", 0, 0))
        if (Status.running) {
            return START_NOT_STICKY
        }
        Status.running = true
        stopRequested = false
        wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BildSortierer:arbeit").apply { acquire(8 * 60 * 60 * 1000L) }

        executor.execute {
            try {
                Status.set(
                    when (action) {
                        ANALYZE -> "Schritt 3: Scannen und analysieren"
                        CLUSTER -> "Schritt 4: Personen gruppieren"
                        PLAN -> "Schritt 5: Vorschau berechnen"
                        SEND -> "An PC senden"
                        else -> "Schritt 6: Kopieren"
                    }
                )
                val msg = when (action) {
                    ANALYZE -> runAnalyze()
                    CLUSTER -> runCluster()
                    PLAN -> Planner(Db.get(this), Prefs(this)).plan()
                    COPY -> Copier(this, Db.get(this), Prefs(this)).run({ stopRequested }, ::report)
                    SEND -> runSend()
                    else -> ""
                }
                Status.set(if (stopRequested) "Angehalten" else "Fertig")
                Status.publishResult(msg)
                if (action == CLUSTER) Status.clustersVersion++
            } catch (e: Throwable) {
                Status.set("Fehler", e.toString())
                Status.publishResult("Fehler: $e")
            } finally {
                Status.running = false
                try { wakeLock?.release() } catch (_: Exception) {}
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    /** Android 15: Datenabgleich-Dienste dürfen max. 6 h am Tag laufen. Dann sauber pausieren. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopRequested = true
    }

    private fun report(done: Int, total: Int, text: String) {
        Status.set(Status.phase, text, done, total)
        val now = System.currentTimeMillis()
        if (now - lastNotif > 1500) {
            lastNotif = now
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification(text, done, total))
        }
    }

    private fun runAnalyze(): String {
        val prefs = Prefs(this)
        val db = Db.get(this)
        if (prefs.sources.isEmpty()) return "Bitte zuerst mindestens einen Quellordner wählen."

        Status.phase = "Schritt 3a: Ordner durchsuchen"
        Scanner(db, prefs.sources, prefs.target, { stopRequested }) { found, files, dir ->
            report(found, 0, "$found Bilder in $files Dateien … ${dir.takeLast(40)}")
        }.scan()
        if (stopRequested) return "Angehalten."

        val skipped = db.skipCrashedImages()

        val mf = PathUtil.modelFile(this)
        fun makeEmbedder(): FaceEmbedder? =
            if (mf.exists()) try { FaceEmbedder(mf, prefs.modelRange01) } catch (e: Exception) { null } else null
        val hasModel = makeEmbedder()?.also { it.close() } != null

        Status.phase = "Schritt 3b: Bilder analysieren"
        val total = db.countImages()
        val counter = AtomicInteger(db.countAnalyzed())
        val t0 = System.currentTimeMillis()
        val thisRun = AtomicInteger(0)

        // Mehrere Bilder gleichzeitig analysieren (jeder Thread mit eigenen Modellen)
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val pool = Executors.newFixedThreadPool(threads)
        val analyzers = ConcurrentLinkedQueue<Analyzer>()
        val local = ThreadLocal.withInitial { Analyzer(makeEmbedder()).also { analyzers.add(it) } }
        try {
            while (!stopRequested) {
                val batch = db.nextUnanalyzed(threads * 40)
                if (batch.isEmpty()) break
                val futures = batch.map { img ->
                    pool.submit(Runnable {
                        if (stopRequested) return@Runnable
                        db.markInProgress(img.id)
                        val r = try { local.get()!!.analyze(img) } catch (e: Throwable) {
                            Analyzer.Result(0, "", 0, false, emptyList(), "Fehler: ${e.message}")
                        }
                        db.saveAnalysis(img.id, r.dateTaken, r.labels, r.faceCount, r.screenshot, r.faces, r.error)
                        val d = counter.incrementAndGet()
                        val n = thisRun.incrementAndGet()
                        if (d % 5 == 0) {
                            val secs = (System.currentTimeMillis() - t0) / 1000.0
                            val rate = if (secs > 0) n / secs else 0.0
                            val eta = if (rate > 0) ((total - d) / rate / 60).toInt() else 0
                            report(d, total, "%.1f Bilder/s · ca. %d min übrig".format(rate, eta))
                        }
                    })
                }
                futures.forEach { it.get() }
            }
        } finally {
            pool.shutdown()
            pool.awaitTermination(1, TimeUnit.MINUTES)
            analyzers.forEach { try { it.close() } catch (_: Exception) {} }
        }
        val done = counter.get()
        var faceInfo = if (!hasModel) "\nHinweis: Kein (passendes) Gesichtsmodell geladen – Personen werden nicht unterschieden."
        else "\nGesichter mit Fingerabdruck: ${db.countEmbeddings()}"
        if (skipped > 0) faceInfo += "\n$skipped Bild(er) haben einen Absturz verursacht und wurden übersprungen."
        return if (stopRequested) "Angehalten bei $done von $total. Mit Schritt 3 geht es später weiter."
        else "Analyse fertig: $total Bilder (${db.countPrivate()} versteckte), ${db.countFaces()} Gesichter.$faceInfo"
    }

    private fun runSend(): String {
        val prefs = Prefs(this)
        val db = Db.get(this)
        if (prefs.sources.isEmpty()) return "Bitte zuerst den Quellordner wählen (Schritt 1)."
        if (prefs.pcAdresse.isBlank() || prefs.pcCode.isBlank()) return "Bitte PC-Adresse und Code eintragen."
        Status.phase = "An PC senden: Ordner durchsuchen"
        Scanner(db, prefs.sources, prefs.target, { stopRequested }) { found, files, _ ->
            report(found, 0, "$found Bilder gefunden ($files Dateien) …")
        }.scan()
        if (stopRequested) return "Angehalten."
        Status.phase = "An PC senden"
        return PcSender(db, prefs.pcAdresse, prefs.pcCode, { stopRequested }, ::report).run()
    }

    private fun runCluster(): String {
        val prefs = Prefs(this)
        Status.phase = "Schritt 4: Personen gruppieren"
        return Clusterer.run(this, Db.get(this), prefs.threshold, prefs.minClusterImages, { stopRequested }, ::report)
    }

    private fun startFg(n: Notification) {
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(NOTIF_ID, n)
    }

    private fun notification(text: String, done: Int, total: Int): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Fortschritt", NotificationManager.IMPORTANCE_LOW))
        }
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(Status.phase)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi)
            .apply { if (total > 0) setProgress(total, done, false) }
            .build()
    }
}
