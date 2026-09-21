import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.ksp)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

val onnxRuntime = configurations.create("onnxRuntime")

android {
    namespace = "com.app.plothole"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.app.plothole"
        minSdk = 30
        targetSdk = 37
        versionCode = 1
        versionName = "1.2.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters.add("arm64-v8a")
        }
        externalNativeBuild {
            cmake {
                cppFlags += "-std=c++17"
                arguments += "-DONNX_DIR=${
                    layout.buildDirectory.dir("onnx").get().asFile.absolutePath
                }"
            }
        }

        val properties = Properties()
        val localPropertiesFile = project.rootProject.file("local.properties")
        if (localPropertiesFile.exists()) {
            properties.load(localPropertiesFile.inputStream())
        }

        buildConfigField("String", "SUPABASE_URL", "\"${properties.getProperty("SUPABASE_URL")}\"")
        buildConfigField("String", "SUPABASE_KEY", "\"${properties.getProperty("SUPABASE_KEY")}\"")
    }

    androidResources {
        noCompress.add("onnx")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)

    implementation(libs.onnxruntime.android)
    onnxRuntime(libs.onnxruntime.android)

    implementation(libs.play.services.location)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)

    // Room Database
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    // Jetpack Compose (Cleaned up duplicates)
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.runtime)
    implementation(libs.activity.compose)
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)

    // WorkManager for background delta sync
    implementation(libs.androidx.work.runtime.ktx)

    implementation(libs.okhttp)

    // Jetpack Compose Navigation & Serialization
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.serialization.json)

    // ViewModel integration for Compose State Management
    implementation(libs.androidx.lifecycle.viewmodel.compose)
}

// Added description to fix the Gradle task warning
val extractOnnx = tasks.register<Sync>("extractOnnx") {
    description = "Extracts the ONNX runtime library for C++ linkage"
    dependsOn(onnxRuntime)
    from(onnxRuntime.map { zipTree(it) })
    into(layout.buildDirectory.dir("onnx").get().asFile)
}

tasks.withType<com.android.build.gradle.tasks.ExternalNativeBuildTask>().configureEach {
    dependsOn(extractOnnx)
}