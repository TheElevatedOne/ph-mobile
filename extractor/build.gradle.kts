plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(libs.okhttp)
    implementation(libs.jsoup)
    compileOnly(libs.jspecify)
    testCompileOnly(libs.jspecify)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}

tasks.test {
    // Optional: run FilterEngineTest.realLists against downloaded filter lists (-PfilterLists=/dir).
    systemProperty("filterLists", (findProperty("filterLists") as String?).orEmpty())
    testLogging { showStandardStreams = true }
}
