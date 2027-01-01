import java.util.Properties

plugins {
    id("com.android.application")
}

// Liegt absichtlich außerhalb des Repos, siehe fdroid/schluessel_anlegen.sh.
val signingFile = rootProject.file("../hoerhilfe-android-schluessel/signatur.properties")

android {
    namespace = "playground.hoerhilfe"
    compileSdk = 37
    ndkVersion = "27.3.13750724"  // auf den Rechnern von GitHub schon vorhanden

    defaultConfig {
        applicationId = "io.github.noobsquirr3l.hoerhilfe"
        minSdk = 26
        targetSdk = 36
        versionCode = 17        // für jede neue Fassung erhöhen, sonst lehnt das Handy sie ab
        versionName = "0.17-versuch1"
        externalNativeBuild { cmake { arguments += listOf("-DANDROID_STL=c++_shared", "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON") } }
        manifestPlaceholders["name"] = "@string/app_name"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // arm64 für Handys, x86_64 für den Emulator. Ältere 32-Bit-Handys: "armeabi-v7a" ergänzen.
        ndk { abiFilters += if (project.hasProperty("nurHandy")) listOf("arm64-v8a") else listOf("arm64-v8a", "x86_64") }
    }
    buildTypes {
        debug { applicationIdSuffix = ".lokal" }
        release {
            if (signingFile.exists()) {
                val details = Properties().apply { signingFile.inputStream().use { load(it) } }
                signingConfig = signingConfigs.create("release") {
                    storeFile = signingFile.resolveSibling(details.getProperty("datei"))
                    storePassword = details.getProperty("passwort")
                    keyAlias = details.getProperty("name")
                    keyPassword = details.getProperty("passwort")
                }
            } else {
                // Ohne den echten Schlüssel: nur zum Ausprobieren, eigene ID, damit es F-Droid nicht in die Quere kommt.
                applicationIdSuffix = ".lokal"
                manifestPlaceholders["name"] = "Tabletop Versuch"  // damit man die beiden auf dem Handy unterscheiden kann
                signingConfig = signingConfigs.getByName("debug")
            }
        }
    }
    buildFeatures { prefab = true }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.31.5" } }
    if (project.hasProperty("releaseTesten")) testBuildType = "release"
    androidResources {
        noCompress += "onnx"
        // Eine Bibliothek bringt Dutzende weitere Sprachen mit; Android hielte sie sonst für Sprachen dieser App.
        localeFilters += listOf("en", "de", "fr", "ar", "fa", "sw", "zh")
        generateLocaleConfig = true  // Ab Android 13 lässt sich die Sprache der App in den Einstellungen wählen.
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("io.github.kaleyravideo:android-deepfilternet:0.0.8")
    // Braucht die Bibliothek beim Laden, nennt es aber nicht als Abhängigkeit.
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.0")
    // Rechnet das Netz für die Stimmerkennung. Nicht auf 1.32 anheben: Das meldet Nutzungsdaten an Microsoft.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.23.2")
    implementation("com.google.oboe:oboe:1.11.2")
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.23.2")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
