import java.util.Locale

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Versioning is driven by the build number:
//     versionName = 0.5 + build / 100      (build 0 -> 0.50, build 1 -> 0.51, build 2 -> 0.52)
//     versionCode = build + 1
//
// Resolution order: -PbuildNumber=N, BUILD_NUMBER environment variable, then
// build-number.txt (the last successful build number). build-apk.ps1 increments the
// file, builds, and only advances it after a successful build.
val buildNumberText = providers.gradleProperty("buildNumber").orNull
    ?: System.getenv("BUILD_NUMBER")
    ?: rootProject.file("build-number.txt").let { file ->
        if (file.isFile) file.readText().trim() else "0"
    }
val buildNumber = buildNumberText.toIntOrNull()
    ?: throw GradleException("Build number must be an integer (found '$buildNumberText').")
if (buildNumber < 0) throw GradleException("Build number must be zero or greater (found $buildNumber).")
val computedVersionName = String.format(Locale.US, "%.2f", 0.5 + buildNumber / 100.0)

android {
    namespace = "com.powerftp.kotlin"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.powerftp.kotlin"
        minSdk = 23
        targetSdk = 37
        versionCode = buildNumber + 1
        versionName = computedVersionName
        buildConfigField("int", "BUILD_NUMBER", buildNumber.toString())
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.documentfile)
    implementation(libs.zxing.android.embedded)
    implementation(libs.zxing.core)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
}
