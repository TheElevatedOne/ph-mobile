import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Latest stable API level. The current AndroidX/Compose libraries require compileSdk 37.
val sdk = (findProperty("compileSdk") as String?)?.toInt() ?: 37

android {
    namespace = "red.elevated.phmobile"
    compileSdk = sdk

    defaultConfig {
        applicationId = "red.elevated.phmobile"
        minSdk = 29 // Android 10
        targetSdk = sdk
        versionCode = 10100 // major * 10000 + minor * 100 + patch
        versionName = "1.1.0"
    }

    // The release key: PH_KEYSTORE and its passwords (the GitHub build), else the file
    // ~/.android/ph-mobile/release.properties (storeFile, storePassword, keyAlias, keyPassword) on a developer's
    // machine. Without either the release is signed with this machine's debug key.
    val keyFile = File(System.getProperty("user.home"), ".android/ph-mobile/release.properties")
    val keyProps = Properties().apply { if (keyFile.isFile) keyFile.inputStream().use { load(it) } }
    fun key(env: String, prop: String): String? =
        System.getenv(env)?.takeIf { it.isNotBlank() } ?: keyProps.getProperty(prop)?.takeIf { it.isNotBlank() }
    val releaseKeystore = key("PH_KEYSTORE", "storeFile")?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = key("PH_KEYSTORE_PASSWORD", "storePassword")
                keyAlias = key("PH_KEY_ALIAS", "keyAlias")
                keyPassword = key("PH_KEY_PASSWORD", "keyPassword") ?: key("PH_KEYSTORE_PASSWORD", "storePassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // F-Droid strips the signingConfigs block above, so "release" may not exist even with a key.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/versions/9/OSGI-INF/MANIFEST.MF")
    }
}

dependencies {
    implementation(project(":extractor"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.paging.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.webkit)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.ui.compose)
    implementation(libs.media3.database)
    implementation(libs.media3.session)
    implementation(libs.media3.transformer)
    implementation(libs.media3.muxer)
    implementation(libs.androidx.work)
    implementation(libs.androidx.documentfile)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    testImplementation(libs.junit)
}
