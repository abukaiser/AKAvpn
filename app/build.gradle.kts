import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The cloud build (GitHub Actions) provides a stable signing key through these
// environment variables so that new versions install over old ones.
// Local builds without them fall back to the standard debug key.
val ciKeystore = System.getenv("AKAVPN_KEYSTORE")?.let { file(it) }?.takeIf { it.exists() }

android {
    namespace = "com.akavpn.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.akavpn.app"
        minSdk = 26
        targetSdk = 36
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.2.${System.getenv("GITHUB_RUN_NUMBER") ?: "0"}"
    }

    signingConfigs {
        if (ciKeystore != null) {
            create("release") {
                storeFile = ciKeystore
                storePassword = System.getenv("AKAVPN_KEYSTORE_PASSWORD")
                keyAlias = "akavpn"
                keyPassword = System.getenv("AKAVPN_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // Kept off on purpose: the WireGuard library uses JNI, and shrinking adds risk for no real gain here.
            isMinifyEnabled = false
            signingConfig = if (ciKeystore != null) signingConfigs.getByName("release")
            else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        jniLibs {
            // Required so the WireGuard native library can be loaded from the APK.
            useLegacyPackaging = true
        }
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi",
            // The adaptive icon must stay in mipmap-anydpi-v26 for aapt2 to find it.
            "ObsoleteSdkInt")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // Official WireGuard library for Android (WireGuard LLC, Apache-2.0)
    implementation("com.wireguard.android:tunnel:1.0.20260102")

    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.biometric:biometric:1.1.0")
    // QR code scanner (Apache-2.0)
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("com.google.android.material:material:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test:core:1.7.0")
}
