// Top-level build file. AGP 9 provides built-in Kotlin, so no kotlin-android plugin here.
// Applying org.jetbrains.kotlin.plugin.compose (version >= 2.2.10) aligns the Kotlin Gradle
// plugin to that version automatically (see developer.android.com/build/migrate-to-built-in-kotlin).
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}
