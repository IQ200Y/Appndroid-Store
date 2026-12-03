pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

// Auto-provision a JDK 17 toolchain when no local JDK 17 is installed.
// The build declares jvmToolchain(17); without a resolver Gradle fails with
// "No locally installed toolchains match and toolchain download repositories
// have not been configured" on machines that only ship a JRE / older JDK.
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "0.8.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // libsu: com.github.topjohnwu.libsu:core is published through JitPack.
        maven { url = uri("https://jitpack.io") }
        // Xposed API: de.robv.android.xposed:api:82 is NOT on Maven Central;
        // it is published by the Xposed project at this repository.
        maven { url = uri("https://api.xposed.info/") }
    }
}

rootProject.name = "iOS27AppStore"
include(":app")
