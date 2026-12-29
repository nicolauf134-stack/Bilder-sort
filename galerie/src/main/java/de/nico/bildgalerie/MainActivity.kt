package de.nico.bildgalerie

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.WindowInsetsCompat
import org.json.JSONObject
import java.io.File

/** Zeigt die Galerie-Oberfläche (HTML) in einem WebView, gespeist vom internen Server. */
class MainActivity : ComponentActivity() {

    companion object {
        private var app: android.content.Context? = null
        fun hatZugriff(): Boolean =
            if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
            else app?.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

        private var server: Server? = null

        /** extra.js nur einmal aus den App-Dateien lesen (statt bei jedem Seitenaufbau) */
        private var extraJs: String? = null

        /** Zeitpunkt des letzten Neuaufbaus nach einem Absturz der Web-Anzeige (gegen Endlosschleifen) */
        private var letzterNeuaufbau = 0L

        /** Wurde die App aus dem Studio heraus verlassen → beim Zurückkommen wieder sperren */
        @Volatile var sperrenNachStudio = false

        /** Karte „Assistent & Studio“ auf der Startseite (wird nach jedem Seitenaufbau eingefügt) */
        private val STUDIO_KARTE_JS = """
(function(){
  if (window.__studioKarte) return; window.__studioKarte = 1;
  var st = document.createElement('style');
  st.textContent = '.kikarte{margin-top:12px;border-radius:18px;padding:16px;display:flex;gap:14px;align-items:center;cursor:pointer;' +
    'background:linear-gradient(120deg,rgba(108,140,255,.22),rgba(164,108,255,.22));border:1px solid rgba(164,108,255,.35)}' +
    '.kikarte:active{transform:scale(.98)}.kikarte .bot{font-size:34px;line-height:1}' +
    '.kikarte b{display:block;font-size:16.5px}.kikarte .u{color:#9097a8;font-size:13px;line-height:1.35;display:block;margin-top:3px}' +
    '.kikarte .pf2{margin-left:auto;font-size:22px;color:#9097a8}';
  document.head.appendChild(st);
  function einfuegen(){
    if (document.getElementById('kikarte')) return;
    var k = document.querySelector('#app .kacheln');
    if (!k) return;
    var d = document.createElement('div');
    d.id = 'kikarte'; d.className = 'kikarte';
    d.innerHTML = '<div class="bot">🤖</div><div><b>Assistent & Studio</b><span class="u">Chatten, Fotos per KI finden, Weltkarte, Zeitstrahl, Details & NSFW sichten – läuft auf deinem PC (gleiches WLAN)</span></div><span class="pf2">›</span>';
    d.onclick = function(){ if (window.Android && Android.studioOeffnen) Android.studioOeffnen(); };
    k.insertAdjacentElement('afterend', d);
  }
  var app = document.getElementById('app') || document.body;
  new MutationObserver(einfuegen).observe(app, {childList: true});
  einfuegen();
})();
"""
    }

    private lateinit var web: WebView
    private var webTot = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = applicationContext
        if (server == null) {
            // Vor dem ersten Öffnen der Datenbank: Sicherungskopie, falls dies eine neue App-Version ist
            UpdateSicherung.vorStart(applicationContext)
            server = Server(applicationContext).also { it.start(fi.iki.elonen.NanoHTTPD.SOCKET_READ_TIMEOUT, false) }
        }
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

