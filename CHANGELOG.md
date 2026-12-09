# Changelog

All releases of the Eventhub SDK. iOS and Android share the version number; a one-platform fix still
bumps both. Each tag of this repository is the Core version the adapters were built against; the
compiled Core of the same version is provided by Eventhub (Google Drive) as `eventhub-sdk-iOS-v<v>.zip`
and `eventhub-sdk-Android-v<v>.zip`.

## 2.0.2 — analytics events on a relaunch, iOS and Android

A patch release on both platforms: the compiled Core `2.0.2` for iOS and Android and the four copy-in
adapters at the same version. **No API change and no change to the engagement port**; the adapters'
sources are unchanged apart from the version.

- **iOS — no analytics event lost on a relaunch.** When iOS relaunched the terminated app for a region
  crossing, `2.0.0` and `2.0.1` could drop the `geofence` analytics event of that crossing; the event
  your adapter receives (`onGeofence`) was not affected. `2.0.2` holds analytics events until the
  analytics client is ready and delivers each once. Android applies the same rule.
- **Both — one analytics event per crossing.** When the operating system reports a crossing the SDK has
  already recorded, your adapter still receives it, but no second `geofence` analytics event is sent.
- **Both — a consent withdrawal always clears the analytics data.** Setting the tracking consent to
  `false` removes the stored analytics data also when consent is granted again right away.
- **Known limits.** In three cases a crossing reaches your adapter but sends no analytics event: an exit
  that follows a silent "outside" result of the SDK's own location check; a crossing whose earlier event
  never reached analytics; a re-entry after an exit the operating system never reported. An analytics
  event produced just before a consent withdrawal can still be sent if consent is granted again
  immediately. Planned for a later version.
- **Core (Eventhub, Google Drive):** `eventhub-sdk-iOS-v2.0.2.zip` and `eventhub-sdk-Android-v2.0.2.zip`,
  each with its integration guide and `checksums.txt`; requirements as in `2.0.0`.

Update: replace the Core with the `2.0.2` zip (Android: `com.eventhubhq:eventhub-core:2.0.2`) and the
adapter folders with the ones of this tag. No code change in your app.

## 2.0.1 — fixes from the first customer test, iOS and Android

A patch release on both platforms: the compiled Core `2.0.1` for iOS and Android and the four copy-in
adapters at the same version. **No API change and no change to the engagement port**; the adapters'
sources are unchanged apart from the version.

- **iOS — a boundary iOS refuses keeps the places.** When the tournament boundary is larger than iOS can
  monitor, `2.0.0` withdrew every region and reported an exit right after the entry at app start. `2.0.1`
  keeps the places registered; location tracking stays on and on-site is computed from location updates.
- **Android — a repeated `start` reports nothing.** Calling `start` again while the SDK was active made
  `2.0.0` report an exit followed by an entry for every place the user was in. `2.0.1` reports neither;
  calling `start` on every app launch is safe. Android applies the same rule as iOS when the boundary is
  refused for good.
- **Both — the `geofence` analytics event follows the web page.** `lat` / `lng` / `lat_lng` and the new
  `horizontalAccuracy` are the device position (left out when the SDK knows none), the place centre moves
  to the new `place_lat_lng`, and `place_id` is a number. The event your adapter receives (`onGeofence`)
  is unchanged.
- **Core (Eventhub, Google Drive):** `eventhub-sdk-iOS-v2.0.1.zip` and `eventhub-sdk-Android-v2.0.1.zip`,
  each with its integration guide and `checksums.txt`; requirements as in `2.0.0`.

Update: replace the Core with the `2.0.1` zip (Android: `com.eventhubhq:eventhub-core:2.0.1`) and the
adapter folders with the ones of this tag. No code change in your app.

## 2.0.0 — first release, iOS and Android

The first 2.0 release on both platforms: the compiled Core `2.0.0` for iOS and Android and the four
copy-in adapters at the same version. **The engagement port between Core and the adapters is final**:
a change to it from now on is a new major version.

- **Repository:** `ios/Adapters/Airship/` (Airship iOS 19.x, 20.x, 21.x — one source) and
  `ios/Adapters/Emarsys/` (Emarsys iOS 3.10.x); `android/adapters/airship/` (Airship Android 19.x, 20.x,
  21.x) and `android/adapters/emarsys/` (Emarsys Android 3.10.x and 3.11.x, except 3.11.1) as copy-in
  Gradle modules; each adapter with its README; this changelog, the repository README and the
  Apache-2.0 `LICENSE`.
