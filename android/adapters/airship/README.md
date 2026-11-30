# Eventhub Airship adapter (Android) — `AirshipEngagementProvider`

The open-source engagement adapter that connects **Eventhub SDK 2.0** to **your own Airship SDK**.
Eventhub Core does geofencing, analytics and the WebView contract; this adapter turns Core's place
transitions into Airship channel tags and custom events, and reports the Airship channel id back to
Core.

| | |
| --- | --- |
| Adapter version | `2.0.1` (= the Eventhub SDK release it ships with; stamped in every source file header) |
| Airship Android | **19.x, 20.x and 21.x** (tested: 19.13.10, 20.12.3, 21.1.0) — the version you state in `eventhubAirshipVersion`, pinned strictly |
| Android | minSdk 26, compileSdk 36 (Airship 20 / 21 require 36), Java 17 |
| Kotlin | 2.2.10 or later (Airship 20 requires Kotlin 2.2.0+, Airship 21 is built with 2.2.20) |
| Depends on | Eventhub Core (`com.eventhubhq:eventhub-core`) and `urbanairship-core` — nothing else at runtime |
| Public API | `AirshipEngagementProvider` (one class) and its no-argument constructor |

## Install (copy-in module)

The adapter is **source you copy into your project**, not a library you download — so it compiles
against whichever Airship 19 / 20 / 21 you already use, and you can read every line of it.

1. Add Eventhub Core as described in the README of the Eventhub SDK release
   (`com.eventhubhq:eventhub-core` from the zipped Maven repository).
2. **State your Airship version** — one required line in your `gradle.properties`, the exact
   version of the Airship modules your app uses:

   ```properties
   eventhubAirshipVersion=21.1.0
   ```

   An Android library module resolves its own dependencies, so without this line the adapter would
   compile against an Airship of its own choosing instead of yours. With it, the module compiles
   against exactly your version, picks the code for your Airship line itself, and holds your
   `urbanairship-core`, `-fcm`, `-automation` and `-message-center` at that version. A missing,
   malformed or unsupported value stops the build at configuration with a message naming the line
   to add. React Native: state the version your Airship package resolves on Android.
3. Copy this folder (`airship/`) from the **same release tag** as your Eventhub SDK into your
   project, e.g. as `eventhub-airship-adapter/`, and include it in `settings.gradle.kts`:

   ```kotlin
   include(":eventhub-airship-adapter")
   project(":eventhub-airship-adapter").projectDir = file("eventhub-airship-adapter")
   ```

   The module's build file is `build.gradle.kts` and needs no change: it applies
   `com.android.library` and — only when your build does not use AGP 9's built-in Kotlin —
   `org.jetbrains.kotlin.android`, both at the versions your build already declares (in the root
   build file, `apply false`); its other dependencies are plain coordinates, no version catalog
   needed. Tested hosts: AGP 9 with its defaults (built-in Kotlin), AGP 9 with
   `android.builtInKotlin=false` and the Kotlin plugin, and AGP 8.13 with Kotlin 2.2.
4. Depend on it from your app module: `implementation(project(":eventhub-airship-adapter"))`.
5. When you upgrade the Eventhub SDK, copy the folder of the new tag again; when you upgrade
   Airship, change the `eventhubAirshipVersion` line with it.

**Code per Airship line.** Airship 19 has the shared instance `UAirship`; Airship 20 replaced it by
the static `Airship` object and deprecated `UAirship` as a whole. Code written against one line's API
lives in a folder per line family — `src/airship19/` (19.x) and `src/airship20/` (20.x and 21.x) — and
the build file compiles the one that matches your stated version (one table in the build file maps
versions to folders). Today only the small entry point differs; a family folder may hold any
Airship-facing code a future Airship line needs.

**When your Airship differs from the stated line** (measured with the repository's demo app as host,
stated line 20.12.3):

| your app declares | result |
| --- | --- |
| the stated version | resolves: every Airship module at that version, the adapter compiled against it |
| a **higher** version (21.1.0) | **fails** to resolve: "Cannot find a version of 'com.urbanairship.android:…' that satisfies the version constraints" |
| a **lower** version (19.13.10) or **Airship 18** (18.6.0) | **does not fail**: every Airship module in your app is lifted to the stated version (20.12.3) — one version, but not the one you declared. Make the line match your Airship. |
| only `urbanairship-fcm` at the stated version | resolves: every Airship module at that version |
| no `eventhubAirshipVersion` line, a malformed one (`21.1`) or an unsupported one (18.6.0, 22.0.0) | **fails** at configuration: "eventhub-airship-adapter: … Add the line `eventhubAirshipVersion=<…>` to your gradle.properties (supported: Airship 19.x, 20.x, 21.x)" |

