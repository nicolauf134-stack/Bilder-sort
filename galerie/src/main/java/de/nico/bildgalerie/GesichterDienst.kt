package de.nico.bildgalerie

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
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/**
 * Hält die Gesichtserkennung am Laufen, auch wenn die App gesperrt oder der Bildschirm aus ist.
 *
 * Android verlangt dafür eine Benachrichtigung. Sie ist unauffällig („Rechner“), ohne Ton, auf dem Sperrbildschirm
 * verborgen und verschwindet, sobald die Arbeit fertig ist. Darf die App keine Benachrichtigungen zeigen, läuft es
 * trotzdem (dann nur in der Liste der aktiven Apps sichtbar). Es wird nichts übers Netz geschickt.
 *
 * Alle Entscheidungen (starten, weiterlaufen, beenden) fallen unter derselben Sperre wie der Start der Arbeit in
 * [Gesichter], damit sich ein neuer Start und das Ende der alten Arbeit nicht in die Quere kommen.
 */
class GesichterDienst : Service() {
    companion object {
        /** Läuft gerade als Hintergrund-Dienst (dann muss die Oberfläche den Bildschirm nicht anlassen). */
        @Volatile var aktiv = false
            private set
        private const val KANAL = "arbeit"
        private const val NUMMER = 4711
    }

    // Nur unter synchronized(Gesichter) ändern
    private var wach: PowerManager.WakeLock? = null
    private var letzteId = 0
    @Volatile private var ende = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Jeder Start muss sofort in den Vordergrund – sonst beendet Android die ganze App
        val vorne = try {
            ServiceCompat.startForeground(
                this, NUMMER, if (aktiv) meldung(Gesichter.fertig, Gesichter.gesamt) else meldung(0, 0),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
            )
            true
        } catch (_: Exception) {
            false
        }
        synchronized(Gesichter) {
            letzteId = startId
            Gesichter.arbeitStarten(applicationContext)
            if (!vorne) {
                // Android lässt den Dienst gerade nicht zu: dann arbeitet es nur, solange die App offen ist
                if (!aktiv) stopSelf(startId)
                return START_NOT_STICKY
            }
            ende = false
            if (!aktiv) {
                aktiv = true
                wachHalten()
                Thread { beobachten() }.apply { name = "GesichterDienst" }.start()
            }
        }
        return START_NOT_STICKY
    }

    /** Fortschritt in der Meldung zeigen; ist die Arbeit fertig oder pausiert, den Dienst beenden. */
    private fun beobachten() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        var zuletzt = -1
        while (true) {
            try { Thread.sleep(2000) } catch (_: InterruptedException) {}
            val g = Gesichter.gesamt
            val f = Gesichter.fertig
            val pz = if (g > 0) f * 100 / g else 0
            val stoppId = synchronized(Gesichter) {
                when {
                    ende -> return                       // schon beendet (z. B. Zeitlimit von Android)
                    Gesichter.laeuft -> {
                        if (pz != zuletzt) {
                            zuletzt = pz
                            try { nm.notify(NUMMER, meldung(f, g)) } catch (_: Exception) {}
                        }
                        -1
                    }
                    else -> {
                        ende = true
                        aktiv = false
                        freigeben()
                        letzteId
                    }
                }
            }
            if (stoppId >= 0) {
                // Kam inzwischen ein neuer Start, bleibt der Dienst bestehen und arbeitet dafür weiter
                stopSelf(stoppId)
                return
            }
        }
    }

    /** Android 15+: Zeitlimit für Hintergrundarbeit erreicht – anhalten; beim nächsten Öffnen der App geht es weiter. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Gesichter.unterbrechen()
        synchronized(Gesichter) {
            ende = true
            aktiv = false
            freigeben()
        }
        stopSelf()
    }

    override fun onDestroy() {
        synchronized(Gesichter) {
            ende = true
            aktiv = false
            freigeben()
        }
        super.onDestroy()
    }

    private fun wachHalten() {
        try {
            if (wach == null) {
                wach = (getSystemService(Context.POWER_SERVICE) as PowerManager)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Rechner:arbeit")
                    .apply { setReferenceCounted(false) }
            }
            wach?.acquire(6 * 60 * 60 * 1000L)   // höchstens 6 Stunden am Stück
        } catch (_: Exception) {
        }
    }

    private fun freigeben() {
        try { wach?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
    }

    private fun meldung(fertig: Int, gesamt: Int): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(KANAL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(KANAL, "Hintergrundarbeit", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) }
            )
        }
        val oeffnen = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val pz = if (gesamt > 0) fertig * 100 / gesamt else 0
        return NotificationCompat.Builder(this, KANAL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Rechner")
            .setContentText(if (gesamt > 0) "Arbeitet im Hintergrund … $pz %" else "Arbeitet im Hintergrund …")
            .setProgress(100, pz, gesamt == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setContentIntent(oeffnen)
            .build()
    }
}
