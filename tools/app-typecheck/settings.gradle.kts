// Type-checks app/ without an Android SDK or Google's Maven repository. See README.md.
pluginManagement { repositories { mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { mavenCentral() } }
rootProject.name = "app-typecheck"
