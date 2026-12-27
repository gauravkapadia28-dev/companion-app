plugins {
    kotlin("jvm") version "2.1.0"
    kotlin("plugin.serialization") version "2.1.0"
    kotlin("plugin.compose") version "2.1.0"
}

val root = rootDir.resolve("../..").canonicalFile

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        // The SDK's android.jar carries softer nullness marks than the framework sources do.
        freeCompilerArgs.add("-Xnullability-annotations=@android.annotation:ignore")
    }
    sourceSets["main"].kotlin.setSrcDirs(listOf(root.resolve("app/src/main/java"), rootDir.resolve("stubs")))
}
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
sourceSets["main"].java.setSrcDirs(listOf(root.resolve("app/src/main/java")))

val compose = "1.7.3"
dependencies {
    // The Android 15 framework classes, as published by Robolectric.
    compileOnly("org.robolectric:android-all:15-robolectric-12650502")
    implementation(files(root.resolve("core/build/classes/kotlin/main")))
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // The desktop build of the same Compose release as compose-bom 2024.12.01 (1.7).
    for (part in listOf("runtime:runtime", "ui:ui", "ui:ui-graphics", "ui:ui-text", "ui:ui-unit", "ui:ui-geometry", "ui:ui-util",
        "foundation:foundation", "foundation:foundation-layout", "animation:animation", "animation:animation-core", "material3:material3", "runtime:runtime-saveable")) {
        implementation("org.jetbrains.compose.$part-desktop:$compose") { isTransitive = false }
    }
    implementation("org.jetbrains.compose.material:material-icons-core-desktop:$compose") { isTransitive = false }
}
