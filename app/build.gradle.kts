import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

// google-services.json is project-specific and not committed; apply the plugin only when present.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

android {
    namespace = "app.kept"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }   // Compose 1.13 requires 37.1+
    }

    defaultConfig {
        applicationId = "app.kept"
        minSdk = 31          // platform on-device SpeechRecognizer; firebase-ai-ondevice needs >= 26
        targetSdk = 37
        // Kept needs a Gemini Nano phone, and its memory library ships Relate for arm64 only: no other ABIs.
        ndk { abiFilters += listOf("arm64-v8a") }
        versionCode = 4
        versionName = "0.1.3"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Your own release key, if you have one: keystore.properties at the project root (never committed) with
    // storeFile, storePassword, keyAlias and keyPassword. Without it, release builds are signed with the debug key:
    // fine to install for testing or judging, not for a store.
    val keystoreFile = rootProject.file("keystore.properties")
    val keystore: Properties? = if (keystoreFile.exists()) Properties().also { props -> keystoreFile.inputStream().use { props.load(it) } } else null
    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = rootProject.file(keystore.getProperty("storeFile"))
            storePassword = keystore.getProperty("storePassword")
            keyAlias = keystore.getProperty("keyAlias")
            keyPassword = keystore.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            // Jar metadata that Google's auth libraries (brought in by ADK) each ship; the app doesn't read it.
            excludes += setOf("META-INF/INDEX.LIST", "META-INF/DEPENDENCIES")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        // Firebase AI Logic hybrid inference is an experimental public preview (design.md §6.2).
        optIn.add("com.google.firebase.ai.type.PublicPreviewAPI")
        optIn.add("androidx.compose.foundation.layout.ExperimentalLayoutApi")
    }
}

dependencies {
    // UI
    val composeBom = platform("androidx.compose:compose-bom:2026.11.01")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    // Firebase AI Logic (hybrid) — the on-device SDK is not in the Firebase BoM, so versions are pinned.
    implementation("com.google.firebase:firebase-ai:18.2.0")
    implementation("com.google.firebase:firebase-ai-ondevice:16.0.0-beta08")
    // TODO(R24): move the debug provider to debugImplementation + a release provider before shipping.
    implementation("com.google.firebase:firebase-appcheck-debug:20.1.0")
    ksp("com.google.firebase:firebase-ai-ksp-processor:17.0.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    // On-device STT (ML Kit GenAI, used when available) and embeddings (EmbeddingGemma via MediaPipe)
    implementation("com.google.mlkit:genai-speech-recognition:1.0.0-alpha2")
    implementation("com.google.mediapipe:tasks-text:1.2.3")
    // FunctionGemma (on-device function calling for phone actions) runs on LiteRT-LM; the model file is optional.
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.19.1")
    // Health (task 54): steps, active calories, workouts and weight from Health Connect, read on the phone
    implementation("androidx.health.connect:connect-client:1.1.0")
    // Photos: bundled on-device OCR (no model download, no AICore)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // Policy + install identity (active only when google-services.json is present)
    implementation("com.google.firebase:firebase-config:24.0.1")
    implementation("com.google.firebase:firebase-auth:25.0.0")

    // Memory: relate-memory on an embedded Relate graph file, and its Google ADK memory service (the agent).
    // Pinned packages from relate-memory's own Maven folder (see settings.gradle.kts to build them from source).
    implementation("io.github.pramodthe:relate-memory-android:0.2.0")
    implementation("io.github.pramodthe:relate-memory-adk:0.2.0")
    // Google ADK for Kotlin's Firebase AI Logic backend: the agent's cloud Gemini model.
    implementation("com.google.adk:google-adk-kotlin-firebase-android:1.6.0")

    // Persistence and background work
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("androidx.lifecycle:lifecycle-process:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.compose.material:material-icons-extended")
    // A2UI generative UI (R30): native Compose renderer for A2UI v0.9 surfaces
    implementation("androidx.a2ui.compose:compose-ui:1.0.0-alpha02")
    implementation("androidx.a2ui.compose:compose-runtime:1.0.0-alpha02")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.room:room-testing:2.8.5")
    androidTestImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}
