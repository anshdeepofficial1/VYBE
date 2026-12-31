// SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
// SPDX-License-Identifier: GPL-3.0-or-later

import java.io.File
import java.util.Properties
import com.android.build.api.variant.FilterConfiguration

val localProperties = Properties().also { props ->
    val f = rootProject.file("local.properties")
    if (f.exists()) props.load(f.inputStream())
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    // Note: androidx.baselineprofile plugin is NOT applied here because it is
    // incompatible with AGP 9.x. AGP 8.3+ includes native baseline profile
    // support via com.android.application; the baselineProfile() dep below and
    // the baseline-prof.txt file are sufficient.
    id("kotlin-parcelize")
//    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "chromahub.rhythm.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.vybe.musicplayer"
        minSdk = 26
        targetSdk = 37
        
        val overrideVersionCode = project.findProperty("versionCodeOverride")?.toString()?.toIntOrNull()
        val overrideVersionName = project.findProperty("versionNameOverride")?.toString()
        versionCode = overrideVersionCode ?: 20007
        versionName = overrideVersionName ?: "2.0.7"

        val overrideReleaseDate = project.findProperty("releaseDateOverride")?.toString()
        buildConfigField("String", "RELEASE_DATE", "\"${overrideReleaseDate ?: "2026-11-01"}\"")

        val isNightly = project.findProperty("nightly")?.toString() == "true"
        buildConfigField("boolean", "IS_NIGHTLY", isNightly.toString())

        // VYBE-managed Echo-compatible audio services. End users never configure or host these;
        // the app owner supplies production endpoints through CI/local properties. Echo's public
        // *.echomusic.fun URLs are documentation pages, not shared streaming APIs, so deliberately
        // keep the defaults empty rather than presenting an unavailable service as HiFi-ready.
        val legacyAudioServiceUrl = System.getenv("VYBE_AUDIO_SERVICE_URL")
            ?: localProperties.getProperty("VYBE_AUDIO_SERVICE_URL")
            ?: project.findProperty("VYBE_AUDIO_SERVICE_URL")?.toString()
        val vybeHighQualityAudioServiceUrl = System.getenv("VYBE_HIGH_QUALITY_AUDIO_SERVICE_URL")
            ?: localProperties.getProperty("VYBE_HIGH_QUALITY_AUDIO_SERVICE_URL")
            ?: project.findProperty("VYBE_HIGH_QUALITY_AUDIO_SERVICE_URL")?.toString()
            ?: legacyAudioServiceUrl
            ?: ""
        val vybeLosslessAudioServiceUrl = System.getenv("VYBE_LOSSLESS_AUDIO_SERVICE_URL")
            ?: localProperties.getProperty("VYBE_LOSSLESS_AUDIO_SERVICE_URL")
            ?: project.findProperty("VYBE_LOSSLESS_AUDIO_SERVICE_URL")?.toString()
            ?: legacyAudioServiceUrl
            ?: ""
        val vybeAudioServiceUrl = legacyAudioServiceUrl.orEmpty()
        val escapedAudioServiceUrl = vybeAudioServiceUrl.replace("\\", "\\\\").replace("\"", "\\\"")
        val escapedHighQualityAudioServiceUrl = vybeHighQualityAudioServiceUrl.replace("\\", "\\\\").replace("\"", "\\\"")
        val escapedLosslessAudioServiceUrl = vybeLosslessAudioServiceUrl.replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", "VYBE_AUDIO_SERVICE_URL", "\"$escapedAudioServiceUrl\"")
        buildConfigField("String", "VYBE_HIGH_QUALITY_AUDIO_SERVICE_URL", "\"$escapedHighQualityAudioServiceUrl\"")
        buildConfigField("String", "VYBE_LOSSLESS_AUDIO_SERVICE_URL", "\"$escapedLosslessAudioServiceUrl\"")

        // Direct Qobuz playback requires one authorized credential triple. Keep release values
        // outside source control; a token only works with the exact app id/secret that minted it.
        // User-connected credentials stored in AppSettings take priority at runtime.
        fun privateBuildValue(name: String): String = System.getenv(name)
            ?: localProperties.getProperty(name)
            ?: project.findProperty(name)?.toString()
            ?: ""
        fun escapedBuildValue(value: String): String = value.replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", "QOBUZ_APP_ID", "\"${escapedBuildValue(privateBuildValue("QOBUZ_APP_ID"))}\"")
        buildConfigField("String", "QOBUZ_APP_SECRET", "\"${escapedBuildValue(privateBuildValue("QOBUZ_APP_SECRET"))}\"")
        buildConfigField("String", "QOBUZ_USER_AUTH_TOKEN", "\"${escapedBuildValue(privateBuildValue("QOBUZ_USER_AUTH_TOKEN"))}\"")

        // Production song recognition. Prefer a VYBE-owned AudD-compatible proxy so the paid
        // provider credential is not shipped in the APK. AUDD_API_TOKEN remains available for
        // private/test builds where no proxy has been deployed yet.
        val recognitionApiUrl = System.getenv("VYBE_RECOGNITION_API_URL")
            ?: localProperties.getProperty("VYBE_RECOGNITION_API_URL")
            ?: project.findProperty("VYBE_RECOGNITION_API_URL")?.toString()
            ?: "https://api.audd.io/"
        val auddApiToken = System.getenv("AUDD_API_TOKEN")
            ?: localProperties.getProperty("AUDD_API_TOKEN")
            ?: project.findProperty("AUDD_API_TOKEN")?.toString()
            ?: ""
        val escapedRecognitionApiUrl = recognitionApiUrl.replace("\\", "\\\\").replace("\"", "\\\"")
        val escapedAuddApiToken = auddApiToken.replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", "VYBE_RECOGNITION_API_URL", "\"$escapedRecognitionApiUrl\"")
        buildConfigField("String", "AUDD_API_TOKEN", "\"$escapedAuddApiToken\"")

        // Apple Music: fallback token from environment variable (GitHub secrets), local.properties, or fallback
        val appleMusicToken = System.getenv("APPLE_MUSIC_FALLBACK_TOKEN")
            ?: localProperties.getProperty("APPLE_MUSIC_FALLBACK_TOKEN")
            ?: "eyJ0eXAiOiJKV1QiLCJhbGciOiJFUzI1NiIsImtpZCI6IldlYlBsYXlLaWQifQ.eyJpc3MiOiJBTVBXZWJQbGF5IiwiaWF0IjoxNzgxMDMyODU1LCJleHAiOjE3ODQwNTY4NTUsInJvb3RfaHR0cHNfb3JpZ2luIjpbImFwcGxlLmNvbSJdfQ.fiMFcJWkfSlxKP9NVA0UW9CbItD1Rge0SISuepz203XcpU762OqdCpU9M-YkmtKkjRmaIWtjsfGgqZPrlMonpA"
        buildConfigField("String", "APPLE_MUSIC_FALLBACK_TOKEN", "\"$appleMusicToken\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    // Product flavors for different distribution channels
    flavorDimensions += "distribution"
    
    productFlavors {
        create("fdroid") {
            dimension = "distribution"
            applicationId = "com.vybe.musicplayer"
            
            // F-Droid build: Enable all features (FOSS ethos)
            buildConfigField("boolean", "ENABLE_YOUTUBE_MUSIC", "true")
            buildConfigField("boolean", "ENABLE_LYRICALLY_API", "true")
            buildConfigField("boolean", "ENABLE_DEEZER", "true")
            buildConfigField("boolean", "ENABLE_LRCLIB", "true")
            buildConfigField("boolean", "ENABLE_BETTERLYRICS", "true")
            buildConfigField("boolean", "ENABLE_SPOTIFY_SEARCH", "true")
            buildConfigField("boolean", "ENABLE_WIKIPEDIA", "true")
            buildConfigField("String", "FLAVOR", "\"fdroid\"")
            
            versionNameSuffix = "-fdroid"
        }
        
        create("github") {
            dimension = "distribution"
            applicationId = "com.vybe.musicplayer"
            
            // GitHub releases: Enable all features (same as F-Droid)
            buildConfigField("boolean", "ENABLE_YOUTUBE_MUSIC", "true")
            buildConfigField("boolean", "ENABLE_LYRICALLY_API", "true")
            buildConfigField("boolean", "ENABLE_DEEZER", "true")
            buildConfigField("boolean", "ENABLE_LRCLIB", "true")
            buildConfigField("boolean", "ENABLE_BETTERLYRICS", "true")
            buildConfigField("boolean", "ENABLE_SPOTIFY_SEARCH", "true")
            buildConfigField("boolean", "ENABLE_WIKIPEDIA", "true")
            buildConfigField("String", "FLAVOR", "\"github\"")
            
            versionNameSuffix = ""
        }
    }

    val signingProperties = getProperties(".config/keystore.properties")
        ?: getProperties("keystore.properties")
    val releaseSigning = if (signingProperties != null) {
        val sFilePath = signingProperties.getProperty("storeFile") ?: signingProperties.getProperty("store_file") ?: ""
        val sPassword = signingProperties.getProperty("storePassword") ?: signingProperties.getProperty("store_password") ?: ""
        val kAlias = signingProperties.getProperty("keyAlias") ?: signingProperties.getProperty("key_alias") ?: ""
        val kPassword = signingProperties.getProperty("keyPassword") ?: signingProperties.getProperty("key_password") ?: ""
        val storeFileResolved = if (File(sFilePath).isAbsolute) {
            File(sFilePath)
        } else {
            rootProject.file(sFilePath)
        }

        signingConfigs.create("release") {
            keyAlias = kAlias
            keyPassword = kPassword
            storePassword = sPassword
            storeFile = storeFileResolved
            if (sFilePath.endsWith(".p12", ignoreCase = true)) {
                storeType = "PKCS12"
            }
        }
    } else {
        signingConfigs.getByName("debug")
    }

    defaultConfig {
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = releaseSigning
//            ndk {
//                debugSymbolLevel = "SYMBOL_TABLE"
//            }
            // Reproducible builds: disable build timestamp
            if (System.getenv("CI") == "true" || System.getenv("BUILD_REPRODUCIBLE") == "true") {
                // Use a fixed timestamp for reproducible builds  
                tasks.configureEach {
                    // Disable timestamps in bundle reports for reproducible builds
                    if (name.contains("BundleReport", ignoreCase = true)) {
                        enabled = false
                    }
                }
            }
        }
        debug {
            applicationIdSuffix = ""
            versionNameSuffix = ""
            //isMinifyEnabled = false
            //isDebuggable = true
            signingConfig = releaseSigning
        }
        // Required by the macrobenchmark module for baseline profile generation.
        // Mirrors release (fully minified + signed) so the profile reflects production.
        create("benchmark") {
            initWith(buildTypes.getByName("release"))
            signingConfig = releaseSigning
            matchingFallbacks += listOf("release")
            isDebuggable = false
        }
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
            freeCompilerArgs.addAll(
                "-opt-in=androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
                "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api"
            )
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }

    dependenciesInfo {
        // Disables dependency metadata when building APKs (for IzzyOnDroid/F-Droid)
        includeInApk = false
        // Disables dependency metadata when building Android App Bundles
        includeInBundle = false
    }

    packaging {
        resources {
            merges += "/META-INF/INDEX.LIST"
            merges += "**/io.netty.versions.properties"
        }
    }

    // ABI splits: create smaller per-architecture APKs (reduces size by ~5–10 MB each)
    splits {
        abi {
            isEnable = false
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            isUniversalApk = true // also keep a universal APK for IzzyOnDroid/F-Droid
        }
    }

    lint {
        abortOnError = true
        disable.addAll(
            listOf(
                "MissingTranslation",
                "UnsafeOptInUsageError",
                "NonObservableLocale",
                "StateFlowValueCalledInComposition",
                "LocalContextGetResourceValueCall",
                "UnusedMaterial3ScaffoldPaddingParameter"
            )
        )
    }

}

androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            val abiSuffix = output.filters
                .find { it.filterType == FilterConfiguration.FilterType.ABI }
                ?.identifier
                ?.let { "-$it" }
                ?: ""

            val version = android.defaultConfig.versionName
            val fileName = when {
                variant.name == "githubRelease" && abiSuffix.isEmpty() -> "VYBE-v$version.apk"
                variant.name == "githubRelease" -> "VYBE-v$version$abiSuffix.apk"
                variant.name == "fdroidRelease" && abiSuffix.isEmpty() -> "VYBE-v$version-fdroid.apk"
                variant.name == "fdroidRelease" -> "VYBE-v$version-fdroid$abiSuffix.apk"
                else -> "VYBE-v$version-${variant.name}$abiSuffix.apk"
            }
            output.outputFileName.set(fileName)
        }
    }
}

dependencies {
    // YouTube Music / InnerTube provider (vendored from InterTune, GPL-3.0-or-later)
    implementation(project(":innertube"))
    // InnerTube's public API exposes ktor's HttpResponse in its Result types.
    implementation(libs.ktor.client.core)
    implementation(libs.androidx.compose.ui.unit)
    // Desugaring library
    coreLibraryDesugaring(libs.androidx.desugar.jdk.libs)

    // Core Android dependencies
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.core)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)
    
    // Compose dependencies
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    
    // Material 3 dependencies
    implementation(libs.androidx.material3.android)
    implementation(libs.androidx.material3.window.size)
    implementation(libs.androidx.window)
    implementation(libs.com.google.android.material)

    // Media3 dependencies
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.dash)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.exoplayer.midi)
    implementation(libs.org.jellyfin.media3.ffmpeg.decoder)
    
    // Icons - Material Symbols variable font (res/font/material_symbols_outlined.ttf)
    // Replaces the deprecated material-icons-extended library for faster build times
    implementation(libs.androidx.palette.ktx)
    
    // Glance for modern widgets
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)
    
    // Physics-based animations
    implementation(libs.androidx.compose.animation)
    //noinspection GradleDependency
    implementation(libs.androidx.compose.animation.graphics)
    implementation(libs.androidx.compose.animation.core)
    implementation(libs.reorderables)
    
    // Navigation
    implementation(libs.androidx.navigation.compose)
    
    // Permissions
    implementation(libs.com.google.accompanist.accompanist.permissions)
    
    // Fragment
    implementation(libs.androidx.fragment.ktx)
    
    // MediaRouter for Android media output switching
    implementation(libs.androidx.mediarouter)
    
    // Coil for image loading
    implementation(libs.io.coil.kt.coil.compose)
    
    // Audio metadata editing
    implementation(libs.net.jthink.jaudiotagger)
    implementation(libs.taglib)
    
    // Network
    implementation(libs.com.squareup.retrofit2.retrofit)
    implementation(libs.com.squareup.retrofit2.converter.gson)
    implementation(libs.com.squareup.okhttp3.okhttp)
    implementation(libs.com.squareup.okhttp3.logging.interceptor)
    implementation(libs.com.google.code.gson.gson)
