import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val appName = "VedInsta"
val keystorePropertiesFile = rootProject.file("keystore.properties").takeIf { it.exists() }
    ?: project.file("keystore.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    FileInputStream(keystorePropertiesFile).use { keystoreProperties.load(it) }
}
val splitApks = !project.hasProperty("noSplits") && !gradle.startParameter.taskNames.any {
    it.contains("debug", ignoreCase = true)
}

android {
    namespace  = "com.devson.vedinsta"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.devson.vedinsta"
        minSdk = 26
        targetSdk = 37
        versionCode = 116
        versionName = "1.1.6"

        // =====================================================================
        // Extractor Engine (.dex) Release Version
        // Bump these values and push/merge to `main` to auto-release .dex
        // =====================================================================
        val engineVersionCode = 5
        val engineVersionName = "1.0.5"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("int", "BUNDLED_ENGINE_VERSION", engineVersionCode.toString())

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    // Signing
    signingConfigs {
        create("release") {
            if (keystorePropertiesFile.exists()) {
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
                val storePath = keystoreProperties.getProperty("storeFile") ?: ""
                val localFile = file(storePath)
                storeFile = if (localFile.exists()) localFile else rootProject.file(storePath)
                storePassword = keystoreProperties.getProperty("storePassword")
            } else {
                val keystorePath = System.getenv("KEYSTORE_PATH")
                if (keystorePath != null) {
                    storeFile     = file(keystorePath)
                    storePassword = System.getenv("KEYSTORE_PASSWORD") ?: ""
                    keyAlias      = System.getenv("KEY_ALIAS")         ?: ""
                    keyPassword   = System.getenv("KEY_PASSWORD")      ?: ""
                }
            }
        }
    }

    // Build Types
    buildTypes {
        release {
            isMinifyEnabled    = true
            isShrinkResources  = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val releaseSigning = signingConfigs.getByName("release")
            if (releaseSigning.storeFile != null && releaseSigning.storeFile?.exists() == true) {
                signingConfig = releaseSigning
            }
            resValue("string", "app_name", "VedInsta")
        }

        debug {
            isMinifyEnabled    = false
            isDebuggable       = true
            applicationIdSuffix = ".debug"
            versionNameSuffix  = "-debug"
            resValue("string", "app_name", "VedInsta Beta")
        }
        splits {
            abi {
                isEnable = splitApks
                reset()
                include("arm64-v8a", "armeabi-v7a")
                isUniversalApk = false
            }
        }
    }

    // Compile options
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        resValues = true
        buildConfig = true
    }

    // Packaging - strip unused licence/metadata files to reduce APK size
    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
                "**/kotlin/**",
                "**/*.kotlin_metadata",
                "**/*.version",
                "**/kotlin-tooling-metadata.json"
            )
        }
        jniLibs.useLegacyPackaging = false
    }

    ndkVersion = "27.0.12077973"
}

composeCompiler {
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose_stability_config.conf"))
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        freeCompilerArgs.addAll(
            "-opt-in=kotlin.RequiresOptIn",
            "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi",
            "-opt-in=androidx.compose.animation.ExperimentalAnimationApi",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3ExpressiveApi"
        )
    }
}

androidComponents {
    onVariants { variant ->
        val vName = variant.outputs.firstOrNull()?.versionName?.getOrElse("1.1.5") ?: "1.1.5"
        variant.outputs.forEach { output ->
            val abiName = output.filters
                .find { it.filterType == com.android.build.api.variant.FilterConfiguration.FilterType.ABI }
                ?.identifier ?: "universal"
            if (output is com.android.build.api.variant.impl.VariantOutputImpl) {
                output.outputFileName.set("$appName-v$vName-$abiName-${variant.buildType}.apk")
            }
        }
    }
}

// Dependencies
dependencies {
    // --- Core & Extractor Modules ---
    implementation(project(":core:media-contract"))
    implementation(project(":core:native-engine"))
    implementation(project(":extractor:facebook"))

    // --- AndroidX Core ---
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.documentfile)

    // --- Lifecycle ---
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.livedata.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)

    // --- Jetpack Compose (BOM aligns all Compose versions) ---
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.runtime.livedata)
    implementation(libs.androidx.graphics.shapes)   // LoadingIndicator morphing polygons
    implementation(libs.androidx.navigation.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // Room Database
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // WorkManager
    implementation(libs.androidx.work.runtime.ktx)

    // Security (EncryptedSharedPreferences)
    implementation(libs.androidx.security.crypto)

    // App Startup
    implementation(libs.androidx.startup.runtime)

    // Material Components (provides XML Theme.Material3.* for Activity window setup)
    implementation(libs.material.components)

    // Coil (image + video thumbnails + Compose)
    implementation(libs.coil)
    implementation(libs.coil.video)
    implementation(libs.coil.compose)

    // Networking
    implementation(libs.okhttp)
    implementation(libs.gson)
    implementation(libs.jsoup)
    debugImplementation(libs.okhttp.logging)   // only in debug builds

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)

    // Testing
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}