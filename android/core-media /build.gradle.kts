plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.powerbeats.core.media"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("com.alphacephei:vosk-android:0.3.75@aar") { isTransitive = false }
    implementation("net.java.dev.jna:jna:5.18.1@aar") { isTransitive = false }
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.google.guava:guava:33.0.0-android") { isTransitive = false }
    implementation("com.google.ai.edge.litert:litert:1.4.2")
    implementation("com.google.ai.edge.litert:litert-api:1.4.2")
    implementation("com.google.code.gson:gson:2.11.0")
    api(project(":core-jni"))
    api("androidx.media3:media3-exoplayer:1.4.0")
    api("androidx.media3:media3-ui:1.4.0")
    api("androidx.media3:media3-transformer:1.4.0")
    api("androidx.media3:media3-effect:1.4.0")
    api("androidx.media3:media3-common:1.4.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
