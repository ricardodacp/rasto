import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// The release key lives outside Git: keystore.properties and the keystore it names, at the root.
val signingFile = rootProject.file("keystore.properties")
val signingProperties =
    Properties().apply { if (signingFile.exists()) signingFile.inputStream().use(::load) }

// release-please raises this line; versionCode follows it so the two never drift apart.
val appVersion = "0.1.0" // x-release-please-version

val (versionMajor, versionMinor, versionPatch) = appVersion.split(".").map(String::toInt)

android {
    namespace = "pt.rasto.app"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "pt.rasto.app"
        minSdk = 26
        targetSdk = 37
        // Minor and patch stay below 100, so the code always grows.
        versionCode = versionMajor * 10000 + versionMinor * 100 + versionPatch
        versionName = appVersion
    }

    signingConfigs {
        if (signingFile.exists()) {
            create("release") {
                storeFile = rootProject.file(signingProperties.getProperty("storeFile"))
                storePassword = signingProperties.getProperty("storePassword")
                keyAlias = signingProperties.getProperty("keyAlias")
                keyPassword = signingProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            isPseudoLocalesEnabled = true
            // With the release key present, debug builds share its signature, so a release APK
            // installs over them.
            if (signingFile.exists()) signingConfig = signingConfigs.getByName("release")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            if (signingFile.exists()) signingConfig = signingConfigs.getByName("release")
        }
    }

    buildFeatures { compose = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // MapLibre ships native code; one APK per ABI keeps each download small.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = false
        }
    }

    androidResources { noCompress += "bin" }

    lint {
        warningsAsErrors = true
        abortOnError = true
        // These compare against whatever is newest when lint runs, so they would fail CI with no
        // code change. Dependabot proposes updates; a new targetSdk is a deliberate change.
        disable +=
            setOf(
                "OldTargetApi",
                "GradleDependency",
                "NewerVersionAvailable",
                "AndroidGradlePluginVersion",
            )
    }

    testOptions.unitTests {
        isIncludeAndroidResources = true
        all {
            it.maxHeapSize = "2g"
            // Each test process lives for seconds: optimising its code costs more than it saves.
            it.jvmArgs("-XX:TieredStopAtLevel=1", "-XX:+UseSerialGC")
            it.maxParallelForks = 2
            it.systemProperty("roborazzi.test.record", "true")
        }
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.core.ktx)
    implementation(libs.work.runtime)
    implementation(libs.maplibre)
    implementation(libs.okhttp)
    implementation(libs.serialization.json)
    implementation(libs.coroutines.android)
    testImplementation(libs.junit)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi.asProvider())
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.compose.ui.test)
    debugImplementation(libs.compose.ui.test.manifest)
}
