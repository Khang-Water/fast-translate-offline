import groovy.json.JsonSlurper

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

val siteEmulatorAbi = providers.gradleProperty("siteEmulatorAbi").isPresent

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
            abiFilters += if (siteEmulatorAbi) "x86_64" else "arm64-v8a"
        }

        if (!siteEmulatorAbi) {
            externalNativeBuild {
                cmake {
                    arguments += listOf("-DANDROID_STL=c++_shared")
                    cppFlags += listOf("-std=c++17", "-fexceptions", "-frtti")
                }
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
    if (!siteEmulatorAbi) {
        externalNativeBuild {
            cmake {
                path = file("src/main/cpp/CMakeLists.txt")
                version = "3.22.1"
            }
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
    implementation(libs.play.services.nearby)

    testImplementation(libs.junit)
    testImplementation(libs.json)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}

val requiredRuntimeAssets = listOf(
    "libs/sherpa-onnx-1.13.2.aar",
    "src/main/assets/models/mt/en_vi/encoder_model.onnx",
    "src/main/assets/models/mt/en_vi/decoder_model.onnx",
    "src/main/assets/models/mt/en_vi/vocab.json",
    "src/main/assets/models/mt/en_vi/source_spm.tsv",
    "src/main/assets/models/mt/en_vi/config.json",
    "src/main/assets/models/mt/vi_en/encoder_model.onnx",
    "src/main/assets/models/mt/vi_en/decoder_model.onnx",
    "src/main/assets/models/mt/vi_en/vocab.json",
    "src/main/assets/models/mt/vi_en/source_spm.tsv",
    "src/main/assets/models/mt/vi_en/config.json",
    "src/main/assets/models/mt/en_zh/encoder_model.onnx",
    "src/main/assets/models/mt/en_zh/decoder_model.onnx",
    "src/main/assets/models/mt/en_zh/vocab.json",
    "src/main/assets/models/mt/en_zh/source_spm.tsv",
    "src/main/assets/models/mt/en_zh/config.json",
    "src/main/assets/models/mt/zh_en/encoder_model.onnx",
    "src/main/assets/models/mt/zh_en/decoder_model.onnx",
    "src/main/assets/models/mt/zh_en/vocab.json",
    "src/main/assets/models/mt/zh_en/source_spm.tsv",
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
    "src/main/assets/models/turn_detector/vi/model_int8.onnx",
    "src/main/assets/models/turn_detector/vi/vocab.txt",
    "src/main/assets/models/turn_detector/vi/tokenizer_config.json",
    "src/main/assets/models/turn_detector/en/model_int8.onnx",
    "src/main/assets/models/turn_detector/en/vocab.txt",
    "src/main/assets/models/turn_detector/en/tokenizer_config.json",
    "src/main/assets/models/turn_detector/zh/model_int8.onnx",
    "src/main/assets/models/turn_detector/zh/vocab.txt",
    "src/main/assets/models/turn_detector/zh/tokenizer_config.json",
    "src/main/assets/models/punctuation/vi/vibert-capu.int8.onnx",
    "src/main/assets/models/punctuation/vi/vocab.txt",
    "src/main/assets/models/punctuation/vi/labels.txt",
    "src/main/assets/models/punctuation/vi/verb-form-vocab.txt",
    "src/main/assets/models/norm/vi-spoken/encoder.onnx",
    "src/main/assets/models/norm/vi-spoken/decoder.onnx",
    "src/main/assets/models/norm/vi-spoken/spm_vocab.tsv",
    "src/main/assets/models/norm/vi-spoken/config.json",
)

tasks.register("verifyRuntimeAssets") {
    group = "verification"
    description = "Fails fast when local model assets required by the offline app are missing."

    doLast {
        val missing = requiredRuntimeAssets
            .map { layout.projectDirectory.file(it).asFile }
            .filterNot { file ->
                file.exists() && (file.extension != "wav" ||
                    (file.length() >= 44 && file.inputStream().use {
                        String(it.readNBytes(4), Charsets.US_ASCII) == "RIFF"
                    }))
            }

        if (missing.isNotEmpty()) {
            throw GradleException(
                buildString {
                    appendLine("Missing or invalid local runtime assets required to run the offline app:")
                    missing.forEach { appendLine(" - ${it.relativeTo(projectDir).invariantSeparatorsPath}") }
                    appendLine()
                    appendLine("Run this once after cloning or pulling model changes:")
                    appendLine("  bash scripts/setup-all-models.sh")
                    appendLine()
                    appendLine("Or run the pieces manually:")
                    appendLine("  bash scripts/setup-libs.sh")
                    appendLine("  bash scripts/setup-models.sh")
                    appendLine("  bash scripts/setup-asr-models.sh")
                    appendLine("  bash scripts/setup-turn-detector.sh")
                    appendLine("  bash scripts/setup-capu.sh")
                    appendLine("  bash scripts/setup-spoken-norm.sh")
                },
            )
        }

        val safetyCatalogFile = layout.projectDirectory
            .file("src/main/assets/site/safety_phrases.json").asFile
        val safetyCatalog = JsonSlurper().parse(safetyCatalogFile) as Map<*, *>
        check((safetyCatalog["version"] as Number).toInt() == 1) {
            "Unsupported safety catalog version"
        }
        val approvedBy = safetyCatalog["approvedBy"]?.toString()?.trim().orEmpty()
        val phrases = safetyCatalog["phrases"] as? List<*> ?: emptyList<Any>()
        if (approvedBy.isNotEmpty()) {
            check(phrases.isNotEmpty()) { "Approved safety catalog must contain phrases" }
            val ids = mutableSetOf<String>()
            phrases.forEach { raw ->
                val phrase = raw as? Map<*, *> ?: error("Invalid safety phrase entry")
                val id = phrase["id"]?.toString()?.trim().orEmpty()
                check(id.isNotEmpty() && ids.add(id)) { "Blank or duplicate safety phrase id: $id" }
                val text = phrase["text"] as? Map<*, *> ?: error("Safety phrase $id missing text")
                val audio = phrase["audio"] as? Map<*, *> ?: error("Safety phrase $id missing audio")
                listOf("EN", "VI", "ZH").forEach { lang ->
                    check(text[lang]?.toString()?.trim()?.isNotEmpty() == true) {
                        "Safety phrase $id missing $lang text"
                    }
                    val asset = audio[lang]?.toString()?.trim().orEmpty()
                    check(asset.isNotEmpty()) { "Safety phrase $id missing $lang audio path" }
                    check(layout.projectDirectory.file("src/main/assets/$asset").asFile.isFile) {
                        "Safety phrase $id missing approved audio asset: $asset"
                    }
                }
            }
        }
    }
}

tasks.named("preBuild") {
    dependsOn("verifyRuntimeAssets")
}
