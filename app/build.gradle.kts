plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    buildToolsVersion = "37.0.0"
    namespace = "app.ratecal"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "app.ratecal.stable"
        minSdk = 26
        targetSdk = 36
        versionCode = 42
        versionName = "3.6.2"
    }

    // The key never lives in the repository: GitHub Actions restores it from secrets.
    val keystore = System.getenv("RATECAL_KEYSTORE")?.takeIf { it.isNotBlank() }
    if (keystore != null) signingConfigs.create("release") {
        storeFile = file(keystore)
        fun secret(name: String) = System.getenv(name)?.trim()?.takeIf { it.isNotEmpty() }
        storePassword = secret("KEYSTORE_PASSWORD")
        keyAlias = secret("KEY_ALIAS") ?: "ratecal"
        // A PKCS12 store uses one password for both.
        keyPassword = secret("KEY_PASSWORD") ?: storePassword
    }

    buildTypes {
        release {
            if (keystore != null) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.datastore.preferences)
    implementation(libs.work.runtime.ktx)
    debugImplementation(libs.compose.ui.tooling)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
