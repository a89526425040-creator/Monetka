plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.monetka.app"
    compileSdk = 35
    ndkVersion = "28.0.13004108"

    defaultConfig {
        applicationId = "com.monetka.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        ndk {
            abiFilters += setOf("arm64-v8a")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        buildConfigField("String", "SUPABASE_URL", "\"https://gxzbwoleseufwwjlxvam.supabase.co\"")
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"sb_publishable_8djc270PM2c2kws7u4X5mQ_XlFQ1CTM\"")
    }

    packaging {
        jniLibs {
            excludes += setOf("**/libsignal_jni_testing.so")
        }
        resources {
            excludes += setOf("libsignal_jni*.dylib", "signal_jni*.dll")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

}


val signalNdkStrip = file(
    "${System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT") ?: error("Android SDK path is missing")}/ndk/28.0.13004108/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
)

tasks.configureEach {
    if (name == "stripDebugDebugSymbols") {
        doLast {
        val nativeOutput = layout.buildDirectory.dir("intermediates/stripped_native_libs/debug").get().asFile
        val signalLibraries = fileTree(nativeOutput).matching { include("**/libsignal_jni.so") }.files
        check(signalLibraries.isNotEmpty()) { "Stripped Signal native library was not found." }
        check(signalNdkStrip.isFile) { "NDK llvm-strip was not found: $signalNdkStrip" }
        signalLibraries.forEach { library ->
            val process = ProcessBuilder(
                signalNdkStrip.absolutePath,
                "--strip-debug",
                library.absolutePath
            ).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val exitCode = process.waitFor()
            check(exitCode == 0) { "Could not strip ${library.name}: $output" }
            logger.lifecycle("Stripped ${library.name}: ${library.length()} bytes")
        }
        }
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.10.0")
    implementation("org.signal:libsignal-android:0.107.0")
    implementation("org.signal:libsignal-client:0.107.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}
