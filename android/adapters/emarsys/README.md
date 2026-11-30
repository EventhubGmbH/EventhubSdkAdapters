# Eventhub Emarsys adapter (Android) — `EmarsysEngagementProvider`

The open-source engagement adapter that connects **Eventhub SDK 2.0** to **your own Emarsys SDK**.
Eventhub Core does geofencing, analytics and the WebView contract; this adapter turns Core's place
transitions into Emarsys custom events and keeps a small record of "visited" sends so Emarsys
segments can say "visited place P in the last R days".

| | |
| --- | --- |
| Adapter version | `2.0.1` (= the Eventhub SDK release it ships with; stamped in every source file header) |
| Emarsys Android | **3.10.x and 3.11.x, except 3.11.1** (tested: 3.10.2 and 3.11.4) — the version you state in `eventhubEmarsysVersion`, pinned strictly. 3.11.1 is refused: Emarsys names a setup crash in it, fixed in 3.11.2 |
| Android | minSdk 26 (Eventhub Core's floor; Emarsys itself needs 24), compileSdk 36 (Emarsys 3.11 requires 36), Java 17 |
| Kotlin | the adapter's source is Kotlin 2.2. **Emarsys 3.11.2 and later need Kotlin 2.3 or newer in your app** (Emarsys's own requirement: its `mobile-engage` module brings `kotlin-stdlib` 2.4.x, which older Kotlin compilers cannot read); 3.10.x works with Kotlin 2.2 |
| Core library desugaring | **required in your app** — every Emarsys module declares it (any app with Emarsys has it already) |
| Depends on | Eventhub Core (`com.eventhubhq:eventhub-core`) and `com.emarsys:emarsys-sdk` — nothing else at runtime |
| Public API | `EmarsysEngagementProvider` (one class) and its constructor `(context: Context, visitedRetentionDays: Int)` |

## Install (copy-in module)

The adapter is **source you copy into your project**, not a library you download — so it compiles
against whichever Emarsys 3.10 / 3.11 you already use, and you can read every line of it.

1. Add Eventhub Core as described in the README of the Eventhub SDK release
   (`com.eventhubhq:eventhub-core` from the zipped Maven repository).
2. **State your Emarsys version** — one required line in your `gradle.properties`, the exact
   version of the Emarsys modules your app uses:

   ```properties
   eventhubEmarsysVersion=3.11.4
   ```

   An Android library module resolves its own dependencies, so without this line the adapter would
   compile against an Emarsys of its own choosing instead of yours. With it, the module compiles
   against exactly your version and holds your `emarsys-sdk`, `emarsys-firebase` and
   `emarsys-huawei` at that version. A missing, malformed or unsupported value stops the build at
   configuration with a message naming the line to add. React Native: state the version
   `react-native-emarsys-wrapper` resolves on Android (`3.11.+` resolves to 3.11.4 today).
3. Copy this folder (`emarsys/`) from the **same release tag** as your Eventhub SDK into your
   project, e.g. as `eventhub-emarsys-adapter/`, and include it in `settings.gradle.kts`:

   ```kotlin
   include(":eventhub-emarsys-adapter")
   project(":eventhub-emarsys-adapter").projectDir = file("eventhub-emarsys-adapter")
   ```

   The module's build file is `build.gradle.kts` and needs no change: it applies
   `com.android.library` and — only when your build does not use AGP 9's built-in Kotlin —
   `org.jetbrains.kotlin.android`, both at the versions your build already declares (in the root
   build file, `apply false`); its other dependencies are plain coordinates, no version catalog
   needed. Tested hosts: AGP 9 with its defaults (built-in Kotlin), AGP 9 with
   `android.builtInKotlin=false` and the Kotlin plugin, and AGP 8.13 with Kotlin 2.2.
4. Depend on it from your app module: `implementation(project(":eventhub-emarsys-adapter"))`.
5. When you upgrade the Eventhub SDK, copy the folder of the new tag again; when you upgrade
   Emarsys, change the `eventhubEmarsysVersion` line with it.

**When your Emarsys differs from the stated version** (measured with the repository's demo app as
host, stated version 3.10.2):

| your app declares | result |
| --- | --- |
| the stated version | resolves: every Emarsys module (10 with `emarsys-firebase`) at that version, the adapter compiled against it |
| a **higher** version (3.11.4) | **fails** to resolve: "Cannot find a version of 'com.emarsys:emarsys-sdk' that satisfies the version constraints" |
| a **lower** version (3.10.0) | **does not fail**: every Emarsys module in your app is lifted to the stated version (3.10.2) — one version, but not the one you declared. Make the line match your Emarsys. |
| only `emarsys-firebase` at the stated version | resolves: every Emarsys module at that version |
| no `eventhubEmarsysVersion` line, a malformed one (`3.11`), an unsupported one (3.9.0, 4.0.0) or 3.11.1 | **fails** at configuration: "eventhub-emarsys-adapter: … Add the line `eventhubEmarsysVersion=<…>` to your gradle.properties (supported: Emarsys 3.10.x, 3.11.x, except 3.11.1)" |

## Use

The host owns Emarsys. **Call `Emarsys.setup` before `Eventhub.configure`**, on every launch. On
Android, Emarsys **throws** (`IllegalStateException`) for every call made before its setup and has
no "ready" signal. The adapter catches that, drops the event and writes one warning per process to
Logcat (tag `EventhubEmarsys`) — it never crashes your app — but the event is lost:

