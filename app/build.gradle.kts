import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing key lives OUTSIDE the repo. Lookup order:
//   1. -Ptinypro.keystore=/path/to/tinypro-keystore.properties
//   2. env TINYPRO_KEYSTORE_PROPERTIES
//   3. ~/.android-keys/tinypro-keystore.properties
// Without it, release builds fall back to the debug key (see docs/BUILD.md).
val keystorePropsFile: File = (findProperty("tinypro.keystore") as String?
    ?: System.getenv("TINYPRO_KEYSTORE_PROPERTIES")
    ?: "${System.getProperty("user.home")}/.android-keys/tinypro-keystore.properties").let(::file)
val keystoreProps = Properties().apply {
    if (keystorePropsFile.isFile) keystorePropsFile.inputStream().use(::load)
}

android {
    namespace = "dev.janis.tinypro"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.janis.tinypro"
        minSdk = 26
        targetSdk = 36
        versionCode = 3
        versionName = "1.1"
    }
    signingConfigs {
        if (keystoreProps.isNotEmpty()) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        } else {
            logger.warn("TinyPro: no release keystore at $keystorePropsFile - release APK is left UNSIGNED")
        }
    }
    buildTypes {
        debug {
            // Installs next to the release app (used for store screenshots: see docs/FDROID.md).
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Unsigned without the key: F-Droid builds and signs release APKs itself.
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    // F-Droid: no Google-encrypted dependency metadata block in the APK/AAB.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2025.06.01")
    implementation(bom)
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
}
