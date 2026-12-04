import java.security.KeyStore
import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Fester Signierschlüssel: So lässt sich jede neue Version als UPDATE installieren
// (ohne Deinstallieren – der Fortschritt in der App bleibt erhalten).
val fixedKeystore: File = layout.buildDirectory.file("fixed-debug.keystore").get().asFile
val keystoreB64: File = file("debug-keystore.b64")
val keystoreOk: Boolean = try {
    fixedKeystore.parentFile.mkdirs()
    fixedKeystore.writeBytes(Base64.getMimeDecoder().decode(keystoreB64.readText().trim()))
    KeyStore.getInstance("JKS").apply {
        fixedKeystore.inputStream().use { load(it, "android".toCharArray()) }
    }
    true
} catch (e: Exception) {
    println("WARNUNG: fester Signierschlüssel nicht nutzbar (${e.message}) – Standard-Schlüssel wird verwendet")
    false
}

android {
    namespace = "de.nico.bildsortierer"
    compileSdk = 35

    defaultConfig {
        applicationId = "de.nico.bildsortierer"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "1.2"
    }

    if (keystoreOk) {
        signingConfigs {
            getByName("debug") {
                storeFile = fixedKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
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
    // Offline-Modelle, die fest in der App stecken (kein Download, kein Internet)
    implementation("com.google.mlkit:image-labeling:17.0.9")
    implementation("com.google.mlkit:face-detection:16.1.7")
    implementation("com.google.android.gms:play-services-tasks:18.2.0")
    // Für die Personen-Erkennung (Gesichtsmodell lädst du selbst in der App)
    implementation("org.tensorflow:tensorflow-lite:2.16.1")
}
