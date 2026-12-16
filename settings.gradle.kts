// The Android app module needs Google's Maven repository and an Android SDK.
// It is included on CI (or with -PwithApp=true); the pure-Kotlin core module builds anywhere.
pluginManagement {
    val withAppPm = providers.gradleProperty("withApp").orNull == "true" || System.getenv("CI") == "true"
    repositories {
        if (withAppPm) google()
        mavenCentral()
        gradlePluginPortal()
    }
}

val withApp = providers.gradleProperty("withApp").orNull == "true" || System.getenv("CI") == "true"

dependencyResolutionManagement {
    repositories {
        if (withApp) google()
        mavenCentral()
    }
}

rootProject.name = "companion-app"

include(":core")

if (withApp) {
    include(":app")
}
