import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/**
 * Local (git-ignored) configuration. Lookup order for each key:
 *   1. environment variable
 *   2. local.properties
 *   3. .env file in the repository root
 * See .env.example and README.md.
 */
fun loadLocalConfig(key: String, default: String = ""): String {
    System.getenv(key)?.takeIf { it.isNotBlank() }?.let { return it }
    val localProps = rootProject.file("local.properties")
    if (localProps.exists()) {
        val props = Properties().apply { localProps.inputStream().use { load(it) } }
        props.getProperty(key)?.takeIf { it.isNotBlank() }?.let { return it }
    }
    val envFile = rootProject.file(".env")
    if (envFile.exists()) {
        envFile.readLines()
            .map { it.trim() }
            .firstOrNull { it.startsWith("$key=") }
            ?.substringAfter("=")
            ?.trim()
            ?.trim('"', '\'')
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }
    }
    return default
}

fun String.asBuildConfigString(): String = "\"" + replace("\\", "\\\\").replace("\"", "\\\"") + "\""

android {
    namespace = "com.answerai"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.answerai"
        minSdk = 29
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"

        // NOTE: a key placed here is compiled into the APK and can be extracted.
        // Leave empty in distributed builds and let users enter their own key in Settings,
        // or point GEMINI_BASE_URL at your own backend proxy.
        buildConfigField("String", "GEMINI_API_KEY", loadLocalConfig("GEMINI_API_KEY").asBuildConfigString())
        buildConfigField(
            "String",
            "GEMINI_BASE_URL",
            loadLocalConfig("GEMINI_BASE_URL", "https://generativelanguage.googleapis.com/v1beta").asBuildConfigString(),
        )
        buildConfigField(
            "String",
            "GEMINI_DEFAULT_MODEL",
            loadLocalConfig("GEMINI_MODEL", "gemini-flash-latest").asBuildConfigString(),
        )
    }

    // Release signing. Keystore path and passwords are read via loadLocalConfig
    // (environment variable, then local.properties, then .env) so no secret is
    // committed. Keystores and local.properties are already git-ignored.
    // If no keystore is configured the release build stays unsigned, exactly
    // as before, so this change never breaks a checkout that lacks the key.
    val releaseStorePath = loadLocalConfig("RELEASE_STORE_FILE")
    val hasReleaseKeystore = releaseStorePath.isNotBlank() && rootProject.file(releaseStorePath).exists()

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = rootProject.file(releaseStorePath)
                storePassword = loadLocalConfig("RELEASE_STORE_PASSWORD")
                keyAlias = loadLocalConfig("RELEASE_KEY_ALIAS")
                keyPassword = loadLocalConfig("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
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

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.datastore.preferences)

    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)

    // Bundled Latin-script text recognition model (works offline, no Play Services needed).
    implementation(libs.mlkit.text.recognition)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
