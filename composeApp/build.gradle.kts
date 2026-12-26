import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

compose.resources {
    packageOfResClass = "hag1987haaa.pebble.iron"
}

kotlin {
    androidTarget()
    
    sourceSets {
        commonMain.dependencies {
            implementation(project(":shared"))
            implementation(libs.androidx.lifecycle.viewmodel)
            implementation(libs.jetbrains.savedstate.compose)
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(libs.composeMaterialIconsExtended)
            implementation(compose.ui)
            implementation(compose.components.resources)
            implementation(libs.composeUiToolingPreview)
            implementation(libs.androidx.navigation)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.savedstate)
            implementation(libs.jetbrains.savedstate.compose)
            implementation(libs.androidx.appcompat)
            implementation(libs.androidx.core.ktx)
            implementation(libs.androidx.health.connect)
            implementation(libs.androidx.work.runtime.ktx)
            implementation(libs.kotlinx.coroutines.android)
            implementation("androidx.documentfile:documentfile:1.0.1")
            implementation(libs.osmdroid)
            implementation(libs.nordic.scanner)
            implementation(libs.nordic.ble)
            implementation(libs.nordic.ble.ktx)
            implementation(libs.pebblekit2)
            implementation(libs.pebblekit2.ui)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

android {
    @Suppress("ComposeModifierMissing")
    namespace = "hag1987haaa.pebble.iron"
    compileSdk = 36

    buildFeatures {
        buildConfig = true
    }

    val localProperties = Properties().apply {
        val localPropertiesFile = rootProject.file("local.properties")
        if (localPropertiesFile.exists()) {
            localPropertiesFile.inputStream().use { load(it) }
        }
    }
    val cartoApiKey = localProperties.getProperty("CARTO_API_KEY", "")

    defaultConfig {
        applicationId = "hag1987haaa.pebble.iron"
        minSdk = 26
        targetSdk = 36
        versionCode = 53
        versionName = "2.11.1"
        buildConfigField("String", "CARTO_API_KEY", "\"$cartoApiKey\"")
        
        // ネイティブライブラリ（SQLCipher等）のデバッグシンボルをAABに含める設定
        ndk {
            debugSymbolLevel = "FULL"
        }
    }
    
    // Optional: sign debug builds with a specific keystore (set DEBUG_KEYSTORE in local.properties)
    // so builds from another machine can update an already-installed debug APK.
    val debugKeystorePath = localProperties.getProperty("DEBUG_KEYSTORE")
    signingConfigs {
        getByName("debug") {
            if (debugKeystorePath != null) {
                storeFile = file(debugKeystorePath)
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_11)
        freeCompilerArgs.add("-Xskip-metadata-version-check")
    }
}
