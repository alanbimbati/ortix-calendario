import java.util.Properties

plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.kotlin.compose)
}

// Chiave e password stanno fuori dal repo: ~/.android/ortix-calendario-release.properties
val signing = Properties().apply {
    val f = file(System.getProperty("user.home") + "/.android/ortix-calendario-release.properties")
    if (f.exists()) f.inputStream().use(::load)
}

android {
    namespace = "it.ortix.calendario"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "it.ortix.calendario"
        minSdk = 25
        targetSdk = 36
        versionCode = 11
        versionName = "0.7.0"
    }
    signingConfigs {
        if (!signing.isEmpty) create("release") {
            storeFile = file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }
    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }
    // java.time esiste da Android 8: su Android 7 lo porta la libreria di desugaring.
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17; isCoreLibraryDesugaringEnabled = true }
    buildFeatures { compose = true; buildConfig = true }
    // Blocco di metadati cifrato per Google Play: qui non serve.
    dependenciesInfo { includeInApk = false; includeInBundle = false }
    packaging { resources.excludes += setOf("META-INF/*.version", "META-INF/LICENSE*", "META-INF/AL2.0", "META-INF/LGPL2.1", "DebugProbesKt.bin") }
    testOptions { unitTests { isIncludeAndroidResources = true; all { it.maxHeapSize = "1500m"; it.maxParallelForks = 3 } } }
    lint { disable += setOf("HardcodedText", "SetTextI18n") }
}

dependencies {
    implementation(project(":core"))
    coreLibraryDesugaring(libs.desugar)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.activity.compose)
    implementation(libs.androidx.core)
    implementation(libs.lifecycle.compose)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.work)
    implementation(libs.glance)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.test)
    debugImplementation(libs.compose.test.manifest)
}
