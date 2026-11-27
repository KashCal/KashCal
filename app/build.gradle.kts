import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    id("kotlin-parcelize")
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kover)
    alias(libs.plugins.dokka)
    alias(libs.plugins.kotlin.serialization)
}

composeCompiler {
    stabilityConfigurationFiles.add(rootProject.layout.projectDirectory.file("stability_config.conf"))
    reportsDestination = layout.buildDirectory.dir("compose_compiler")
    metricsDestination = layout.buildDirectory.dir("compose_compiler")
    // Kotlin 2.3's compose compiler plugin resolves a `compose-group-mapping`
    // artifact at a version taken from getKotlinPluginVersion(project), which
    // comes out as the unpublished "2.2.10" in this build environment. The
    // mapping file only improves release-build stack traces, so it stays off.
    includeComposeMappingFile = false
}

// Load version from version.properties
val versionProps = Properties().apply {
    rootProject.file("version.properties").inputStream().use { load(it) }
}

// Load local.properties for signing config (optional)
val localProps = Properties().apply {
    val localPropsFile = rootProject.file("local.properties")
    if (localPropsFile.exists()) {
        localPropsFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "org.onekash.kashcal"
    compileSdk = 37

    // Leave out the encrypted dependency metadata, which only Google can read.
    // F-Droid and IzzyOnDroid require this for transparency.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    defaultConfig {
        applicationId = "org.onekash.kashcal"
        minSdk = 31
        targetSdk = 37
        versionCode = versionProps.getProperty("VERSION_CODE").toInt()
        versionName = versionProps.getProperty("VERSION_NAME")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Room schema export for migrations
        ksp {
            arg("room.schemaLocation", "$projectDir/schemas")
            arg("room.generateKotlin", "true")
        }
    }

    // Expose Room's exported schemas as assets so `MigrationTestHelper` can
    // load `<dbClass>/<version>.json` and validate the identityHash after each
    // migration. The Robolectric test (`MigrationHashValidationTest`) reads
    // `mergeDebugAssets`, which AGP sources from the `main` and `debug` source
    // sets but not from `test`. Wiring them into `debug` and `androidTest`
    // keeps them out of release APKs.
    sourceSets {
        getByName("androidTest") {
            assets.srcDirs("$projectDir/schemas")
        }
        getByName("debug") {
            assets.srcDirs("$projectDir/schemas")
        }
    }

    signingConfigs {
        // Release signing: env vars (CI) first, then local.properties
        val keystorePath = System.getenv("KEYSTORE_FILE") ?: localProps.getProperty("KEYSTORE_FILE")
        val keystorePassword = System.getenv("KEYSTORE_PASSWORD") ?: localProps.getProperty("KEYSTORE_PASSWORD")
        val keyAliasValue = System.getenv("KEY_ALIAS") ?: localProps.getProperty("KEY_ALIAS")
        val keyPasswordValue = System.getenv("KEY_PASSWORD") ?: localProps.getProperty("KEY_PASSWORD")

        if (keystorePath != null && keystorePassword != null &&
            keyAliasValue != null && keyPasswordValue != null &&
            file(keystorePath).exists()) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = keystorePassword
                keyAlias = keyAliasValue
                keyPassword = keyPasswordValue
                // The release APK carries only a v3 signature: minSdk 31 is above v3's
                // API-28 floor, so no v1/v2 fallback is written. v3 is the prerequisite
                // for future key rotation.
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // Null when no release signing config exists (F-Droid builds unsigned)
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlin {
        compilerOptions {
            jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21
            // Opt into Kotlin 2.4's default annotation target for constructor
            // params: an annotation applies to the param and to the backing
            // property or field. That matches the intent for @Inject, @Volatile,
            // @Immutable and others at ~36 sites in this project (warning KT-73255).
            freeCompilerArgs.add("-Xannotation-default-target=param-property")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        // Auto-generate the LocaleConfig from the values-* resource folders and
        // wire it into the merged manifest, so all supported languages appear in
        // the Android 13+ system per-app language picker. The default
        // (unqualified) locale is declared in app/src/main/res/resources.properties.
        generateLocaleConfig = true
    }

    packaging {
        dex {
            useLegacyPackaging = true
        }
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "META-INF/DEPENDENCIES"
            excludes += "META-INF/LICENSE*"
            excludes += "META-INF/NOTICE*"
            // ical4j brings duplicate service files - use pickFirst instead of excluding
            // This preserves ServiceLoader functionality needed by ical4j 4.x
            pickFirsts += "META-INF/services/net.fortuna.ical4j.model.ComponentFactory"
            pickFirsts += "META-INF/services/net.fortuna.ical4j.model.PropertyFactory"
            pickFirsts += "META-INF/services/net.fortuna.ical4j.model.ParameterFactory"
            pickFirsts += "META-INF/services/net.fortuna.ical4j.validate.CalendarValidatorFactory"
            pickFirsts += "META-INF/services/java.time.zone.ZoneRulesProvider"
        }
    }

    lint {
        // NonNullableMutableLiveDataDetector crashed with NoClassDefFoundError in
        // lifecycle-runtime-ktx 2.8.7 lint. The app code uses no LiveData.
        disable += "NullSafeMutableLiveData"
        // Bare-label plurals (e.g., "Calendar"/"Calendars") intentionally omit %d
        disable += "ImpliedQuantity"
        // Strings with %d that could be plurals: most are always >1 or use
        // adjectives that don't inflect ("new", "updated", "more")
        disable += "PluralsCandidate"
        // Fail the build on missing content descriptions on interactive/image
        // elements. Compose coverage is limited (these checks mostly target
        // View/XML), but promoting them to error guards the widgets and any
        // future XML layouts against unlabeled controls.
        error += "ContentDescription"
        error += "ClickableViewAccessibility"
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            all {
                // Disable the C2 JIT compiler: it crashes on Robolectric's SQLite shadow bytecode
                // See: https://github.com/corretto/corretto-17/issues
                it.jvmArgs("-XX:TieredStopAtLevel=1", "-XX:ReservedCodeCacheSize=512m")
                // CI runs two forks on a 16 GB runner beside the Gradle daemon; 1g runs out there.
                it.maxHeapSize = "2g"
                // A fork that runs out of heap writes its dump here, and CI uploads it.
                val heapDumps = layout.buildDirectory.dir("heapdumps").get().asFile
                it.jvmArgs("-XX:+HeapDumpOnOutOfMemoryError", "-XX:HeapDumpPath=$heapDumps")
                it.doFirst { heapDumps.mkdirs() }

                // Exclude integration tests (real servers) by default.
                // Run with: ./gradlew testDebugUnitTest -Pintegration
                if (!project.hasProperty("integration")) {
                    it.exclude("**/integration/**")
                    it.maxParallelForks =
                        (Runtime.getRuntime().availableProcessors() - 2).coerceAtLeast(1)
                } else {
                    it.maxParallelForks =
                        (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)
                }

                // Forward opt-in test switches from Gradle -P properties into the test-fork JVM
                // (a daemon-side -D does not reach the fork). Screenshot capture is a no-op when
                // none is present, so the normal sweep stays fast. Record:
                // -Proborazzi.test.record=true; verify (the CI gate): -Proborazzi.test.verify=true.
                listOf(
                    "roborazzi.test.record",
                    "roborazzi.test.verify",
                    "roborazzi.test.compare",
                    // Month-widget translation fuzz: -Pmonthwidget.fuzz.seed / .iterations.
                    "monthwidget.fuzz.seed",
                    "monthwidget.fuzz.iterations",
                    // Quick Add random-phrase test: -Pquickadd.fuzz.seed / .iterations.
                    "quickadd.fuzz.seed",
                    "quickadd.fuzz.iterations",
                    // Print sample documents for a browser's print preview: -Pprint.dumpDir=<dir>.
                    "print.dumpDir",
                    // Migration reference fixtures: -Pkashcal.migrationDumps.record=true rewrites
                    // them; -Pkashcal.migrationSeeds.dir=<dir> writes each schema version's seed
                    // SQL for the emulator upgrade check; -Pkashcal.dump.dir=<dir> dumps every
                    // database pulled from the emulator into that directory.
                    "kashcal.migrationDumps.record",
                    "kashcal.migrationSeeds.dir",
                    "kashcal.dump.dir",
                ).forEach { key ->
                    if (project.hasProperty(key)) {
                        it.systemProperty(key, project.property(key).toString())
                    }
                }
                // The migration tooling switches write files (reference dumps, seed SQL, dumps of
                // pulled databases), so a run with one set is never up to date or taken from the
                // build cache; otherwise a repeated run would skip writing them.
                val toolingKeys =
                    listOf("kashcal.migrationDumps.record", "kashcal.migrationSeeds.dir", "kashcal.dump.dir")
                if (toolingKeys.any { key -> project.hasProperty(key) }) {
                    it.outputs.upToDateWhen { false }
                    it.outputs.cacheIf { false }
                }
                // Property tests (PropertyRuns): -Pkashcal.propertySeed=<seed>|random replays a
                // printed seed or draws a new one, -Pkashcal.propertyIterations=<n> multiplies the
                // iterations. Never up to date while set, so a repeated random run draws again.
                listOf("kashcal.propertySeed", "kashcal.propertyIterations").forEach { key ->
                    if (project.hasProperty(key)) {
                        it.systemProperty(key, project.property(key).toString())
                        it.outputs.upToDateWhen { false }
                    }
                }
            }
        }
    }
}

