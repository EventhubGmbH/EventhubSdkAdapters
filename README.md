# Eventhub SDK Adapters — 2.0.1

The open-source **engagement adapters** of the Eventhub SDK 2.0: small source folders you copy into
your app to connect the Eventhub Core to the Airship or Emarsys SDK your app already runs. The
compiled Core itself is **provided by Eventhub (Google Drive)** and is not in this repository:
one zip per platform — `eventhub-sdk-iOS-v2.0.1.zip` (`EventhubCore.xcframework` with the
`EventhubSDK` wrapper, the Swift package manifest, the podspec and the integration guide) and
`eventhub-sdk-Android-v2.0.1.zip` (a local Maven repository with `com.eventhubhq:eventhub-core`
and the integration guide).

> This branch (`master`) is **release-only**: every commit is made by Eventhub's release lane, one
> per release, tagged `2.x.y` — the tag is the Core version the adapters were built against. Report
> issues to Eventhub instead of opening pull requests here. The same repository is mirrored at
> `hhhc/EventhubSdkAdapters` (the agency's working copy, identical content); this one,
> `EventhubGmbH/EventhubSdkAdapters`, is the one to link.

## This tag

| | |
|---|---|
| Core version | **2.0.1** — use the adapters of this tag with `eventhub-sdk-iOS-v2.0.1.zip` and `eventhub-sdk-Android-v2.0.1.zip` (same number) |
| Where the Core is | provided by Eventhub (Google Drive), one folder per platform: the zip, the integration guide (`README_Eventhub_SDK_iOS_v<version>.pdf` / `README_Eventhub_SDK_Android_v<version>.pdf`) and `checksums.txt` (SHA-256 of the zip) |
| iOS Airship adapter | `ios/Adapters/Airship/` — Airship iOS **19.x, 20.x, 21.x**, one source |
| iOS Emarsys adapter | `ios/Adapters/Emarsys/` — Emarsys iOS **3.10.x** |
| Android Airship adapter | `android/adapters/airship/` — Airship Android **19.x, 20.x and 21.x**; you state your version in `gradle.properties` (`eventhubAirshipVersion`) |
| Android Emarsys adapter | `android/adapters/emarsys/` — Emarsys Android **3.10.x and 3.11.x, except 3.11.1**; you state your version in `gradle.properties` (`eventhubEmarsysVersion`) |
| Built with (iOS) | Core: Xcode 26.6, **iOS 15+**; adapters: Swift 5 and Swift 6 language mode; consumer-tested with Xcode 26.6 and 27.2 |
| Requirements (Android) | minSdk 26, Java 17, Kotlin 2.2 or later; consumer-tested with AGP 9.3 and AGP 8.13 — each adapter's README names the compileSdk and Kotlin its engagement SDK needs |

## How the pieces fit

- **Core** (`EventhubCore`, in the zip) — a closed, compiled static XCFramework: geofencing, location,
  the anonymous id, consent, Eventhub analytics and the WebView URL contract. It contains **no**
  Airship, Emarsys or Segment code; your app compiles the Segment stack Core was built against
  (analytics-swift 1.7.1, sovran-swift 1.1.2, jsonsafeencoding-swift 2.0.0 — the zip's package and
  podspec pin them).
  On Android, Core is `com.eventhubhq:eventhub-core`, a closed, compiled Android library (AAR) in the
  zip's local Maven repository `eventhub-maven/`; it contains **no** Airship or Emarsys code either.
- **Adapters** (this repository, and the same folders inside the zip) — an adapter implements Core's
  `EngagementProvider` port for one engagement SDK. Because it is compiled in your app against the
  Airship / Emarsys version you pin, nothing is bundled twice and no version lock applies; you can read,
  diff and patch it.
- **Your app** owns its engagement SDK: `Airship.takeOff` / `Emarsys.setup`, push permission and
  notification registration stay in your code. The SDK never prompts the user for anything on its own.

## Install on iOS

1. **Get the Core.** Download `eventhub-sdk-iOS-v2.0.1.zip` from the folder Eventhub shares with you,
   compare it with `checksums.txt`, unzip it into your app repository (for example `Vendor/EventhubSDK/`)
   and follow its `README.md` for one of the three paths — **local Swift package** (recommended), **manual**
   XCFrameworks, or the **`:path` pod** for React Native apps on CocoaPods. The zip carries the same
   adapter folders as this tag, so one download is complete.
2. **Copy the adapter** of the same version into your app:

   | Your app | Where the adapter folder goes | Import |
   |---|---|---|
   | SwiftPM (local package) | a target or local Swift package of its own, depending on `EventhubSDK` and `AirshipCore` / `EmarsysSDKLibrary` | as shipped |
   | Manual (XCFrameworks) | the app target | as shipped |
   | CocoaPods with the Airship pod (`@ua/react-native-airship` ≤ 26 → Airship 20; 21 has no pod) | the app target | `import AirshipCore` → `import AirshipKit` in `AirshipChannelGateway.swift` |
   | CocoaPods with `@ua/react-native-airship` 27 (Airship 21 via SwiftPM, dynamic frameworks, Xcode 27) | the app target | as shipped (`AirshipCore`) |
   | Emarsys, any path | the app target or a target of its own | as shipped (`EmarsysSDK`) |

   The folder to copy is `ios/Adapters/<Provider>/Sources/Eventhub<Provider>Adapter/` (Airship: four files,
   Emarsys: five). Every internal name carries the provider prefix, so both adapters, or an adapter and
   your own code, can share one target.
3. **Attach it at launch**, after your engagement SDK is up:

   ```swift
   import AirshipKit      // SwiftPM: import AirshipCore
   import EventhubSDK

   // application(_:didFinishLaunchingWithOptions:), on the main thread:
   try Airship.takeOff(airshipConfig)                                           // yours, first
   Eventhub.configure(CoreOptions(engagement: AirshipEngagementProvider()))     // then Eventhub
   ```

   Emarsys: `Emarsys.setup(config:)` **before** `Eventhub.configure(CoreOptions(engagement:
   EmarsysEngagementProvider(visitedRetentionDays: …)))`. Without an adapter Core runs with
   `NoopEngagementProvider` and never touches your engagement SDK.

Everything else — what your app must provide (Info.plist keys, the `location` background mode, push, a
consent decision), `start` / `stop` / `reset`, consent, the WebView URL contract, the public API,
troubleshooting and the migration from 1.x — is in the integration guide inside the zip
(`README.md` and `README_Eventhub_SDK_iOS_v<version>.pdf`).

## Install on Android

1. **Get the Core.** Download `eventhub-sdk-Android-v2.0.1.zip` from the folder Eventhub shares with
   you, compare it with `checksums.txt`, unzip it into your app repository (for example
   `vendor/eventhub-sdk/`) and follow its `README.md`: add its local Maven repository `eventhub-maven/`
   in `settings.gradle.kts` and `implementation("com.eventhubhq:eventhub-core:2.0.1")` in your app
   module. The zip carries the same adapter folders as this tag (`adapters/`), so one download is complete.
2. **Copy the adapter** of the same version into your project — for Airship `android/adapters/airship/`,
   e.g. as `eventhub-airship-adapter/` — include it as a Gradle module and state the Airship version
   your app uses (one required line):

   ```kotlin
   // settings.gradle.kts
   include(":eventhub-airship-adapter")
   project(":eventhub-airship-adapter").projectDir = file("eventhub-airship-adapter")
   ```

   ```properties
   # gradle.properties — required: the Airship version your app uses
   eventhubAirshipVersion=21.1.0
   ```

   ```kotlin
   // app/build.gradle.kts
   implementation(project(":eventhub-airship-adapter"))
   ```

   The module's `build.gradle.kts` needs no change; it compiles against exactly the version you state, and
   a missing or unsupported value stops the build with a message naming the line to add. Emarsys works
   the same way with `android/adapters/emarsys/` and `eventhubEmarsysVersion`.
3. **Attach it at launch**, after your engagement SDK is up:

   ```kotlin
   // Application.onCreate(), on the main thread — Airship 20.x / 21.x
   Airship.takeOff(this, options) {                          // yours — the adapter never calls it
       Airship.push.userNotificationsEnabled = true          // push is yours too
   }
   Eventhub.configure(this, CoreOptions(engagement = AirshipEngagementProvider()))
   ```

   (On Airship 19: `UAirship.takeOff(this, options) { airship ->
   airship.pushManager.userNotificationsEnabled = true }`.) Emarsys: `Emarsys.setup(config)` **before**
   `Eventhub.configure(this, CoreOptions(engagement = EmarsysEngagementProvider(this,
   visitedRetentionDays = …)))`, on every launch.

Everything else — what your app must provide (permissions, the background-location disclosure),
`configure` / `start` / consent / the WebView URL, the public API, troubleshooting and the migration
from 1.x — is in the integration guide `README_Eventhub_SDK_Android_v<version>.pdf`.

## The adapters

Each folder has a README with the host duties, the call order, the exact tag / event semantics and
the differences to 1.x.

- **Airship** — `AirshipEngagementProvider()`. `Airship.takeOff` before `Eventhub.configure` (the
  adapter also queues work for a later take-off, e.g. from JavaScript in a React Native app). Tags
  `<slug>_<placeId>_<appId>` ("visited") and `live_<slug>_<placeId>_<appId>` ("inside"), custom events
  `eventhub_custom_entry_event` / `eventhub_custom_exit_event` — the 1.x names, so existing segments
  and automations keep working. New: no automation events for state found at an app restart.
- **Emarsys** — `EmarsysEngagementProvider(visitedRetentionDays:)`. `Emarsys.setup(config:)` **before**
  `Eventhub.configure` (Emarsys drops earlier calls silently). Custom events `eventhub_geofence_enter`
  / `_exit` and `eventhub_place_visited` once per place and retention window. Keep Emarsys's own
  geofencing disabled unless Core's geofencing policy is `.off` — it would stop Core's regions.
- **Android** — the same two adapters as copy-in Gradle modules in `android/adapters/`, with the same
  tag and event names: `AirshipEngagementProvider()` (Airship's `takeOff` is asynchronous on Android; the
  adapter holds early work until Airship reports ready) and `EmarsysEngagementProvider(context,
  visitedRetentionDays)` (`Emarsys.setup` first — on Android Emarsys rejects earlier calls, and the
  enter / exit events of that window are lost). Each module's README has the supported versions, the
  host duties and the exact tag / event semantics.
- **Your own** — implement `EngagementProvider` (`identity`, `start`, `stop`, `setTrackingConsent`,
  `onGeofence`, `syncOccupancy`, `cancelPending`, `reset`); the two adapters are the reference.

An adapter is not a package: there is no package-manager update path. When you upgrade the SDK, copy
the folder of the new tag again — the tag always equals the Core version in the zip's name.

## Versions and support

- One release = one tag `2.x.y` here and the Core zips of the same number from Eventhub
  (`eventhub-sdk-iOS-v2.x.y.zip`, `eventhub-sdk-Android-v2.x.y.zip`) — the same number for iOS and
  Android; a fix for one platform still bumps both. Always pair the adapter folder
  and the Core of the **same** version.
- Within a major, the host API and the adapter port are stable; adapters keep compiling against the
  engagement SDK ranges in the table above as those SDKs move.
- Each adapter's README lists the exact engagement SDK versions it was tested with; `CHANGELOG.md`
  lists what changed per release. A new tag here means a new Core version is available from Eventhub.

## Changelog, license, contact

- `CHANGELOG.md` — what changed per release.
- **License.** Everything in this repository — and every source in the zip (adapters, `Package.swift`,
  the wrapper source, the podspecs) — is licensed under the **Apache License 2.0** (`LICENSE`): use it in
  commercial apps, modify it, keep the notice. The compiled Core in the zip (`EventhubCore.xcframework`,
  `EventhubSDK.xcframework`) is provided under your agreement with Eventhub GmbH. The Core contains no
  third-party code; the Segment stack your package manager compiles comes under its own MIT /
  Apache-2.0 licenses.
  On Android likewise: the adapters and every other source in the Android zip are Apache-2.0; the Core
  library (`eventhub-core`) is provided under your agreement with Eventhub GmbH.
- Eventhub GmbH, Bäckerstr. 6, 21244 Buchholz, Germany.
