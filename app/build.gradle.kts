plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.example.translationapp"
    compileSdk = 36
    ndkVersion = "26.3.11579264"

    defaultConfig {
        applicationId = "com.example.translationapp"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Ship only 64-bit ARM. Drops armeabi-v7a (legacy 32-bit) + x86/x86_64 (emulator-only)
        // native libs from sherpa-onnx, ~107MB of .so off the APK. Virtually all real devices
        // running this app are arm64-v8a.
        ndk {
            abiFilters += "arm64-v8a"
        }

        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_shared")
                cppFlags += listOf("-std=c++17", "-fexceptions", "-frtti")
            }
        }

    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    androidResources {
        noCompress += listOf("onnx", "spm", "bin", "enc")
    }

    testOptions {
        // JVM unit tests hit android.util.Log (pipeline metrics) — return no-op defaults
        // instead of throwing "Method i in android.util.Log not mocked".
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        jniLibs {
            // sherpa-onnx bundle ONNX Runtime của k2-fsa; đã đổi tên thành libort_sherpa.so
            // (scripts/patch-sherpa-onnxruntime.java) nên KHÔNG còn trùng libonnxruntime.so
            // của onnxruntime-android (MT/OPUS-MT) -> 2 runtime sống chung được. Giữ pickFirst
            // để phòng trùng .so khác giữa các AAR.
            pickFirsts += "**/libonnxruntime.so"
        }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        freeCompilerArgs.addAll("-Xlambdas=class", "-Xsam-conversions=class")
    }
}

dependencies {
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)

    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar"))))

    implementation(libs.onnxruntime.android)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}

val requiredRuntimeAssets = listOf(
    "libs/sherpa-onnx-1.13.2.aar",
    "src/main/assets/models/mt/en_vi/encoder_model.onnx",
    "src/main/assets/models/mt/en_vi/decoder_model.onnx",
    "src/main/assets/models/mt/en_vi/vocab.json",
    "src/main/assets/models/mt/en_vi/config.json",
    "src/main/assets/models/mt/vi_en/encoder_model.onnx",
    "src/main/assets/models/mt/vi_en/decoder_model.onnx",
    "src/main/assets/models/mt/vi_en/vocab.json",
    "src/main/assets/models/mt/vi_en/config.json",
    "src/main/assets/models/mt/en_zh/encoder_model.onnx",
    "src/main/assets/models/mt/en_zh/decoder_model.onnx",
    "src/main/assets/models/mt/en_zh/vocab.json",
    "src/main/assets/models/mt/en_zh/config.json",
    "src/main/assets/models/mt/zh_en/encoder_model.onnx",
    "src/main/assets/models/mt/zh_en/decoder_model.onnx",
    "src/main/assets/models/mt/zh_en/vocab.json",
    "src/main/assets/models/mt/zh_en/config.json",
    "src/main/assets/models/tts/en/en_US-amy-medium.onnx",
    "src/main/assets/models/tts/en/tokens.txt",
    "src/main/assets/models/tts/en/espeak-ng-data",
    "src/main/assets/models/tts/vi/vi_VN-vais1000-medium.onnx",
    "src/main/assets/models/tts/vi/tokens.txt",
    "src/main/assets/models/tts/vi/espeak-ng-data",
    // ZH: Piper huayan x_low (VITS, lexicon-based g2p). Tải qua scripts/setup-libs.sh.
    "src/main/assets/models/tts/zh/zh_CN-huayan-x_low.onnx",
    "src/main/assets/models/tts/zh/tokens.txt",
    "src/main/assets/models/tts/zh/lexicon.txt",
    "src/main/assets/models/asr_streaming/en/encoder.int8.onnx",
    "src/main/assets/models/asr_streaming/en/decoder.int8.onnx",
    "src/main/assets/models/asr_streaming/en/joiner.int8.onnx",
    "src/main/assets/models/asr_streaming/en/tokens.txt",
    "src/main/assets/models/asr_streaming/en/test_wavs/0.wav",
    "src/main/assets/models/asr_streaming/vi/encoder-epoch-31-avg-11-chunk-16-left-128.fp16.onnx",
    "src/main/assets/models/asr_streaming/vi/decoder-epoch-31-avg-11-chunk-16-left-128.fp16.onnx",
    "src/main/assets/models/asr_streaming/vi/joiner-epoch-31-avg-11-chunk-16-left-128.fp16.onnx",
    "src/main/assets/models/asr_streaming/vi/config.json",
    "src/main/assets/models/asr_streaming/vi/bpe.model",
    "src/main/assets/models/asr_streaming/vi/test_wavs/0.wav",
    "src/main/assets/models/asr_streaming/zh/encoder-epoch-20-avg-1-chunk-16-left-128.int8.onnx",
    "src/main/assets/models/asr_streaming/zh/decoder-epoch-20-avg-1-chunk-16-left-128.onnx",
    "src/main/assets/models/asr_streaming/zh/joiner-epoch-20-avg-1-chunk-16-left-128.int8.onnx",
    "src/main/assets/models/asr_streaming/zh/tokens.txt",
    "src/main/assets/models/asr_streaming/zh/bpe.model",
    "src/main/assets/models/asr_streaming/zh/test_wavs/DEV_T0000000000.wav",
    // NOTE: turn_detector/vi/* (semantic VAD) is intentionally NOT listed here. It is an
    // optional enhancement — NamoTurnDetector is failure-safe and falls back to silence
    // rules when the model is absent, so a missing model must not fail the build. Fetch it
    // with scripts/setup-turn-detector.sh to enable VI semantic turn detection.
)

tasks.register("verifyRuntimeAssets") {
    group = "verification"
    description = "Fails fast when local model assets required by the offline app are missing."

    doLast {
        val missing = requiredRuntimeAssets
            .map { layout.projectDirectory.file(it).asFile }
            .filterNot { it.exists() }

        if (missing.isNotEmpty()) {
            throw GradleException(
                buildString {
                    appendLine("Missing local runtime assets required to run the offline app:")
                    missing.forEach { appendLine(" - ${it.relativeTo(projectDir).invariantSeparatorsPath}") }
                    appendLine()
                    appendLine("Run this once after cloning or pulling model changes:")
                    appendLine("  bash scripts/setup-all-models.sh")
                    appendLine()
                    appendLine("Or run the pieces manually:")
                    appendLine("  bash scripts/setup-libs.sh")
                    appendLine("  bash scripts/setup-models.sh")
                    appendLine("  bash scripts/setup-asr-models.sh")
                },
            )
        }
    }
}

tasks.named("preBuild") {
    dependsOn("verifyRuntimeAssets")
}