- **iOS Core (Eventhub, Google Drive):** `eventhub-sdk-iOS-v2.0.0.zip` — static, signed
  `EventhubCore.xcframework`, iOS 15+, built with Xcode 26.6 and consumer-tested with Xcode 26.6 and
  27.2; the unzipped root is at once a local Swift package, the CocoaPods pod (`:path`) and the manual
  folder, as in `2.0.0-beta.1`.
- **Android Core (Eventhub, Google Drive):** `eventhub-sdk-Android-v2.0.0.zip` — a local Maven
  repository (`eventhub-maven/`, `com.eventhubhq:eventhub-core:2.0.0`) plus the same adapter folders
  (`adapters/`), its README and `LICENSE`. minSdk 26; compileSdk 35 or later (36 with the Airship
  adapter); Java 17, Kotlin 2.2 or later; consumer-tested with AGP 9.3 (built-in Kotlin and the Kotlin
  Android plugin 2.4) and AGP 8.13 with Kotlin 2.2, debug and minified release builds. The Android
  adapters compile against the Airship or Emarsys version your app states in `gradle.properties`
  (`eventhubAirshipVersion` / `eventhubEmarsysVersion`, required).
- Each zip has its integration guide (`README_Eventhub_SDK_<platform>_v2.0.0.pdf`) and a `checksums.txt`
  with its SHA-256 next to it. The binaries are provided under your agreement with Eventhub GmbH.
- **Not part of this release:** the React Native packages.

Changes against `2.0.0-beta.1` (iOS): the port is frozen — `Transition` is `@frozen` (source
compatible); no other API change. (The texts of the `2.0.0-beta.1` tag call its zip
`EventhubSDK-ios-2.0.0-beta.1.zip`; the file Eventhub handed out is `eventhub-sdk-iOS-v2.0.0-beta.1.zip`.)

Changes against 1.x (Android): the dependency becomes `com.eventhubhq:eventhub-core` from the zip;
`EventhubSdk.initializeSdk(…)` becomes your own Airship `takeOff` + `Eventhub.configure(…)` with an
adapter, `EventhubSdk.start(…)` / `stop(…)` become `Eventhub.start(StartConfig(…))` / `Eventhub.stop()`;
Airship moves from 18 inside the SDK to 19, 20 or 21 in your app; `getAirshipId()` becomes
`Eventhub.identity`; new: tri-state tracking consent, `reset()`, `diagnostics`. On the first
`configure` after the update the SDK keeps the 1.x anonymous id (when it finds exactly one 1.x
analytics store) and removes what 1.x left on the device. The full migration table is in the integration guide.

## 2.0.0-beta.1 — first public beta (iOS adapters)

The first tag of this repository and the first 2.0 build Eventhub hands out: the iOS Core
`2.0.0-beta.1` (static, signed `EventhubCore.xcframework`, iOS 15+, built with Xcode 26.6 and
consumer-tested with Xcode 26.6 and 27.1) and the two copy-in iOS adapters at the same version.

- **Repository:** `ios/Adapters/Airship/` (Airship iOS 19.x, 20.x, 21.x — one source) and
  `ios/Adapters/Emarsys/` (Emarsys iOS 3.10.x), each with its README; this changelog, the repository
  README and the Apache-2.0 `LICENSE`. `android/adapters/` is not part of this tag — the Android
  adapters follow with the Android release lane, and the Android Core 2.0 is not released yet.
- **Compiled SDK (Eventhub, Google Drive):** `eventhub-sdk-iOS-v2.0.0-beta.1.zip` — its unzipped root is at
  once a local Swift package (`Package.swift` with the binary Core by path, the `EventhubSDK` wrapper and
  the exact Segment pins analytics-swift 1.7.1 / sovran-swift 1.1.2 / jsonsafeencoding-swift 2.0.0), the
  CocoaPods pod (`EventhubSDK.podspec` for `:path`, git-sourced Segment podspecs in `ios/Podspecs/`) and
  the manual folder (`EventhubCore.xcframework`, `EventhubSDK.xcframework`), plus the same adapter
  folders, the integration guide and the Apache-2.0 `LICENSE` of the sources. The binaries are provided
  under your agreement with Eventhub GmbH. `checksums.txt` next to the zip lists its SHA-256.
- **Beta:** the public API and the engagement port can still change before `2.0.0`; the Android SDK 2.0
  and the React Native packages are not part of this release.

Changes against 1.x (iOS): the facade class keeps its name `Eventhub`, the module is `EventhubSDK` /
`EventhubCore`; `Eventhub.setup(airshipAppKey:…)` becomes `Eventhub.configure(_:)` +
`Eventhub.start(_:)`; Airship credentials, `takeOff`, push permission and registration move to the
app; consent no longer touches `Airship.privacyManager`; the DEBUG-only publishers are replaced by
`diagnostics`. The full migration table is in the integration guide.