> **If the order is wrong, the events of that window are lost — the visit is not.** Unlike on iOS
> (where Emarsys drops such calls silently), the adapter sees the rejection: a call Emarsys rejects
> leaves the visited record exactly as it was, so the place stays *due*, and the next occupancy sync
> or transition after `Emarsys.setup` sends `eventhub_place_visited`. The rejected
> `eventhub_geofence_enter` / `eventhub_geofence_exit` events are gone — the adapter neither queues
> nor retries, so an automation on that enter does not fire. Keep `Emarsys.setup` first,
> synchronously, in `Application.onCreate()`.

```kotlin
// Application.onCreate(), on the main thread, every launch
Emarsys.setup(config)                                     // yours — the adapter never calls it
Eventhub.configure(this, CoreOptions(
    engagement = EmarsysEngagementProvider(this, visitedRetentionDays = 30),
))

// later, when the user joins an event (in a coroutine: `start` suspends)
Eventhub.start(StartConfig(baseUrl = baseUrl, token = token))
```

The `context` argument is the Android difference to iOS: the adapter opens its own preferences
file with it (the application context; the adapter keeps no reference to an `Activity`), so Core's
`reset()` can clear the visited record even in a launch where Eventhub was never started. This is the
port's rule since its freeze (SP3): Core's `start()` passes no `Context`, so **an adapter that needs a
`Context` takes it in its constructor**.

**Contact and push are yours.** The adapter never calls `setContact` / `clearContact`, never touches
push and never enables Emarsys geofencing. Emarsys attributes events to whichever contact is current
when it sends them (without one, to its anonymous contact). Emarsys stores every accepted event in
its own database and retries it, so the adapter passes no completion listener.

## What the adapter does

Every event carries the same four string attributes: `place_id`, `place_slug`, `place_name`, `app_id`.

| Core says | Emarsys effect |
| --- | --- |
| enter (observed crossing) | `eventhub_geofence_enter`, then `eventhub_place_visited` **always** (records the send time) |
| exit (observed crossing) | `eventhub_geofence_exit`, then `eventhub_place_visited` if the place is *due* (a real exit proves the visit) |
| enter / exit at (re)start (`isInitialState`) | `eventhub_place_visited` if *due* — **never** an enter or exit event, so automations do not fire on an app restart |
| `syncOccupancy` | `eventhub_place_visited` for every place the device is inside that is *due* — never an enter event. Earlier events' ids (`retiredAppIds`) are ignored: Emarsys has no "currently inside" state to clean up |
| consent `false` | nothing is sent and the visited record is left as it is. `null` (unknown) behaves like `true`. When consent turns `true` while the device is inside a place, the following sync sends `eventhub_place_visited` (no enter) |
| `reset()` | clears the visited record; `stop()` keeps it |
| `identity` | always `null` — Emarsys exposes no install id, so the WebView URL carries no `asid` |

*Due* means: the adapter has no record of an `eventhub_place_visited` send for this place, or the
last one is **older than `visitedRetentionDays`** (R). The record is kept per place and Eventhub
installation (`appId` + `placeId`) in the app's preferences file `eventhub-emarsys-adapter` under
`eventhub.emarsys-adapter.visited.v1`, and entries older than R are pruned whenever it is written
and on every occupancy sync (an empty one too, e.g. on `stop()`). A transition older than 5 minutes
when Core hands it over is dropped entirely; the next occupancy sync repairs the visited half.

## Setting up Emarsys

- **`visitedRetentionDays` is required.** Choose R **at most** as long as Emarsys keeps custom events
  for segmentation in your account. Values below 1 are treated as 1.
- **Segment on "has event `eventhub_place_visited` with `place_id == P` in the last R days".** A
  plain "has event" filter means "within Emarsys's retention", not "within R" — the window would
  silently stretch. "Ever visited" (Airship's permanent tag) is not expressible on Emarsys; the
  closest is "visited within R days".
- **Trigger Automation Center programs on `eventhub_geofence_enter` only** (Mobile Event trigger,
  filtered by `place_slug` or `place_id`), never on `eventhub_place_visited`: the latter is also sent
  at an app restart inside a place and after a consent grant.
- **"Currently inside" segments are not supported** on Emarsys (no tags); enter and exit events are
  still sent.

## Emarsys geofencing

Android allows an app **100 geofences in total**. Emarsys's own (console-defined) geofencing registers
up to 99 of its geofences plus one refresh area — the whole budget (Emarsys 3.10.2 and 3.11.4, read
from the library). Unlike on iOS it does not remove Eventhub Core's geofences (each library removes
only what it registered itself), but while Emarsys holds the slots, Core's own registration fails,
and Emarsys's `disable()` does not unregister its geofences (they stay until Emarsys re-registers,
the device reboots or the app's data is cleared). So:

- **Leave Emarsys geofencing disabled** (never call `Emarsys.geofence.enable()`) unless you configure
  Eventhub with geofencing `OFF`.
- With geofencing `OFF` Core registers no geofences and sends no place events; the adapter then has
  nothing to forward.

## Changes from 1.x

1.x had no Emarsys support; this adapter is new in 2.0.

## Tests

The module carries its unit tests (`src/test/`, no Emarsys credentials, no network) and device tests
(`src/androidTest/`, a connected emulator or device). From your project root, with the module
included as `:eventhub-emarsys-adapter`:

```bash
./gradlew :eventhub-emarsys-adapter:testDebugUnitTest
```

Both suites drive the adapter through its internal seams with fakes; they never call
`Emarsys.setup` and need no account. The adapter is developed and tested against the
tested versions above in the Eventhub Android SDK repository.
