import java.net.URI
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Gleicher fester Signierschlüssel wie die Sortier-App → Updates ohne Deinstallieren.
// WICHTIG: Ohne diesen Schlüssel ließe sich ein Update nicht über die alte App installieren
// (Android verlangt dann Deinstallieren → App-Daten wären weg). Deshalb bricht der Build in dem Fall ab.
val fixedKeystore: File = layout.buildDirectory.file("fixed-debug.keystore").get().asFile
val keystoreB64: File = rootProject.file("app/debug-keystore.b64")
try {
    fixedKeystore.parentFile.mkdirs()
    fixedKeystore.writeBytes(Base64.getMimeDecoder().decode(keystoreB64.readText().trim()))
    KeyStore.getInstance("JKS").apply {
        fixedKeystore.inputStream().use { load(it, "android".toCharArray()) }
    }
} catch (e: Exception) {
    throw GradleException("Fester Signierschlüssel nicht nutzbar (${e.message}) – Build abgebrochen, damit kein Update mit falscher Signatur entsteht.")
}

// ---------------- Gesichtserkennung: Modelle beim Bauen laden ----------------
// InsightFace „buffalo_l“ (offizielles Release auf GitHub): SCRFD-10G zum Finden der Gesichter und
// ArcFace R50 (WebFace600K) für den Fingerabdruck, dazu 2d106det (106 Gesichtspunkte) zum Ausschneiden des Gebisses.
// Lizenz der Modelle: nur private, nicht-kommerzielle Nutzung.
// Die Dateien sind zu groß fürs Repo; sie werden geladen, mit Prüfsumme kontrolliert und als Assets eingepackt.
val gesichtModelle: File = layout.buildDirectory.dir("gesichtModelle").get().asFile
val gesichtModelleLaden = tasks.register("gesichtModelleLaden") {
    // Keine Ausgabe deklariert: der Ordner wird als Asset-Quelle eingebunden; geprüft wird per Prüfsumme (s. u.)
    doLast {
        val ziel = File(gesichtModelle, "gesicht")
        val dateien = mapOf(
            "det_10g.onnx" to "5838f7fe053675b1c7a08b633df49e7af5495cee0493c7dcf6697200b85b5b91",
            "w600k_r50.onnx" to "4c06341c33c2ca1f86781dab0e829f88ad5b64be9fba56e56bc9ebdefc619e43",
            "2d106det.onnx" to "f001b856447c413801ef5c42091ed0cd516fcd21f2d6b79635b1e733a7109dbf"
        )
        fun pruefsumme(f: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { i ->
                val b = ByteArray(1 shl 16)
                while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
        if (dateien.all { (name, summe) -> File(ziel, name).let { it.isFile && pruefsumme(it) == summe } }) return@doLast
        ziel.mkdirs()
        val paket = File(temporaryDir, "buffalo_l.zip")
        URI("https://github.com/deepinsight/insightface/releases/download/v0.7/buffalo_l.zip").toURL()
            .openStream().use { i -> paket.outputStream().use { o -> i.copyTo(o) } }
        if (pruefsumme(paket) != "80ffe37d8a5940d59a7384c201a2a38d4741f2f3c51eef46ebb28218a7b0ca2f")
            throw GradleException("Gesichtserkennung: Modell-Paket hat eine falsche Prüfsumme")
        ZipFile(paket).use { z ->
            for (e in z.entries()) {
                val name = e.name.substringAfterLast('/')
                if (name in dateien) z.getInputStream(e).use { i -> File(ziel, name).outputStream().use { o -> i.copyTo(o) } }
            }
        }
        paket.delete()
        for ((name, summe) in dateien) {
            if (pruefsumme(File(ziel, name)) != summe) throw GradleException("Gesichtserkennung: $name hat eine falsche Prüfsumme")
        }
    }
}
// Vor dem Bauen und ausdrücklich vor dem Zusammenstellen der Assets laden (sonst fehlen die Modelle im Paket)
tasks.configureEach {
    if (name == "preBuild" || (name.startsWith("merge") && name.endsWith("Assets"))) dependsOn(gesichtModelleLaden)
}

android {
    namespace = "de.nico.bildgalerie"
    compileSdk = 35

    defaultConfig {
        applicationId = "de.nico.bildgalerie"
        minSdk = 26
        targetSdk = 35
        versionCode = 27
        versionName = "1.15.0"
        // Nur 64-Bit-ARM (alle aktuellen Handys): hält die App trotz Erkennungs-Bibliothek kleiner
        ndk { abiFilters.add("arm64-v8a") }
    }

    // Modelle ungepackt ins Paket legen: dann kann die App sie direkt aus dem Paket lesen (kein zweites Exemplar)
    androidResources { noCompress.add("onnx") }
    sourceSets { getByName("main") { assets.srcDir(gesichtModelle) } }

    signingConfigs {
        getByName("debug") {
            storeFile = fixedKeystore
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    // Gesichtserkennung auf dem Handy (läuft komplett offline)
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.23.2")
}
