import org.gradle.api.GradleException

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val vesperVersionCode = (project.findProperty("vesperVersionCode") as String?)?.toIntOrNull() ?: 20512
val vesperVersionName = (project.findProperty("vesperVersionName") as String?) ?: "2.5.12-dev"

val releaseKeystorePath = System.getenv("ANDROID_KEYSTORE_PATH")?.trim().orEmpty()
val releaseKeystorePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")?.trim().orEmpty()
val releaseKeyAlias = System.getenv("ANDROID_KEY_ALIAS")?.trim().orEmpty()
val releaseKeyPassword = System.getenv("ANDROID_KEY_PASSWORD")?.trim().orEmpty()

val hasCompleteReleaseSigning =
    releaseKeystorePath.isNotEmpty() &&
        file(releaseKeystorePath).isFile &&
        releaseKeystorePassword.isNotEmpty() &&
        releaseKeyAlias.isNotEmpty() &&
        releaseKeyPassword.isNotEmpty()

android {
    namespace = "com.vesperworship.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.vesperworship.app"
        minSdk = 26
        targetSdk = 35
        versionCode = vesperVersionCode
        versionName = vesperVersionName
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        if (hasCompleteReleaseSigning) {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Never silently fall back to debug signing for release builds.
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

// Fail fast if any release packaging/assembly task is invoked without valid production signing credentials.
tasks.matching { task ->
    val n = task.name
    n.contains("Release", ignoreCase = true) &&
        (n.startsWith("assemble") || n.startsWith("bundle") || n.startsWith("package") || n.startsWith("validateSigning"))
}.configureEach {
    doFirst {
        val missing = mutableListOf<String>()
        if (releaseKeystorePath.isEmpty() || !file(releaseKeystorePath).isFile) {
            missing.add("ANDROID_KEYSTORE_PATH (missing or unreadable file)")
        }
        if (releaseKeystorePassword.isEmpty()) missing.add("ANDROID_KEYSTORE_PASSWORD")
        if (releaseKeyAlias.isEmpty()) missing.add("ANDROID_KEY_ALIAS")
        if (releaseKeyPassword.isEmpty()) missing.add("ANDROID_KEY_PASSWORD")
        if (missing.isNotEmpty()) {
            throw GradleException(
                "Release build aborted: missing required production signing configuration (${missing.joinToString(", ")}). " +
                    "Debug signing fallback is disabled."
            )
        }
        val semverRegex = Regex("^\\d+\\.\\d+\\.\\d+$")
        if (!semverRegex.matches(vesperVersionName)) {
            throw GradleException(
                "Release build aborted: vesperVersionName '$vesperVersionName' must be a strict semantic version (X.Y.Z)."
            )
        }
        if (vesperVersionCode < 42) {
            throw GradleException(
                "Release build aborted: vesperVersionCode ($vesperVersionCode) must increase monotonically (>= 42)."
            )
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("com.google.zxing:core:3.5.3")
    implementation("androidx.camera:camera-core:1.4.1")
    implementation("androidx.camera:camera-camera2:1.4.1")
    implementation("androidx.camera:camera-lifecycle:1.4.1")
    implementation("androidx.camera:camera-view:1.4.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
}
