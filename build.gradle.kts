plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

// A test that hangs must not hold up the build. On a build server the log names every test as it starts, so the last one is the
// one that hung.
subprojects {
    tasks.withType<Test>().configureEach {
        timeout = java.time.Duration.ofMinutes(5)
        if (providers.environmentVariable("CI").isPresent) testLogging { events("started", "failed") }
    }
}
