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

// The private companion-2 module is vendored as a pure-Kotlin project and built
// with the app; it is never a dependency of :core, only of :app.
if (withApp) {
    include(":app")
    include(":module")
    project(":module").projectDir = file("vendor/companion2/module")
}