// Disable release unit tests: identical to debug, and they double test time
tasks.matching { it.name == "testReleaseUnitTest" }.configureEach {
    enabled = false
}

dependencies {
    // AndroidX Core
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)

    // Biometric / device-credential auth for the optional app lock
    implementation(libs.androidx.biometric)

    // Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)

    // Material (XML themes for edge-to-edge)
    implementation(libs.google.material)

    // Room 3
    implementation(libs.androidx.room3.runtime)
    // AndroidSQLiteDriver: Room opens the database on the phone's own SQLite through it.
    implementation(libs.androidx.sqlite.framework)
    ksp(libs.androidx.room3.compiler)
    // WorkManager keeps its own database on Room 2 (work-runtime declares an older
    // room-runtime). Room 3 lives in another package, so both can sit in the app; this raises
    // WorkManager's copy to at least the Room 2 release the app has shipped with.
    constraints {
        implementation(libs.androidx.room2.runtime)
    }

    // Coroutines
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)

    // Immutable Collections (Compose recommended)
    implementation(libs.kotlinx.collections.immutable)

    // Hilt
    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    ksp(libs.hilt.compiler)

    // JSON
    implementation(libs.kotlinx.serialization.json)

    // iCal Parsing (RFC 5545): in-tree subproject that wraps ical4j
    implementation(project(":icaldav-core"))

    // vCard Parsing (RFC 2426 / RFC 6350): in-tree pure-JVM subproject that
    // quarantines the vCard library behind a compile boundary
    implementation(project(":vcard-core"))

    // HTTP Client
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)

    // DataStore & Security
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.security.crypto)

    // WorkManager
    implementation(libs.androidx.work.runtime)
    implementation(libs.hilt.work)
    ksp(libs.hilt.work.compiler)

    // Glance (App Widgets)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)

    // MaterialKolor (seed -> M3 ColorScheme).
    // Exclude its Compose Multiplatform transitives: the app supplies the androidx
    // Compose equivalents, and MaterialKolor's CMP graph otherwise drags
    // androidx.compose.material3 up to an alpha (1.5.0-alpha08) past the pinned BOM.
    implementation(libs.materialkolor) {
        exclude(group = "org.jetbrains.compose.material3")
        exclude(group = "org.jetbrains.compose.runtime")
        exclude(group = "org.jetbrains.compose.ui")
        exclude(group = "org.jetbrains.compose.foundation")
        exclude(group = "org.jetbrains.compose.animation")
    }

    // Testing - Unit
    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.turbine)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.arch.core.testing)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.room3.testing)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.okhttp.tls)
    testImplementation("net.sf.kxml:kxml2:2.3.0")  // XmlPullParser for JVM tests
    testImplementation(libs.androidx.glance.testing)
    testImplementation(libs.androidx.glance.appwidget.testing)
    // lib-recur is test-only: the RRULE cross-engine oracle behind
    // LibRecurParityEngine, checked against ical4j in the parity tests.
    // Production recurrence runs on icaldav-core (since v23.6.20).
    testImplementation(libs.lib.recur)
    // Compose UI tests under Robolectric, for example EventCardTest. Test-only;
    // not shipped. Mirrors the androidTest counterparts below.
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.ui.test.junit4)
    testImplementation(libs.androidx.ui.test.manifest)

    // Roborazzi screenshot tests: JVM-side capture (Robolectric native graphics),
    // no emulator or device. Libraries only, no Gradle plugin, to avoid coupling
    // to the AGP variant API on this bleeding-edge toolchain.
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)

    // Property tests (checkAll, generators, shrinking), run from JUnit 4 tests through
    // PropertyRuns. The excluded modules aren't needed by checkAll: a bytecode agent with native
    // access (kotlinx-coroutines-debug pulls byte-buddy and jna), classpath scanning
    // (classgraph), an XML serialization stack (xmlutil), regex-driven generators (rgxgen, for
    // Arb.stringPattern) and assertion diffs (java-diff-utils, for Kotest's matchers).
    testImplementation(libs.kotest.property) {
        exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-coroutines-debug")
        exclude(group = "io.github.pdvrieze.xmlutil")
        exclude(group = "io.github.classgraph")
        exclude(group = "com.github.curious-odd-man")
        exclude(group = "community.flock.kotlinx.rgxgen")
        exclude(group = "io.github.java-diff-utils")
    }

    // Testing - Instrumented
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    androidTestImplementation(libs.androidx.ui.test.junit4.accessibility)

    // Debug
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}

// Kover code coverage configuration
kover {
    reports {
        // Configure filters for coverage
        filters {
            excludes {
                // Exclude generated code
                classes(
                    // Hilt generated
                    "*_HiltModules*",
                    "*_Factory*",
                    "*_MembersInjector*",
                    "Hilt_*",
                    "*_GeneratedInjector",
                    // Room generated
                    "*_Impl",
                    "*_Impl\$*",
                    // BuildConfig and R classes
                    "*.BuildConfig",
                    "*.R",
                    "*.R\$*",
                    // Compose generated
                    "*ComposableSingletons*",
                    // Data classes (usually just POJOs)
                    "*.entity.*",
                    "*.model.*"
                )
                // Exclude specific packages
                packages(
                    "hilt_aggregated_deps",
                    "dagger.hilt.internal.aggregatedroot.codegen"
                )
            }
        }
    }
}
