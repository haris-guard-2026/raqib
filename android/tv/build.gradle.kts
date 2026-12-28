plugins {
    id("com.android.application")
}

val store: String? = System.getenv("RAQIB_STORE_FILE")

android {
    namespace = "app.raqib.tv"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.raqib.tv"
        minSdk = 28
        // Older than the rule that asks for capture permission every time, so the TV can start by itself.
        targetSdk = 28
        versionCode = 3
        versionName = "0.2.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs { if (store != null) create("raqib") { storeFile = file(store); storePassword = System.getenv("RAQIB_STORE_PASSWORD"); keyAlias = "raqib"; keyPassword = System.getenv("RAQIB_STORE_PASSWORD") } }
    buildTypes { release { isMinifyEnabled = false; ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }; signingConfig = signingConfigs.findByName("raqib") ?: signingConfigs.getByName("debug") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    // The models and texts are shared by every version, so they live in core/.
    sourceSets { getByName("main") { assets.directories.add("build/shared"); kotlin.directories.add("../shared") } }
    androidResources { noCompress += listOf("tflite", "onnx") }
    lint { disable += "ExpiredTargetSdkVersion" }
}
val shared = tasks.register<Copy>("shared") {
    from(rootDir.resolve("../core/models")) { include("nsfw_mobilenet_v2.tflite", "nudenet_320n.onnx") }
    from(rootDir.resolve("../core/ayat.json"), rootDir.resolve("../core/messages.json"))
    from(rootDir.resolve("../core/ayat")) { into("ayat") }
    into(layout.buildDirectory.dir("shared"))
}
tasks.named("preBuild") { dependsOn(shared) }

dependencies {
    implementation("com.google.ai.edge.litert:litert:1.0.1")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
