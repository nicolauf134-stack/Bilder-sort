package de.nico.bildgalerie

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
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
    }

    private lateinit var web: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = applicationContext
        if (server == null) {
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
        web.webViewClient = WebViewClient()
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
                web.evaluateJavascript("zurueck()") { r ->
                    if (r == "\"zu\"") finish()          // als Taschenrechner gesperrt → App schließen
                    else if (r != "true") {
                        if (web.canGoBack()) web.goBack() else finish()
                    }
                }
            }
        })
    }

    override fun onStop() {
        super.onStop()
        // Beim Verlassen der App sofort wieder als Taschenrechner sperren
        if (::web.isInitialized) web.evaluateJavascript("if(window.sperren)sperren()", null)
    }

    override fun onResume() {
        super.onResume()
        if (::web.isInitialized) web.evaluateJavascript("if(window.beiRueckkehr)beiRueckkehr()", null)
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