//    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")
//    implementation("com.jakewharton.retrofit:retrofit2-kotlinx-serialization-converter:1.0.0")

    // Coroutines for async operations
    implementation(libs.org.jetbrains.kotlinx.coroutines.core)
    implementation(libs.org.jetbrains.kotlinx.coroutines.android)
    implementation(libs.androidx.foundation.layout)
    
    // WorkManager for background tasks
    implementation(libs.androidx.work.runtime.ktx)
    
    // Room database
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.room.paging)
    ksp(libs.androidx.room.compiler)

    // Jetpack Paging 3
    implementation(libs.androidx.paging.runtime.ktx)
    implementation(libs.androidx.paging.compose)

    // Baseline Profile – installer ensures the .prof asset is loaded into ART on first launch.
    // AGP 9.x natively picks up app/src/main/baseline-prof/baseline-prof.txt without any
    // additional plugin wiring; the baselineProfile() configuration is not available without
    // the standalone plugin (which is AGP 8.x only).
    implementation(libs.androidx.profileinstaller)

    // Testing
    testImplementation(libs.junit)
    testImplementation(libs.com.squareup.okhttp3.mockwebserver3)
    // Real org.json for JVM tests; android.jar only has stubs.
    testImplementation(libs.org.json)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
    
    // LeakCanary for memory leak detection (debug builds only)
    // LeakCanary removed
}

composeCompiler {
    includeComposeMappingFile.set(false)
}

fun getProperties(fileName: String): Properties? {
    val file = rootProject.file(fileName)
    return if (file.exists()) {
        Properties().also { properties ->
            file.inputStream().use { properties.load(it) }
        }
    } else null
}

fun Properties.property(key: String) =
    this.getProperty(key) ?: "$key missing"
