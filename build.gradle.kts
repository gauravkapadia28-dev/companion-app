buildscript {
    val withApp = (findProperty("withApp") as String?) == "true" || System.getenv("CI") == "true"
    repositories {
        if (withApp) google()
        mavenCentral()
        gradlePluginPortal()
    }
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.1.0")
        classpath("org.jetbrains.kotlin:kotlin-serialization:2.1.0")
        classpath("org.jetbrains.kotlin:compose-compiler-gradle-plugin:2.1.0")
        if (withApp) classpath("com.android.tools.build:gradle:8.7.3")
    }
}
