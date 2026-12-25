plugins {
    id("com.android.application")
    // AGP 9 supplies Kotlin support directly; the Kotlin Android plugin is
    // no longer applied here. The Compose compiler plugin remains explicit.
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// Room schema history is exported to app/schemas for migration verification.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// Java 17 toolchain (also drives the Kotlin JVM target).
kotlin {
    jvmToolchain(17)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

android {
    namespace = "com.ios27.appstore"
    compileSdk = 37
    // Only 34.0.0 and 36.0.0 are installed locally; AGP 8.7.3's implicit
    // default (35.0.0) would otherwise trigger a missing build-tools error.
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.ios27.appstore"
        minSdk = 26
        targetSdk = 37
        versionCode = 300
        versionName = "3.0.0"
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            // Non-debuggable AOT-optimized R8 release build signed with the debug
            // keystore so app-release.apk installs directly on devices for full
            // 120Hz fluidity with full reflection/Protobuf/AIDL keep protection.
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        aidl = true
        buildConfig = true
    }

    composeCompiler {
        // StrongSkipping, IntrinsicRemember, and OptimizeNonSkippingGroups are all enabled
        // by default in Kotlin 2.4.21's Compose compiler plugin.
        includeSourceInformation.set(false)
    }

    packaging {
        resources {
            excludes += setOf(
                // Avoid duplicate/invalid signature and metadata files from AARs/JARs.
                "META-INF/DEPENDENCIES",
                "META-INF/INDEX.LIST",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/LICENSE*",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/NOTICE*",
                "META-INF/*.kotlin_module",
                "META-INF/versions/**",
                // Guard against any transitive dependency reintroducing Xposed module descriptors.
                "META-INF/xposed/**",
                "xposed/**",
                "assets/xposed_init"
            )
        }
    }
}

dependencies {
    // Compose (versions from BOM)
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material:material-icons-extended")
    // Explicit animation artifact (version from the Compose BOM) for shared transitions.
    implementation("androidx.compose.animation:animation")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // Activity / lifecycle / navigation
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.10.0")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.window:window:1.3.0")

    // Images
    implementation("io.coil-kt:coil-compose:2.6.0")

    // Native promo video playback (Media3 ExoPlayer + HLS)
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")

    // Offline ML Kit Text Recognition for rejecting text-heavy Play promo banners
    implementation("com.google.mlkit:text-recognition:16.0.1")

    // Kyant0 Backdrop — true optical refraction / magnification / RGB dispersion.
    implementation("io.github.kyant0:backdrop:2.0.1")

    // Haze 2.1 Glass — real live-backdrop refraction with scroll-driven optics.
    implementation("dev.chrisbanes.haze:haze:2.1.0")
    implementation("dev.chrisbanes.haze:haze-glass:2.1.0")
    implementation("dev.chrisbanes.haze:haze-blur:2.1.0")
    implementation("dev.chrisbanes.haze:haze-blur-materials:2.1.0")

    // Background catalog synchronization.
    implementation("androidx.work:work-runtime-ktx:2.10.5")

    // Room (local cache) + KSP code generation. Room 2.7.x is the first stable
    // line whose KSP processor supports KSP2 (required by Kotlin 2.3 / gplayapi 4).
    implementation("androidx.room:room-runtime:2.7.2")
    implementation("androidx.room:room-ktx:2.7.2")
    ksp("androidx.room:room-compiler:2.7.2")

    // Networking / serialization
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")

    // Google Play integration (foundation layer): anonymous Play client,
    // session/auth caching and the remote source abstraction.
    implementation("com.auroraoss:gplayapi:4.0.0")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Root shell operations (JitPack)
    implementation("com.github.topjohnwu.libsu:core:6.0.0")

    // Shizuku (no-root privileged shell / UserService installer)
    val shizukuVersion = "13.1.5"
    implementation("dev.rikka.shizuku:api:$shizukuVersion")
    implementation("dev.rikka.shizuku:provider:$shizukuVersion")

    // Dhizuku (Device Owner silent PackageInstaller UserService)
    implementation("io.github.iamr0s:Dhizuku-API:2.5.4")

    // JVM unit tests
    testImplementation("junit:junit:4.13.2")
}
