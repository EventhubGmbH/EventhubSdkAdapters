// EventhubEmarsysAdapter 2.0.0 — the Eventhub SDK 2.0 engagement adapter for Emarsys (Android).
// Supported: Emarsys Android 3.10.x and 3.11.x except 3.11.1 (tested 3.10.2, 3.11.4), minSdk 26.
// Copy-in source module (design spec §4.2): include this folder as a Gradle module of your app and
// state your Emarsys version in gradle.properties (`eventhubEmarsysVersion=<x.y.z>`, required) — see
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
 * The Emarsys lines this source supports (`major.minor`) → the API family they share (EH-2526
 * Phase 9, decision 2). One table, one place: a new API family is one row and one folder
 * `src/<family>/java` holding the code written against it (added to `main` below). Today every
 * supported line shares one API, so the family folder is empty and the live gateway lives in `main`.
 */
val emarsysFamilies: List<Pair<List<String>, String>> = listOf(
    listOf("3.10", "3.11") to "emarsys3",
)

/** Versions inside a supported line that are refused (3.11.1: a known setup crash, fixed in 3.11.2). */
val refusedEmarsysVersions: Set<String> = setOf("3.11.1")

/**
 * The Emarsys version the host app uses — **required** (decision 2): one line in the host's
 * `gradle.properties`. A Gradle module resolves its own classpath, so without it the adapter would
 * compile against a version of its own choosing instead of the host's. The module pins exactly this
 * version (strictly) and compiles against it; the constraint reaches the host's graph, so a host
 * whose Emarsys differs fails resolution or is aligned instead of mixing versions.
 */
val emarsysVersion: String = run {
    val supported = emarsysFamilies.flatMap { (lines, _) -> lines }.joinToString(", ") { "$it.x" }
    val addLine = "Add the line `eventhubEmarsysVersion=<the Emarsys SDK version your app uses, e.g. 3.11.4>` " +
        "to your gradle.properties (supported: Emarsys $supported, except ${refusedEmarsysVersions.joinToString()})."
    val stated = providers.gradleProperty("eventhubEmarsysVersion").orNull?.trim()
    when {
        stated.isNullOrEmpty() ->
            throw GradleException("eventhub-emarsys-adapter: eventhubEmarsysVersion is missing. $addLine")
        !Regex("""\d+\.\d+\.\d+""").matches(stated) ->
            throw GradleException("eventhub-emarsys-adapter: eventhubEmarsysVersion=$stated is not a version x.y.z. $addLine")
        stated in refusedEmarsysVersions ->
            throw GradleException("eventhub-emarsys-adapter: Emarsys $stated is not supported (eventhubEmarsysVersion=$stated; a known setup crash, use a later patch). $addLine")
        emarsysFamilies.none { (lines, _) -> stated.substringBeforeLast('.') in lines } ->
            throw GradleException("eventhub-emarsys-adapter: Emarsys $stated is not supported (eventhubEmarsysVersion=$stated). $addLine")
        else -> stated
    }
}

/** The API family of [emarsysVersion]. */
val emarsysFamily: String = emarsysFamilies.first { (lines, _) -> emarsysVersion.substringBeforeLast('.') in lines }.second

/** The host's Emarsys push modules: held at [emarsysVersion] where the host has them. */
val emarsysHostModules = listOf("emarsys-firebase", "emarsys-huawei")

// The typed DSL interface: the `android { }` accessor is deprecated under AGP 9 (a warning in every
// host that compiles this script).
configure<com.android.build.api.dsl.LibraryExtension> {
    namespace = "com.eventhubhq.adapters.emarsys"
    compileSdk = 36

    defaultConfig {
        // Core's floor; Emarsys's own is 24.
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // The `kotlin` source set: AGP 9's built-in Kotlin compiles it but not a folder
    // added to `java`; the Kotlin Android plugin (AGP 8, or AGP 9 with builtInKotlin=false) reads both.
    sourceSets.getByName("main").kotlin.directories.add("src/$emarsysFamily/java")

    // Every Emarsys AAR declares `coreLibraryDesugaringEnabled=true` (desugar_jdk_libs_nio 2.1.5) in
    // its AAR metadata: an APK that contains Emarsys — the host app, and this module's test APK —
    // must enable core library desugaring (EH-2526 Phase 9.2).
    compileOptions.isCoreLibraryDesugaringEnabled = true

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.all { it.systemProperty("eventhub.emarsysFamily", emarsysFamily) }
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
    implementation("com.eventhubhq:eventhub-core:2.0.0")
    // Core's coroutines pin (the identity StateFlow).
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.emarsys:emarsys-sdk") {
        version { strictly(emarsysVersion) }
        because("eventhubEmarsysVersion: the host's Emarsys, compiled against exactly")
    }
    constraints {
        // Constraints add no module: they hold the host's own Emarsys modules at the same version.
        emarsysHostModules.forEach { module ->
            implementation("com.emarsys:$module") {
                version { strictly(emarsysVersion) }
                because("eventhubEmarsysVersion: one Emarsys version across the host's modules")
            }
        }
    }
    // The host's usual push module on the test classpath, so the matrix sees the whole graph.
    testImplementation("com.emarsys:emarsys-firebase:$emarsysVersion")

    // The desugaring library the Emarsys AARs name (test APK only; a host app declares its own).
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")

    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test:runner:1.5.2")
}
