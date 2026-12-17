import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Release-Signing wird NICHT im Repo abgelegt, siehe Nachrichten/Galerie/AppStore/Dateimanager
// für das gleiche Muster: Werte kommen aus Umgebungsvariablen oder einer lokalen
// keystore.properties-Datei.
val keystorePropertiesFile = rootProject.file("app/keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

fun releaseSigningValue(key: String): String? =
    System.getenv(key)?.takeIf { it.isNotBlank() }
        ?: keystoreProperties.getProperty(key)?.takeIf { it.isNotBlank() }

val releaseStorePath = releaseSigningValue("BETRACHTER_KEYSTORE_PATH")
val releaseStorePassword = releaseSigningValue("BETRACHTER_KEYSTORE_PASSWORD")
val releaseKeyAlias = releaseSigningValue("BETRACHTER_KEY_ALIAS")
val releaseKeyPassword = releaseSigningValue("BETRACHTER_KEY_PASSWORD")
val hasReleaseSigningSecrets = listOf(
    releaseStorePath,
    releaseStorePassword,
    releaseKeyAlias,
    releaseKeyPassword
).all { !it.isNullOrBlank() }

android {
    namespace = "de.ble1st.betrachter"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "de.ble1st.betrachter"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    if (hasReleaseSigningSecrets) {
        signingConfigs {
            create("release") {
                storeFile = file(releaseStorePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            optimization {
                enable = true
            }
            // Kein stiller Rückfall auf den Debug-Schlüssel mehr: ein damit signiertes Release wäre
            // entweder nicht als Update installierbar oder machte den Debug-Key zur App-Identität.
            // Fehlende Secrets brechen deshalb jeden Release-Build ab (siehe taskGraph unten).
            signingConfig = if (hasReleaseSigningSecrets) signingConfigs.getByName("release") else null
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// Nur Tasks, die ein Release-Paket erzeugen, brauchen die Signing-Secrets – Debug-Builds, Lint
// und Unit-Tests (auch testReleaseUnitTest) laufen weiterhin ohne.
val releasePackagingTask = Regex("^(assemble|bundle|package|sign|install).*Release.*")
gradle.taskGraph.whenReady {
    val wantsRelease = allTasks.any { it.project == project && releasePackagingTask.matches(it.name) }
    if (wantsRelease && !hasReleaseSigningSecrets) {
        throw GradleException(
            "Release-Build ohne Signing-Secrets: BETRACHTER_KEYSTORE_PATH, BETRACHTER_KEYSTORE_PASSWORD, " +
                "BETRACHTER_KEY_ALIAS und BETRACHTER_KEY_PASSWORD per Umgebungsvariable oder app/keystore.properties setzen."
        )
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)

    debugImplementation(libs.androidx.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.json)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}

// Lizenzen: LICENSE und THIRD-PARTY-NOTICES.md aus dem Repo-Wurzelverzeichnis als
// App-Assets bereitstellen (eine einzige Quelle im Repo); der Lizenzbildschirm
// unter Einstellungen zeigt sie an.
val lizenzVerzeichnis = layout.buildDirectory.dir("generated/lizenzen")
val kopiereLizenzen = tasks.register<Copy>("kopiereLizenzen") {
    from(rootProject.rootDir) {
        include("LICENSE", "THIRD-PARTY-NOTICES.md")
    }
    into(lizenzVerzeichnis)
}

android {
    sourceSets.getByName("main") {
        assets.srcDir(lizenzVerzeichnis.get())
    }
}

tasks.named("preBuild") {
    dependsOn(kopiereLizenzen)
}
