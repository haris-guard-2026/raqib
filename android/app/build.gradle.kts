plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val store: String? = System.getenv("RAQIB_STORE_FILE")

android {
    namespace = "app.raqib"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.raqib"
        minSdk = 30
        targetSdk = 36
        versionCode = 3
        versionName = "0.2.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs { if (store != null) create("raqib") { storeFile = file(store); storePassword = System.getenv("RAQIB_STORE_PASSWORD"); keyAlias = "raqib"; keyPassword = System.getenv("RAQIB_STORE_PASSWORD") } }
    buildTypes { release { isMinifyEnabled = false; ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }; signingConfig = signingConfigs.findByName("raqib") ?: signingConfigs.getByName("debug") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { compose = true }
    // The models and texts are shared by every version, so they live in core/.
    sourceSets { getByName("main") { assets.directories.add("build/shared"); kotlin.directories.add("../shared") } }
    androidResources { noCompress += listOf("tflite", "onnx") }
    testOptions { unitTests.isReturnDefaultValues = true }
}
val shared = tasks.register<Copy>("shared") {
    from(rootDir.resolve("../core/models"), rootDir.resolve("../core/ayat.json"), rootDir.resolve("../core/messages.json"))
    from(rootDir.resolve("../core/ayat")) { into("ayat") }
    into(layout.buildDirectory.dir("shared"))
}
tasks.named("preBuild") { dependsOn(shared) }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.03.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.google.ai.edge.litert:litert:1.0.1")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
