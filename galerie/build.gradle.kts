import java.security.KeyStore
import java.util.Base64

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

android {
    namespace = "de.nico.bildgalerie"
    compileSdk = 35

    defaultConfig {
        applicationId = "de.nico.bildgalerie"
        minSdk = 26
        targetSdk = 35
        versionCode = 20
        versionName = "1.11.3"
    }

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
}
