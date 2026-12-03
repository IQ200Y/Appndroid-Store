// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    // Haze 2.1 Glass (true backdrop refraction) requires the aligned
    // AGP 9 / Gradle 9 / Kotlin 2.4 / Compose 1.12 toolchain.
    id("com.android.application") version "9.5.1" apply false
    id("org.jetbrains.kotlin.android") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
    id("com.google.devtools.ksp") version "2.3.14" apply false
}
