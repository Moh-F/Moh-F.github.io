import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

fun prop(name: String): String = providers.gradleProperty(name).get()

// Signing: from key.properties (local) or env vars (CI). Never commit the keystore.
val keyProps = Properties().apply {
    val f = rootProject.file("key.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signValue(name: String, env: String): String? = System.getenv(env) ?: keyProps.getProperty(name)

android {
    namespace = "com.mohdev.store"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mohdev.store"
        minSdk = 24          // Fire OS 6 (Android 7.1) and up
        targetSdk = 35
        versionName = prop("VERSION_NAME")
        // CI passes 1000 + run number of store-app.yml, so a later trial of the same version is an update too
        versionCode = (providers.gradleProperty("versionCode").orNull ?: "1000").toInt()
        buildConfigField("String", "STORE_URL", "\"${prop("STORE_URL")}\"")
        // shared dashboard of all apps (statistics, error reports, remote control); empty DASH_URL = off
        buildConfigField("String", "DASH_URL", "\"${providers.gradleProperty("DASH_URL").orNull ?: ""}\"")
        buildConfigField("String", "DASH_APP", "\"moh-store\"")
        // the store updates itself from the newest store-v* release of this repository (core/Updater.kt)
        buildConfigField("String", "GITHUB_OWNER", "\"${prop("GITHUB_OWNER")}\"")
        buildConfigField("String", "GITHUB_REPO", "\"${prop("GITHUB_REPO")}\"")
        // only for tests of the updater in debug builds
        buildConfigField("String", "UPDATE_URL", "\"${providers.gradleProperty("UPDATE_URL").orNull ?: ""}\"")
    }

    val storePath = signValue("storeFile", "KEYSTORE_PATH")
    if (storePath != null) {
        signingConfigs {
            create("release") {
                storeFile = file(storePath)
                storeType = "pkcs12"
                storePassword = signValue("storePassword", "KEYSTORE_PASSWORD")
                keyAlias = signValue("keyAlias", "KEY_ALIAS")
                keyPassword = signValue("keyPassword", "KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Robolectric downloads Android itself during the test; Maven Central often refuses that (HTTP 429), Google's copy of it does not
        unitTests.all {
            it.systemProperty("robolectric.dependency.repo.id", "google-maven-central")
            it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
        }
    }
    lint {
        abortOnError = false
        warningsAsErrors = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-svg:2.7.0")
    // QR codes of the short links (scan from a TV with the phone)
    implementation("com.google.zxing:core:3.5.4")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    // real pictures of the screens (phone, tablet, TV) rendered on the JVM: ScreensTest
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
