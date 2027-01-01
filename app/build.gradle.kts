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
        versionCode = 30        // für jede neue Fassung erhöhen, sonst lehnt das Handy sie ab
        versionName = "0.30"
        externalNativeBuild { cmake { arguments += listOf("-DANDROID_STL=c++_shared", "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON") } }
        manifestPlaceholders["name"] = "@string/app_name"
        // Gehört zu stimme_entfernen.onnx: so viel dB muss es beim Prüfen schaffen, und eine Nummer, die mit jedem neuen Netz steigt
        // (alte Prüfergebnisse gelten dann nicht mehr).
        buildConfigField("float", "WORKS_WELL", "4f")
        buildConfigField("int", "NETWORK", "8")
        buildConfigField("boolean", "SHOW_TIMER", "false")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // arm64 für Handys, x86_64 für den Emulator. Ältere 32-Bit-Handys: "armeabi-v7a" ergänzen.
        ndk { abiFilters += if (project.hasProperty("nurHandy")) listOf("arm64-v8a") else listOf("arm64-v8a", "x86_64") }
    }
    buildTypes {
        debug { applicationIdSuffix = ".lokal" }
        release {
            vcsInfo.include = false
            if (signingFile.exists()) {
                val details = Properties().apply { signingFile.inputStream().use { load(it) } }
                signingConfig = signingConfigs.create("release") {
                    storeFile = signingFile.resolveSibling(details.getProperty("datei"))
                    storePassword = details.getProperty("passwort")
                    keyAlias = details.getProperty("name")
                    keyPassword = details.getProperty("passwort")
                }
            } else if (project.hasProperty("offiziell")) {
                // So baut f-droid.org: richtige App-ID, aber ohne Unterschrift. Ist das Ergebnis gleich, übernehmen sie unsere Unterschrift.
                signingConfig = null
            } else {
                // Ohne den echten Schlüssel: nur zum Ausprobieren, eigene ID, damit es F-Droid nicht in die Quere kommt.
                applicationIdSuffix = ".lokal"
                manifestPlaceholders["name"] = "Tabletop Versuch"  // damit man die beiden auf dem Handy unterscheiden kann
                signingConfig = signingConfigs.getByName("debug")
            }
        }
        // Zweite App neben der normalen, um Neues auszuprobieren: eigener Name in src/versuch; ein anderes Netz kommt nach src/versuch/assets.
        create("versuch") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            // „daneben“ bleibt: Unter dieser ID ist Tabletop Everything schon auf den Handys.
            applicationIdSuffix = if (signingFile.exists()) ".versuch" else ".versuch.lokal.daneben"
            manifestPlaceholders["name"] = "@string/app_name"
            buildConfigField("boolean", "SHOW_TIMER", "true")  // zeigt, wie lange das Netz ohne Neustart läuft
        }
    }
    buildFeatures { prefab = true; buildConfig = true }
    // Beides stünde sonst im APK und machte es auf jedem Rechner anders: die verschlüsselte Liste der Bausteine für Google und der Git-Stand.
    dependenciesInfo { includeInApk = false; includeInBundle = false }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.31.5" } }
    if (project.hasProperty("releaseTesten")) testBuildType = "release"
    if (project.hasProperty("versuchTesten")) testBuildType = "versuch"
    androidResources {
        noCompress += listOf("onnx", "bin")
        // Eine Bibliothek bringt Dutzende weitere Sprachen mit; Android hielte sie sonst für Sprachen dieser App.
        localeFilters += listOf("en", "de", "fr", "ar", "fa", "sw", "zh")
        generateLocaleConfig = true  // Ab Android 13 lässt sich die Sprache der App in den Einstellungen wählen.
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// Eigene Zählung der Versuchs-App: für jeden neuen Versuch erhöhen.
val experiment = 25
androidComponents {
    onVariants(selector().withBuildType("versuch")) { variant ->
        variant.outputs.forEach { it.versionCode.set(experiment); it.versionName.set("$experiment") }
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
