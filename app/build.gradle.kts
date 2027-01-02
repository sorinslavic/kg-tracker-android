plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "ro.sorin.kgtracker"
    compileSdk = 34
    defaultConfig {
        applicationId = "ro.sorin.kgtracker"
        minSdk = 26
        targetSdk = 34
        versionCode = 16
        versionName = "2.12"
    }
    signingConfigs {
        // Persistent local key so updates install over the previous version.
        // The keystore file itself is gitignored and never committed.
        create("local") {
            storeFile = file("../debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("local") }
        release {
            signingConfig = signingConfigs.getByName("local")
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    sourceSets {
        getByName("main") {
            // Bundle the hosted widget page (docs/index.html) as fallback asset:
            // one source of truth for layout, hosted + bundled copies identical.
            assets.srcDirs("src/main/assets", "../docs")
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
