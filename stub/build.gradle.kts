plugins {
    alias(libs.plugins.android.application)
}

// The helper app behind a custom app name and icon (Settings → Privacy → App name and icon). Android has no call that
// renames an installed app, so the main app fills this template in on the phone (name, picture, package), signs it
// with a key made there and asks to install it. Tapping it opens the main app. It is built unsigned and packed into
// the main app's assets, one template per kind of icon.
val sdk = (findProperty("compileSdk") as String?)?.toInt() ?: 37

android {
    namespace = "app.entry"
    compileSdk = sdk

    defaultConfig {
        applicationId = "app.entry.placeholder" // replaced on the phone
        minSdk = 29
        targetSdk = sdk
        versionCode = 1
        versionName = "1"
    }

    flavorDimensions += "icon"
    productFlavors {
        create("adaptive") { dimension = "icon" } // one full-bleed 108 dp layer (the built-in icons)
        create("plain") { dimension = "icon" }    // one finished picture (icon packs, images)
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    // Only the manifest, the code and the picture are needed; AGP's Kotlin metadata would only add size.
    packaging {
        resources.excludes += setOf("kotlin/**", "META-INF/**", "DebugProbesKt.bin")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
