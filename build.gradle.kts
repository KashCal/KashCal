// AGP compiles Kotlin with the kotlin-gradle-plugin it depends on (2.2.10 for AGP 9.4)
// unless a newer one is on this classpath. Without this, the catalog's `kotlin` version
// sets only the stdlib and the Compose and serialization plugins.
buildscript {
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:${libs.versions.kotlin.get()}")
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.androidx.baselineprofile) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.dokka)
}
