import com.android.build.api.variant.BuildConfigField
import java.security.MessageDigest
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Developer provider credentials are for private debug builds only.
// Never ship device-recoverable developer keys in release or another build type.
val providerFieldNames = listOf("GEMINI_API_KEY", "SEARCH_API_KEY", "SEARCH_ENGINE_ID", "BRAVE_API_KEY")
val debugLocalProps by lazy {
    Properties().apply {
        val f = rootProject.file("local.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
}

// Resolve the small VAD model at build time so a fresh install works offline.
val sileroModel = configurations.create("sileroModel")
abstract class PrepareVadAssets : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val model: ConfigurableFileCollection
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val englishPack: ConfigurableFileCollection
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction fun prepare() {
        val bytes = model.singleFile.readBytes()
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        check(digest.toHexString() == "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6") {
            "Silero VAD release checksum mismatch"
        }
        val directory = output.get().asFile
        directory.mkdirs()
        directory.resolve("silero_vad.onnx").writeBytes(bytes)
        val pack = directory.resolve("whisper-base")
        // A previous private build must never leak into a normal build.
        if (pack.exists()) check(pack.deleteRecursively())
        for (source in englishPack.files) {
            check(source.isFile) { "Missing private Whisper file: ${source.name}" }
            source.copyTo(pack.resolve(source.name))
        }
    }
}

android {
    namespace = "com.example.myassistant"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.example.myassistant"
        manifestPlaceholders["jarvisPackageLabel"] = "@string/app_name"
        minSdk { version = release(31) }
        targetSdk { version = release(37) }
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    if (providers.gradleProperty("privateEnglish").orNull == "true") {
        sourceSets.getByName("debug").res.srcDir("src/preview/res")
    }

    buildTypes {
        debug {
            if (providers.gradleProperty("privateEnglish").orNull == "true") {
                applicationIdSuffix = ".englishqa"
                manifestPlaceholders["jarvisPackageLabel"] = "@string/preview_app_name"
            }
        }
        release {
            // Keep minification off until the app is tested on the phone (revisit in T-062).
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    // Upstream statically links ORT for ARM and x86_64. Its 32-bit x86 JNI
    // needs a conflicting ORT ABI, so that ABI uses the existing local decoders.
    packaging.jniLibs {
        pickFirsts += "lib/x86/libonnxruntime.so"
        excludes += "lib/x86/libsherpa-onnx*.so"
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
    // Exercise release BuildConfig, not debug constants, in the release gate.
    beforeVariants(selector().withBuildType("release")) { builder -> builder.hostTests[com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE]?.enable = true }
    onVariants { variant ->
        val bundleEnglish = variant.buildType == "debug" &&
            providers.gradleProperty("privateEnglish").orNull == "true"
        val pack = rootProject.file(".gradle/private-english/whisper-base")
        val prepareVad = tasks.register<PrepareVadAssets>("prepare${variant.name.replaceFirstChar(Char::uppercase)}VadAssets") {
            model.from(sileroModel)
            if (bundleEnglish) {
                englishPack.from(listOf("base-encoder.int8.onnx", "base-decoder.int8.onnx", "base-tokens.txt").map { pack.resolve(it) })
            }
        }
        variant.sources.assets?.addGeneratedSourceDirectory(prepareVad, PrepareVadAssets::output)
        for (fieldName in providerFieldNames) {
            val value = if (variant.buildType == "debug") debugLocalProps.getProperty(fieldName).orEmpty() else ""
            variant.buildConfigFields?.put(
                fieldName,
                BuildConfigField(type = "String", value = "\"${value}\"", comment = "Developer configuration: debug only"),
            )
        }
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
    sileroModel("com.k2fsa:silero_vad:asr-models@onnx")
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
    implementation("com.k2fsa:sherpa-onnx-static-link-onnxruntime:${libs.versions.sherpaOnnx.get()}@aar")
    implementation(libs.okhttp)
    implementation(libs.jsoup)
    implementation(libs.readability4j)
    implementation(libs.androidx.browser)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.org.json)   // real org.json for JVM parser tests (T-040)

    implementation("androidx.media3:media3-session:1.11.1")

    // Instrumented DAO test (T-022). Test-only; not shipped in the app.
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
