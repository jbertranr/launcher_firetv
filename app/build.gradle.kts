plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// La versió surt de versio.txt (una línia, p. ex. 0.1). El número de compilació
// el posa GitHub Actions (variable NUM_COMPILACIO); en local val 1.
val versioNom = rootProject.file("versio.txt").readText().trim()
val versioCodi = (System.getenv("NUM_COMPILACIO") ?: "1").toInt()

android {
    namespace = "cat.llar.launcher"
    compileSdk = 34

    defaultConfig {
        applicationId = "cat.llar.launcher"
        minSdk = 22
        targetSdk = 28 // Fire OS 7 (Android 9)
        versionCode = versioCodi
        versionName = versioNom
    }

    signingConfigs {
        create("propia") {
            // Clau pròpia del projecte. Si hi ha el secret a GitHub, mana el secret.
            val fitxer = System.getenv("CLAU_FITXER") ?: rootProject.file("signatura/launcher.jks").path
            storeFile = file(fitxer)
            storePassword = System.getenv("CLAU_CONTRASENYA") ?: "launcher-cuina"
            keyAlias = System.getenv("CLAU_ALIES") ?: "launcher"
            keyPassword = System.getenv("CLAU_CONTRASENYA") ?: "launcher-cuina"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("propia")
        }
        debug {
            signingConfig = signingConfigs.getByName("propia")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        checkReleaseBuilds = false
        disable += "ExpiredTargetSdkVersion"
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // WebSocket per parlar amb la tele LG (rajola Antena)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Codi QR de la còpia al mòbil
    implementation("com.google.zxing:core:3.5.3")
    // Proves: reproductor propi de canals (tria la sortida de so)
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
}