## Use

The host owns Airship. Take off first, exactly as today, then configure Eventhub with the adapter:

```kotlin
// Application.onCreate(), on the main thread — Airship 20.x / 21.x
Airship.takeOff(this, options) {                          // yours — the adapter never calls it
    Airship.push.userNotificationsEnabled = true          // push is yours too (1.x did this inside the SDK)
}
Eventhub.configure(this, CoreOptions(engagement = AirshipEngagementProvider()))

// later, when the user joins an event (in a coroutine: `start` suspends)
Eventhub.start(StartConfig(baseUrl = baseUrl, token = token))
```

On **Airship 19.x** the entry point is `UAirship` and push is its `pushManager`:

```kotlin
UAirship.takeOff(this, options) { airship ->
    airship.pushManager.userNotificationsEnabled = true
}
Eventhub.configure(this, CoreOptions(engagement = AirshipEngagementProvider()))
```

**`takeOff` is asynchronous on Android**: it returns before
Airship is ready, so Core's first calls normally reach the adapter before Airship can take them. The
adapter holds that work in memory — up to 50 transitions (oldest dropped) and the latest occupancy
state — and delivers it when Airship reports ready. A transition older than 5 minutes at delivery is
dropped (an automation like "15 minutes after entering" started late is worse than none); its tags
are repaired by the next occupancy sync. Work not delivered before the process ends is lost by
design. The adapter never touches the Airship instance before Airship reports ready.

The constructor takes no `Context`: Airship keeps its own. (The port's rule since its freeze, SP3:
Core's `start()` passes no `Context`, so an adapter that needs one takes it in its constructor.)

## What the adapter does

| Core says | Airship effect |
| --- | --- |
| enter (observed crossing) | tags `<slug>_<placeId>_<appId>` ("ever visited") and `live_<slug>_<placeId>_<appId>` ("currently inside"); custom event `eventhub_custom_entry_event` with `placeName`, `placeSlug`, `placeId` |
| exit (observed crossing) | removes the live tag, **also** sets the permanent tag (a real exit proves the visit); custom event `eventhub_custom_exit_event` |
| enter / exit at (re)start (`isInitialState`) | the same tags, **no** custom event — automations never fire on an app restart |
| `syncOccupancy` | reads the channel's own tags and converges them in one tag edit: adds missing live/permanent tags for the places the device is inside, removes stale `live_…_<appId>` tags of this event and of every event this install used before |
| consent `false` | no custom events, no tag additions, queued transitions dropped; removing live tags still happens (removing a marker is not tracking). `null` (unknown) behaves like `true` |
| `identity` | `EngagementIdentity(provider = "airship", id = <channel id>)` once the channel id is known, re-emitted when it changes, `null` after `stop()` |
| `reset()` | drops the queued transitions (as `cancelPending()`); Airship's tags belong to your channel, so there is no install record to clear |

Tag and event names are exactly the 1.x ones, so existing Airship segments and automations keep
working. Permanent tags are never removed.

**Tag length.** Airship drops tags longer than 128 characters. `live_<slug>_<placeId>_<appId>` grows
with the place slug: with a very long slug the tag is never set, and every occupancy sync tries to
add it again (as in 1.x). Keep place slugs short enough that the live tag stays within 128
characters.

## Changes from 1.x

- The SDK no longer calls `takeOff`, enables user notifications or stores the channel id — the host
  does the first two, Core receives the channel id through the adapter's `identity`.
- Eventhub consent does not touch Airship's `PrivacyManager`; your Airship privacy settings are
  yours alone. (With Airship's tags feature disabled, Airship reports an empty tag set and applies its
  own privacy rules to the adapter's edits.)
- No custom event for state found at (re)start; an exit stamps the permanent tag (1.x Android did
  that already).
- Live tags are converged from the channel's own tag set, including tags of earlier events this
  install joined under 2.0.

## Tests

The module carries its unit tests (`src/test/`, no Airship credentials, no network) and device tests
(`src/androidTest/`, a connected emulator or device). From your project root, with the module
included as `:eventhub-airship-adapter`:

```bash
./gradlew :eventhub-airship-adapter:testDebugUnitTest
```

Both suites drive the adapter through its internal seams with fakes; they never call
`takeOff` and need no account. The adapter is developed and tested against the
tested versions above in the Eventhub Android SDK repository.
