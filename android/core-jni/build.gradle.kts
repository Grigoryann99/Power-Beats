plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.powerbeats.core.jni"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters.addAll(listOf("arm64-v8a", "x86_64"))
        }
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
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")
    implementation("com.google.code.gson:gson:2.11.0")
    testImplementation("junit:junit:4.13.2")
}

// Building Android must also build and package the native runtime; never silently omit it.
val rustJniDirectory = layout.buildDirectory.dir("generated/rustJniLibs")
android.sourceSets.getByName("main").jniLibs.srcDir(rustJniDirectory)
val buildRustAndroid by tasks.registering(Exec::class) {
    val repository = rootProject.projectDir.parentFile
    inputs.files(fileTree(repository.resolve("rust")) { include("**/*.rs", "**/Cargo.toml") })
    inputs.files(repository.resolve("Cargo.toml"), repository.resolve("Cargo.lock"), repository.resolve("scripts/build_android_native.ps1"))
    outputs.dir(rustJniDirectory)
    workingDir(repository)
    commandLine("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File",
        repository.resolve("scripts/build_android_native.ps1").absolutePath,
        "-OutputDirectory", rustJniDirectory.get().asFile.absolutePath)
    if (gradle.startParameter.isOffline) args("-Offline")
}
tasks.named("preBuild").configure { dependsOn(buildRustAndroid) }
