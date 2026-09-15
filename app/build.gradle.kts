plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.ksp)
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
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters.add("arm64-v8a")
        }
        externalNativeBuild {
            cmake {
                cppFlags += "-std=c++17"
                arguments += "-DONNX_DIR=${layout.buildDirectory.dir("onnx").get().asFile.absolutePath}"
            }
        }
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
        viewBinding = true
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
}

val extractOnnx = tasks.register<Sync>("extractOnnx") {
    dependsOn(onnxRuntime)
    from(onnxRuntime.map { zipTree(it) })
    into(layout.buildDirectory.dir("onnx").get().asFile)
}

tasks.withType<com.android.build.gradle.tasks.ExternalNativeBuildTask>().configureEach {
    dependsOn(extractOnnx)
}