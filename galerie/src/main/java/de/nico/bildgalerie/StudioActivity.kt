package de.nico.bildgalerie

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Studio & KI-Assistent vom PC – über das eigene WLAN. Alles läuft auf dem PC (KI, Fotos, Gedächtnis);
 * das Handy zeigt nur die Oberfläche an. Ohne PC-Verbindung erscheint ein Hinweis mit „Nochmal versuchen“.
 */
class StudioActivity : ComponentActivity() {

    companion object {
        @Volatile var offen = false
    }

    private lateinit var web: WebView
    private var dateiRueckruf: ValueCallback<Array<Uri>>? = null
    private lateinit var startUrl: String
    private var waehltDatei = false
    private var webTot = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        offen = true
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)

        val prefs = Prefs(this)
        val basis = Importer.basis(prefs.pc)
        val code = Uri.encode(prefs.code)
        startUrl = "$basis/studio?code=$code"

        web = WebView(this)
        web.setBackgroundColor(Color.BLACK)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.settings.userAgentString = web.settings.userAgentString + " BildSortierApp"
        CookieManager.getInstance().setAcceptCookie(true)
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url
                // Seiten auf dem PC bleiben in der App, alles andere (z. B. Quellen-Links) öffnet der Browser
                if (u.toString().startsWith(basis)) return false
                try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) {}
                return true
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) fehlerSeite(basis)
            }

            /** Android hat die Web-Anzeige beendet (z. B. Speichermangel): Studio sauber schließen statt abstürzen */
            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                webTot = true
                try { (view.parent as? ViewGroup)?.removeView(view) } catch (_: Exception) {}
                finish()
                return true
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(view: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
                dateiRueckruf?.onReceiveValue(null)
                dateiRueckruf = cb
                return try {
                    waehltDatei = true
                    startActivityForResult(p.createIntent(), 77); true
                } catch (e: Exception) {
                    waehltDatei = false; dateiRueckruf = null; false
                }
            }
        }

        val rahmen = FrameLayout(this)
        rahmen.setBackgroundColor(Color.BLACK)
        rahmen.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(rahmen)
        ViewCompat.setOnApplyWindowInsetsListener(rahmen) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            WindowInsetsCompat.CONSUMED
        }

        if (prefs.pc.isBlank()) fehlerSeite("") else web.loadUrl(startUrl)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Erst offene Ansichten im Studio schließen, dann zurück zur App
                if (webTot) { finish(); return }
                web.evaluateJavascript(
                    "(function(){function sicht(id){var e=document.getElementById(id);return e&&getComputedStyle(e).display!=='none'}" +
                        "if(sicht('sh')&&window.shZu){shZu();return true}" +
                        "if(sicht('nsgross')&&window.nsGross){nsGross(-1);return true}" +
                        "if(sicht('v')&&window.vZu){vZu();return true}return false})()"
                ) { r -> if (r != "true") { if (web.canGoBack() && web.url?.contains("/studio") != true) web.goBack() else finish() } }
            }
        })
    }

    private fun fehlerSeite(basis: String) {
        val text = if (basis.isEmpty())
            "Noch keine PC-Adresse eingetragen.<br>Unter <b>Einrichten → Vom PC übernehmen</b> Adresse und Code eintragen."
        else
            "Der PC ist gerade nicht erreichbar.<br><br>• Läuft am PC <b>nur_ansehen.bat</b>?<br>• Ist das Handy im selben WLAN?<br><br><small>$basis</small>"
        val html = """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
            <style>body{margin:0;background:#0b0d12;color:#eef0f5;font-family:system-ui,sans-serif;display:flex;align-items:center;justify-content:center;min-height:100vh;text-align:center;padding:24px;box-sizing:border-box}
            button{margin-top:22px;background:linear-gradient(90deg,#6c8cff,#a46cff);border:0;color:#fff;font-size:16px;padding:12px 22px;border-radius:14px}
            small{color:#9097a8}</style></head><body><div><div style="font-size:46px">🤖</div><h2>Studio & Assistent</h2><p>$text</p>
            ${if (basis.isNotEmpty()) "<button onclick=\"location.href='$startUrl'\">Nochmal versuchen</button>" else ""}</div></body></html>"""
        web.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 77) {
            waehltDatei = false
            dateiRueckruf?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data))
            dateiRueckruf = null
        }
    }

    override fun onStop() {
        super.onStop()
        // App verlassen (Home-Taste) → Studio schließen und die App beim Zurückkommen wieder sperren
        if (!isFinishing && !isChangingConfigurations && !waehltDatei) {
            MainActivity.sperrenNachStudio = true
            finish()
        }
    }

    override fun onDestroy() {
        offen = false
        if (::web.isInitialized) web.destroy()
        super.onDestroy()
    }
}
