import com.android.build.api.variant.BuildConfigField
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Secrets live in local.properties (git-ignored) and are injected into BuildConfig.
// Empty defaults keep the build working when no keys are present (T-003).
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun secret(name: String): String = localProps.getProperty(name) ?: ""

android {
    namespace = "com.example.myassistant"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.example.myassistant"
        minSdk { version = release(31) }
        targetSdk { version = release(37) }
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        if (providers.gradleProperty("arm64Only").orNull == "true") {
            ndk.abiFilters += "arm64-v8a"
        }
    }

    buildTypes {
        release {
            // Keep minification off until the app is tested on the phone (revisit in T-062).
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Lets android.util.Log calls in core/ run in plain JVM unit tests (return 0 instead of throwing).
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

// AGP 9 variant API for custom BuildConfig fields (replaces the old defaultConfig.buildConfigField).
// Verified against the official android/gradle-recipes "addCustomBuildConfigFields" recipe (agp-9.0 branch).
androidComponents {
    onVariants { variant ->
        variant.buildConfigFields?.put(
            "GEMINI_API_KEY",
            BuildConfigField(type = "String", value = "\"${secret("GEMINI_API_KEY")}\"", comment = "From local.properties"),
        )
        variant.buildConfigFields?.put(
            "SEARCH_API_KEY",
            BuildConfigField(type = "String", value = "\"${secret("SEARCH_API_KEY")}\"", comment = "From local.properties"),
        )
        // T-057: Programmable Search engine id ("cx") and Brave Search token for PRIVATE mode.
        variant.buildConfigFields?.put(
            "SEARCH_ENGINE_ID",
            BuildConfigField(type = "String", value = "\"${secret("SEARCH_ENGINE_ID")}\"", comment = "From local.properties"),
        )
        variant.buildConfigFields?.put(
            "BRAVE_API_KEY",
            BuildConfigField(type = "String", value = "\"${secret("BRAVE_API_KEY")}\"", comment = "From local.properties"),
        )
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// Room exports its schema here (T-022). The JSON files are generated on the first build.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.kotlinx.coroutines.android)

    // Room (entities arrive in T-022; KSP is wired now so that task is pure code).
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.datastore.preferences)
    implementation(libs.litert.lm)
    implementation(libs.onnx.runtime)
    implementation(libs.okhttp)
    implementation(libs.jsoup)
    implementation(libs.readability4j)
    implementation(libs.androidx.browser)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.org.json)   // real org.json for JVM parser tests (T-040)

    // Instrumented DAO test (T-022). Test-only; not shipped in the app.
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
