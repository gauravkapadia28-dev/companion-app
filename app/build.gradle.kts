plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val buildNumber = (System.getenv("BUILD_NUMBER") ?: System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
val appVersionName = System.getenv("VERSION_NAME")?.takeIf { it.isNotBlank() } ?: "0.1.$buildNumber"

android {
    namespace = "com.companionapp"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.companionapp"
        minSdk = 29
        targetSdk = 35
        versionCode = buildNumber
        versionName = appVersionName
        // Address of the behaviour update server (https://…/behaviour). Empty: the app keeps syncing from GitHub
        // unless someone sets an address in Settings. Set with -PupdateServer=… or the UPDATE_SERVER variable.
        val updateServer = (project.findProperty("updateServer") as String?) ?: System.getenv("UPDATE_SERVER") ?: ""
        buildConfigField("String", "UPDATE_SERVER", "\"${updateServer.replace("\"", "")}\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Signed on CI by .github/scripts/sign.sh, with a key whose password is only in a repository secret.
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // The behaviour layer (prompts and settings) ships inside the app as its starting copy.
    sourceSets["main"].assets.srcDir("../behaviour")

    packaging {
        resources { excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/versions/9/previous-compilation-data.bin") }
    }
}

dependencies {
    implementation(project(":core"))
    testImplementation(kotlin("test"))
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-process:2.8.7")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
}
