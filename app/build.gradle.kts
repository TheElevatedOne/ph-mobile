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
    // Tor's library asks for 37.2.
    compileSdk { version = release(sdk) { if (sdk == 37) minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "red.elevated.phmobile"
        minSdk = 29 // Android 10
        targetSdk = sdk
        versionCode = 20001 // major * 10000 + minor * 100 + patch
        versionName = "2.0.1"
        // Tor and WireGuard come for every kind of processor. No phone with Android 10 has a 32-bit x86 one.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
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
            // -PminifyDebug: shrink the debug build like the release, to try the R8 rules with demo mode
            // (which only a debug build has).
            if (project.hasProperty("minifyDebug")) {
                isMinifyEnabled = true
                proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            }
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

    androidResources {
        // The list for Android's own "App languages" page (13+): res/resources.properties names the language of values/,
        // the others are the values-* folders.
        generateLocaleConfig = true
        // Only these: Android chooses the language among all that the APK has texts for, and the libraries have 80 more.
        // tl is the older code for Filipino, which AndroidX uses.
        localeFilters += listOf("en", "de", "fr", "it", "pt", "es", "ru", "pl", "ja", "nl", "fil", "tl", "ar", "ro", "cs", "zh-rCN", "sk")
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/versions/9/OSGI-INF/MANIFEST.MF")
        // WireGuard's parts for rooted phones; the app uses libwg-go.so alone.
        // Packed, they make the download half as large.
        jniLibs.useLegacyPackaging = true
        jniLibs.excludes += setOf("**/libwg.so", "**/libwg-quick.so")
    }

    // The language can be changed in the app: a bundle has to bring the texts of all languages along, not only the phone's.
    bundle {
        language { enableSplit = false }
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
    // Links to other sites open in a browser tab over the app (ui/Links.kt).
    implementation(libs.androidx.browser)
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

    // The app's own VPN (vpn/).
    implementation(libs.wireguard.tunnel)
    implementation(libs.tor.android)

    // Signs the helper app that carries a custom app name and icon (privacy/HelperApp.kt).
    implementation(libs.apksig)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

/** Copies the helper-app templates built by :stub into the assets as helper/<kind>.apk (see privacy/HelperApp.kt). */
abstract class PackHelperTemplates : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val templates: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun pack() {
        val dir = outputDir.get().asFile.resolve("helper")
        dir.deleteRecursively()
        dir.mkdirs()
        // stub-<kind>-release-unsigned.apk → <kind>.apk
        templates.files.forEach { it.copyTo(dir.resolve(it.name.removePrefix("stub-").substringBefore('-') + ".apk")) }
    }
}

androidComponents {
    onVariants { variant ->
        val stubBuild = project(":stub").layout.buildDirectory
        val pack = tasks.register<PackHelperTemplates>("pack${variant.name.replaceFirstChar(Char::uppercase)}HelperTemplates") {
            listOf("adaptive", "plain").forEach { kind ->
                templates.from(stubBuild.file("outputs/apk/$kind/release/stub-$kind-release-unsigned.apk"))
                dependsOn(":stub:assemble${kind.replaceFirstChar(Char::uppercase)}Release")
            }
        }
        variant.sources.assets?.addGeneratedSourceDirectory(pack, PackHelperTemplates::outputDir)
    }
}