        // In der "Zuletzt verwendet"-Übersicht kein Vorschaubild der Fotos zeigen
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)

        web = WebView(this)
        web.setBackgroundColor(Color.BLACK)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                super.onPageFinished(view, url)
                view.evaluateJavascript(STUDIO_KARTE_JS, null)
                // Zusatzfunktionen 1.11 (Duell, Sternenhimmel, Zuletzt, neues ⋮-Menü)
                try {
                    val js = extraJs ?: assets.open("extra.js").bufferedReader().use { it.readText() }.also { extraJs = it }
                    view.evaluateJavascript(js, null)
                } catch (_: Exception) {}
            }

            /** Android hat die Web-Anzeige beendet (z. B. Speichermangel): nicht abstürzen, sondern neu aufbauen.
             *  Fotos und Datenbank sind davon nicht betroffen – es wird nur die Anzeige neu geladen. */
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                webTot = true
                try { (view.parent as? ViewGroup)?.removeView(view) } catch (_: Exception) {}
                try { view.destroy() } catch (_: Exception) {}
                val jetzt = System.currentTimeMillis()
                if (jetzt - letzterNeuaufbau > 10_000) { letzterNeuaufbau = jetzt; recreate() } else finish()
                return true
            }
        }
        web.webChromeClient = WebChromeClient()
        web.addJavascriptInterface(Bruecke(), "Android")

        // Der WebView sitzt in einem Rahmen, der den Platz von Statusleiste, Wisch-Balken und Tastatur
        // frei hält (ein WebView selbst beachtet Innenabstände nicht).
        val rahmen = FrameLayout(this)
        rahmen.setBackgroundColor(Color.BLACK)
        rahmen.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(rahmen)
        ViewCompat.setOnApplyWindowInsetsListener(rahmen) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            WindowInsetsCompat.CONSUMED
        }
        web.loadUrl("http://127.0.0.1:${server!!.listeningPort}/")

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webTot) { finish(); return }
                web.evaluateJavascript("zurueck()") { r ->
                    if (r == "\"zu\"") finish()          // als Taschenrechner gesperrt → App schließen
                    else if (r != "true") {
                        if (web.canGoBack()) web.goBack() else finish()
                    }
                }
            }
        })
    }

    /** Zeitpunkt, seit dem die Auswahl des Datenträgers offen ist (dann nicht sperren – sie ist Teil der App) */
    private var zielWahlSeit = 0L
    private val baumWahl = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val lange = zielWahlSeit > 0 && System.currentTimeMillis() - zielWahlSeit > 3 * 60 * 1000L
        zielWahlSeit = 0L
        if (uri != null) Thread {
            try { Export.zielSetzen(applicationContext, uri) } catch (_: Exception) {}
            runOnUiThread { if (::web.isInitialized && !webTot) web.evaluateJavascript("if(window.exportZiel)exportZiel()", null) }
        }.start()
        // War die Auswahl sehr lange offen (z. B. Handy weggelegt), sicherheitshalber wieder sperren
        if (lange && ::web.isInitialized && !webTot) web.evaluateJavascript("if(window.sperren)sperren()", null)
    }

    override fun onStop() {
        super.onStop()
        if (zielWahlSeit > 0) return
        // Beim Verlassen der App sofort wieder als Taschenrechner sperren
        // (nicht, wenn nur das Studio geöffnet wurde – das sperrt selbst beim Verlassen)
        if (::web.isInitialized && !webTot && !StudioActivity.offen) web.evaluateJavascript("if(window.sperren)sperren()", null)
    }

    override fun onStart() {
        super.onStart()
        // Gesichtserkennung fortsetzen, falls sie unterbrochen wurde oder neue Fotos da sind (liest die Datenbank → eigener Thread)
        Thread { try { Gesichter.start(applicationContext) } catch (_: Throwable) {} }.apply { priority = Thread.MIN_PRIORITY }.start()
    }

    override fun onResume() {
        super.onResume()
        if (!::web.isInitialized || webTot) return
        if (sperrenNachStudio) {
            sperrenNachStudio = false
            web.evaluateJavascript("if(window.sperren)sperren()", null)
        }
        web.evaluateJavascript("if(window.beiRueckkehr)beiRueckkehr()", null)
        AppExtras.abgleich(applicationContext)
    }

    /** Funktionen, die die Oberfläche (JavaScript) aufrufen kann. */
    inner class Bruecke {
        @JavascriptInterface
        fun zugriffAnfragen() = runOnUiThread {
            if (Build.VERSION.SDK_INT >= 30) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
                } catch (e: Exception) {
                    startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }
            } else {
                requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), 1)
            }
        }

        @JavascriptInterface
        fun ordnerWaehlen() = runOnUiThread {
            if (!hatZugriff()) { zugriffAnfragen(); return@runOnUiThread }
            browse(Environment.getExternalStorageDirectory())
        }

        /** Großansicht: Status- und Navigationsleiste aus- (Vollbild) bzw. wieder einblenden */
        @JavascriptInterface
        fun vollbild(an: Boolean) = runOnUiThread {
            val c = WindowCompat.getInsetsController(window, window.decorView)
            if (an) {
                c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                c.hide(WindowInsetsCompat.Type.systemBars())
            } else c.show(WindowInsetsCompat.Type.systemBars())
        }

        /** Bildschirm anlassen, solange die Gesichtserkennung läuft (sonst sperrt sich die App und die Arbeit stoppt) */
        @JavascriptInterface
        fun bildschirmAn(an: Boolean) = runOnUiThread {
            if (an) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        /** Einmalig fragen, ob die App die unauffällige Meldung „Rechner“ der Hintergrund-Erkennung zeigen darf (ab Android 13) */
        @JavascriptInterface
        fun meldungErlauben() = runOnUiThread {
            if (Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return@runOnUiThread
            val p = getSharedPreferences("gesichter", Context.MODE_PRIVATE)
            if (p.getBoolean("meldung_gefragt", false)) return@runOnUiThread
            p.edit().putBoolean("meldung_gefragt", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
        }

        /** Ordner bzw. USB-Stick wählen, auf den alle Fotos kopiert werden */
        @JavascriptInterface
        fun exportZielWaehlen() = runOnUiThread {
            zielWahlSeit = System.currentTimeMillis()
            try { baumWahl.launch(null) } catch (_: Exception) { zielWahlSeit = 0L }
        }

        /** Studio & KI-Assistent vom PC öffnen (über das WLAN) */
        @JavascriptInterface
        fun studioOeffnen() = runOnUiThread {
            startActivity(Intent(this@MainActivity, StudioActivity::class.java))
        }

        // ---------- 1.11: Wisch-Duell, Sternenhimmel, Zuletzt, Verbessern ----------
        private fun sicher(f: () -> String): String = try { f() } catch (e: Exception) {
            JSONObject().put("fehler", e.message ?: e.javaClass.simpleName).toString()
        }
        @JavascriptInterface fun duellPaar() = sicher { AppExtras.paar(applicationContext).toString() }
        @JavascriptInterface fun duellSpeichern(a: Double, b: Double, g: Double) = sicher {
            AppExtras.speichern(applicationContext, a.toLong(), b.toLong(), g.toLong()); "{}"
        }
        @JavascriptInterface fun duellZurueck() = sicher { AppExtras.zurueck(applicationContext); "{}" }
        @JavascriptInterface fun duellBeste() = sicher { AppExtras.beste(applicationContext).toString() }
        @JavascriptInterface fun zuletzt() = sicher { AppExtras.zuletzt(applicationContext).toString() }
        @JavascriptInterface fun himmel() = sicher { AppExtras.himmel(applicationContext) }
        @JavascriptInterface fun verbessern(id: Double, art: String) = sicher { AppExtras.verbessern(applicationContext, id.toLong(), art).toString() }
        @JavascriptInterface fun abgleich() { AppExtras.abgleich(applicationContext, true) }
    }

    // ---------- Ordnerwahl (zeigt auch versteckte Ordner) ----------
    private fun nice(p: String) = p.replace(Environment.getExternalStorageDirectory().path, "Interner Speicher")

    private fun browse(dir: File) {
        val root = Environment.getExternalStorageDirectory()
        val subs = (dir.listFiles() ?: emptyArray()).filter { it.isDirectory }
            .sortedWith(compareBy<File>({ !it.name.startsWith(".") }, { it.name.lowercase() }))
        val atRoot = dir.path == root.path
        val labels = ArrayList<String>()
        if (!atRoot) labels += "⬆  eine Ebene hoch"
        subs.forEach { labels += (if (it.name.startsWith(".")) "🔒 " else "📁 ") + it.name }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(nice(dir.path))
            .setItems(labels.toTypedArray()) { _, which ->
                val idx = if (atRoot) which else which - 1
                if (idx < 0) browse(dir.parentFile ?: dir) else browse(subs[idx])
            }
            .setPositiveButton("Diesen Ordner wählen") { _, _ ->
                val prefs = Prefs(this)
                val p = dir.absolutePath
                if (prefs.quellen.none { it == p }) prefs.quellen = prefs.quellen + p
                web.evaluateJavascript("ordnerGewaehlt(${JSONObject.quote(p)})", null)
            }
            .setNegativeButton("Abbrechen", null)
            .show()
    }
}
