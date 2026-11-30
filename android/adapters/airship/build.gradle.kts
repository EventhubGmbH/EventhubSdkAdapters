// EventhubAirshipAdapter 2.0.1 — the Eventhub SDK 2.0 engagement adapter for Airship (Android).
// Supported: Airship Android 19.x, 20.x and 21.x (tested 19.13.10, 20.12.3, 21.1.0), minSdk 26.
// Copy-in source module (design spec §4.2): include this folder as a Gradle module of your app and
// state your Airship version in gradle.properties (`eventhubAirshipVersion=<x.y.z>`, required) — see
// README.md. Eventhub Core comes from the Maven repository of the Eventhub SDK zip. This build file
// needs no version catalog; the Android and Kotlin plugins are the versions your build declares.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
}

// Kotlin: AGP 9 compiles Kotlin itself (built-in Kotlin, its default) and registers the `kotlin`
// extension; a host on AGP 8, or on AGP 9 with `android.builtInKotlin=false`, has no `kotlin`
// extension here and gets the Kotlin Android plugin at the version its build declares.
if (extensions.findByName("kotlin") == null) {
    apply(plugin = "org.jetbrains.kotlin.android")
}

/**
 * The Airship lines this source supports → the folder holding the code written against that line's
 * API (EH-2526 Phase 8, decision 3's split + Ben's decision C). One table, one place: a new API
 * family is one folder and one row. A family folder may hold all provider-facing code; today it is
 * the entry point only (`UAirship` on 19; the static `Airship` object on 20 / 21, where `UAirship`
 * is deprecated as a whole).
 */
val airshipFamilies: List<Pair<IntRange, String>> = listOf(
    19..19 to "airship19",
    20..21 to "airship20",
)

/**
 * The Airship version the host app uses — **required** (decision C): one line in the host's
 * `gradle.properties`. A Gradle module resolves its own classpath, so without it the adapter would
 * compile against a version of its own choosing instead of the host's. The module pins exactly this
 * version (strictly) and compiles against it; the constraint reaches the host's graph, so a host
 * whose Airship differs fails resolution instead of mixing versions.
 */
val airshipVersion: String = run {
    val supported = airshipFamilies.flatMap { (majors, _) -> majors.toList() }.joinToString(", ") { "$it.x" }
    val addLine = "Add the line `eventhubAirshipVersion=<the Airship version your app uses, e.g. 21.1.0>` " +
        "to your gradle.properties (supported: Airship $supported)."
    val stated = providers.gradleProperty("eventhubAirshipVersion").orNull?.trim()
    when {
        stated.isNullOrEmpty() ->
            throw GradleException("eventhub-airship-adapter: eventhubAirshipVersion is missing. $addLine")
        !Regex("""\d+\.\d+\.\d+""").matches(stated) ->
            throw GradleException("eventhub-airship-adapter: eventhubAirshipVersion=$stated is not a version x.y.z. $addLine")
        airshipFamilies.none { (majors, _) -> stated.substringBefore('.').toInt() in majors } ->
            throw GradleException("eventhub-airship-adapter: Airship $stated is not supported (eventhubAirshipVersion=$stated). $addLine")
        else -> stated
    }
}

/** The family folder compiled into `main` for [airshipVersion]. */
val airshipFamily: String = airshipFamilies.first { (majors, _) -> airshipVersion.substringBefore('.').toInt() in majors }.second

/** The host's usual Airship modules: held at [airshipVersion] where the host has them. */
val airshipHostModules = listOf("urbanairship-fcm", "urbanairship-automation", "urbanairship-message-center")

// The typed DSL interface: the `android { }` accessor is deprecated under AGP 9 (a warning in every
// host that compiles this script).
configure<com.android.build.api.dsl.LibraryExtension> {
    namespace = "com.eventhubhq.adapters.airship"
    // Airship 20 and 21 carry `minCompileSdk = 36` in their AAR metadata.
    compileSdk = 36

    defaultConfig {
        // Core's floor; Airship 21's own floor is 26 as well.
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // The `kotlin` source set: AGP 9's built-in Kotlin compiles it but not a folder
    // added to `java`; the Kotlin Android plugin (AGP 8, or AGP 9 with builtInKotlin=false) reads both.
    sourceSets.getByName("main").kotlin.directories.add("src/$airshipFamily/java")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        // ScaffoldTest checks that the family folder of the stated version is the one compiled.
        unitTests.all { it.systemProperty("eventhub.airshipFamily", airshipFamily) }
    }
}

extensions.configure<org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension>("kotlin") {
    // The adapter's public surface is exactly one class and its constructor (decision 7).
    explicitApi()

    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

dependencies {
    // Eventhub Core, from the Maven repository of the Eventhub SDK zip (README of the SDK).
    implementation("com.eventhubhq:eventhub-core:2.0.1")
    // Core's coroutines pin (the identity StateFlow).
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.urbanairship.android:urbanairship-core") {
        version { strictly(airshipVersion) }
        because("eventhubAirshipVersion: the host's Airship, compiled against exactly")
    }
    constraints {
        // Constraints add no module: they hold the host's own Airship modules at the same version.
        airshipHostModules.forEach { module ->
            implementation("com.urbanairship.android:$module") {
                version { strictly(airshipVersion) }
                because("eventhubAirshipVersion: one Airship version across the host's modules")
            }
        }
    }
    // The host's usual module set on the test classpath, so the matrix sees the whole graph.
    airshipHostModules.forEach { testImplementation("com.urbanairship.android:$it:$airshipVersion") }

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")

    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test:runner:1.5.2")
}
