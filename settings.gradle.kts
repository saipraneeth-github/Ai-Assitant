pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        exclusiveContent {
            forRepository {
                ivy {
                    name = "SherpaAndroidRelease"
                    url = uri("https://github.com/k2-fsa/sherpa-onnx/releases/download/")
                    patternLayout {
                        artifact("v[revision]/[artifact]-[revision].[ext]")
                        artifact("[revision]/[artifact].[ext]")
                    }
                    metadataSources { artifact() }
                }
            }
            filter {
                includeModule("com.k2fsa", "sherpa-onnx-static-link-onnxruntime")
                includeModule("com.k2fsa", "silero_vad")
            }
        }
    }
}

rootProject.name = "MyAssistant"
include(":app")
