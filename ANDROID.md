# Android port: the plan

Planned work since Marc's word of 2026-12-05, with his answers to decisions 1 to 7 of 2026-12-09,
to the release questions of 2026-12-10 and to the work packages of 2026-12-22 under "Decisions for
Marc". The sections from "What the port is" to "Phases" are still the concept of 1 December 2026,
for iOS 1.0.4; where an answer changes them, the answer counts, and the work packages replace its
phase 2. The logic in `android/logic` is built since 2026-12-10, and phase 1 of the app in
`android/app` since 2026-12-21; nothing here is a rule. † marks a fact newer than Claude's
training, seen only at its source on 2026-12-01.

## What the port is, and what it leaves out

- A native Android app in `android/` of this repository, in Kotlin and Jetpack Compose, for phones
  with GPS on Android 9 or later. It has the features of iOS 1.0.4 and the same promises: no
  account, no analytics, location only while on screen, one tapped download from `maps.1201.de`.
- Left out:
  - Apple's map, whose counterpart is Google's, by Marc's "Google Maps for sure." of 2026-12-09.
  - Google Play services beyond its map library, Firebase and any tracking library.
  - Downloads that go on in the background, as on iOS.
  - A tablet design. Android 16 ignores a portrait lock on large screens, so landscape must work.
  - Changes to the iOS app beyond one test file, and distribution until Marc decides it.

## Recommendation

Build a native Kotlin and Compose app whose logic mirrors, one to one, the eight Swift files that
need only Foundation, kept in step by golden vectors that the Swift code writes; the map data in
`App/` is used in place. Location comes from the platform's GPS provider, not Google Play services,
and the map from MapLibre's OpenGL build, which draws only files on the phone. Start lean, with the
speed, the units, the top speed and the permission states in about 1,000 lines, then grow to full
parity at about 3,000. Test without a phone in GitHub Actions: JVM tests on every push, and a
headless emulator that replays a synthetic train ride and flight, checks the screen and records a
video Marc can watch on his iPhone, for no money and with no credential; his one step is committing
one workflow file. Distribution waits: Google Play's internal track, the TestFlight counterpart,
would bring an upload key, Speedtrack's second credential, and a Google identity for its API.

## Architecture

The 11 UI and platform files (1,300 lines) are Apple-only, so every route writes them again. The
routes differ in what they do with the 8 logic files (1,060 lines) that need only Foundation.

| Route | Lines | Main cost | Verdict |
|---|---|---|---|
| A. Kotlin and Compose, logic mirrored, vectors | ~3,000 | logic written twice | recommended |
| B. Swift SDK for Android, the 8 files via JNI | ~2,000 | +30 to 60 MB per ABI | later spike |
| C. Kotlin Multiplatform for both apps | ~4,000 | Gradle where Apple signs | breaks rules |
| D. Skip, SwiftUI turned into Compose | ~1,500 + rework | plugin where Apple signs | breaks rules |
| E. Flutter or React Native, Android only | ~3,500 | third language, runtime | no gain |

B is official since Swift 6.3 and could later replace A's logic module, because the vectors are
the contract, but swift-java has no stable API before 1.0. C and D need code where Apple signs, or
a `ci_scripts` file, which the project forbids. E adds a third language and a runtime.

Route A in detail:

- `android/logic` is a Gradle build of its own: plain Kotlin, one file per Swift logic file, with
  the same names, constants and comments. It needs no Android SDK, so the box tests it, capped at
  2 GB, without a daemon and with the Kotlin compiler in-process.
- `spec/*.json` holds golden vectors that the Swift code writes on the box. XCTest and the Kotlin
  tests both check them, so a drift fails the push. A logic change lands in Swift first.
- They catch real traps. Swift prints `%.0f` of 2.5 as "2" where Java's rule gives "3", and rounds
  -2.5 to -3 where Kotlin's `roundToInt` gives -2. So Kotlin rounds through `BigDecimal`:
  `HALF_EVEN` for printed labels, `HALF_UP` for `rounded()`. ICU's grouping spaces are normalised.
- `App/` stays the one source: the glyph folder becomes an asset folder, a Gradle task copies the
  outlines and the country list, and MapLibre Android's own licence is fetched pinned.
- Dependencies are pinned by SHA-256 in `gradle/verification-metadata.xml`, as `Package.resolved`
  pins them on iOS. Android Studio never opens `android/` on the Mac, because a Gradle sync runs
  code the push token can change, as Xcode can.
- The cost: each logic change is written twice. 18 of 105 commits so far touched those files.

## iOS to Android

| iOS | Android |
|---|---|
| iOS 17 or later | Android 9 or later (minSdk 28); targetSdk 36, as Play requires† |
| CLLocationManager | LocationManager's GPS provider through LocationManagerCompat, every second |
| `speed`, `course` | `getSpeed()` if `hasSpeed()`, `getBearing()` if `hasBearing()` |
| `altitude`, above sea level | WGS84 ellipsoid height, converted on 14+, tens of metres off below |
| a fix's time | its age in elapsed realtime, never `getTime()` ([satellite clock][time]) |
| CoreMotion acceleration in g | accelerometer through Google's gravity filter, divided by 9.80665 |
| Precise Location off | approximate access strips speed too: ask FINE and COARSE together |
| usage string in the prompt | an explanation first: the system dialog takes no text from the app |
| scene phase, idle timer | `onStart` and `onStop`, `Modifier.keepScreenOn()` |
| UserDefaults | SharedPreferences under the same keys |
| `Library/Maps`, not backed up | `noBackupFilesDir` |
| URLSession, Low Data Mode | HttpURLConnection with Range, Data Saver |
| `UIRequiredDeviceCapabilities` gps | `uses-feature android.hardware.location.gps`, required |
| `Locale.measurementSystem` | `LocaleData.getMeasurementSystem`, Android 9+ |
| `vc.1201.speedtrack` | invalid: each part must start with a letter ([rule][appid]) |

## Maps

- MapLibre Native Android (BSD-2) at an exact version, as `android-sdk-opengl`: about 11 MB of
  native code per 64-bit ABI. The default `android-sdk` renders only with Vulkan and declares it
  required†, so Play would hide the app from phones without it ([artifacts][vulkan]).
- Countries as `pmtiles://file://` from `noBackupFilesDir`, the same files and list as iOS.
  Outlines from a Kotlin `OverviewMap`, as GeoJSON. The position from the app's own fixes.
- Glyphs ship as assets and load as `asset://`, which invariant 5 accepts since 2026-12-23 for
  files inside the APK: the Gradle task that copies the overview copies `App/MapGlyphs` too, so no
  copy is committed and the app copies nothing at first start.
- Outlines, package 3, built on 2026-12-23: `android-sdk-opengl` 13.8.0 from Maven Central, the
  newest stable release a week old, in a `TextureView`, which the map's rounded corners clip, as
  they would not clip a `SurfaceView`, at some cost in memory and drawing. Its style is
  `LibreStyle`'s with no country, handed over as JSON, and MapLibre counts the phone as offline
  besides; its ambient cache is set to zero before the first map loads. North up, no compass, no
  logo, and no (i) button, which would list the credits that the style's sources name, with links
  that the app does not choose: the country files of package 4 name OpenStreetMap's, which the app
  shows itself. The camera's rest refreshes the outlines, places and country names of the view with
  the overview's margin around it, worked out off the main thread, as on iOS. Where Google's map
  cannot show, Outlines takes its place. A switch of tabs builds it anew, as it builds Google's map,
  so its style is read again and the following and a pan start over, where iOS keeps its map.
- OpenStreetMap, package 4, built on 2026-12-23, as on iOS: `CountryMapStore`, the process's one,
  downloads a country of `App/CountryMaps.json`, which the Gradle task copies into the assets, on a
  tap in Settings, straight into `<name>.part` in `Maps` under `noBackupFilesDir`, continues it with
  a Range request on the next tap, and makes it the map only once its size and SHA-256 match, hashed
  off the main thread. The answer to each response is `CountryMap.answer`'s. A redirect is not
  followed, a 503 with Retry-After pauses the row until then, and nothing is tried again but by a
  tap. MapLibre draws the ready countries over the outlines, as `pmtiles://` of each file's
  `Uri.fromFile` URL, and the map shows "© OpenStreetMap", which hands OpenStreetMap's copyright
  page to the browser. Where Google's map cannot show, Outlines takes its place, never
  OpenStreetMap. It differs from iOS in these ways: each map's downloads run in turn on a thread of
  their own, which also checks the file and removes a cancelled download's part, and the main thread
  alone makes the checked part the map, so a cancelled download leaves no file, where iOS removes it
  afterwards; Data Saver, where it is on, the network in use is metered and the app is not exempt
  from it, holds a download back, read once at the tap, as Low Data Mode holds back iOS's whole
  session; the end of a pause is looked for at least every minute, because Android's delays stop
  while the phone sleeps; the row writes the whole percents that the download counts, where iOS's
  `Int(fraction * 100)` can show one less; Cancel is a text button where iOS shows a symbol; the
  Licences page names OpenStreetMap's credit after the outlines', so that its link stands under it;
  and other countries build the map anew, as a switch of tabs does, where iOS loads a new style into
  its map, so the following and a pan start over.
- MapLibre draws with OpenGL ES 3.0, which its library does not declare. On the rare phones whose
  GPU has only 2.0 it cannot start and stops the app, wherever Outlines shows. So the app's
  manifest requires 3.0, which replaces the 2.0 that Google's map declares, and Play does not offer
  the app to those phones: a default of 2026-12-23, not Marc's word, set before the first public
  release because a requirement added later leaves those who installed the app without updates.
- The online map is Google's, by decision 3 and package 7 below, built on 2026-12-23:
  `play-services-maps` in a `MapView` whose state is never saved, north up, with no map ID and no
  points of interest, through a JSON style, and the position drawn from the app's own fixes, never
  from Google Play services' location. Without internet it zooms out and draws the overview,
  `App/OverviewMap.dat`, which a Gradle task copies from `App/` into the assets, in iOS's colours.
  Without the build's key, or without Google Play services ready, the Outlines map takes its
  place, since package 3, with a note at the top that says why, and the app opens no dialog of
  Google's. It differs from Apple's map in three ways:
  with approximate access alone it shows no position, because the GPS provider needs precise
  access; a switch of tabs builds it anew, so the following and a pan start over, which costs
  nothing without a map ID; and it stays light in dark mode, until package 9.
- Test APKs carry arm64-v8a and x86_64 only. MapLibre 13.8.0† is 16 KB aligned, which Play requires
  from the first upload, and CI checks it: `ci/check-native-alignment.py` reads the release bundle
  after `ci/local-check.sh` and `ci/android-bundle.sh` build it.

## Privacy

The iOS promises hold. Android adds traps, each with its fix:

- Permissions, checked in the merged manifest: FINE and COARSE location, INTERNET and
  ACCESS_NETWORK_STATE, and, for route tracking off screen by Marc's answer to package 5 below,
  FOREGROUND_SERVICE, FOREGROUND_SERVICE_LOCATION and POST_NOTIFICATIONS. MapLibre's
  ACCESS_WIFI_STATE is removed. Never background location. One foreground service, of type
  location and not exported, which runs only while a path is recorded. Google's map adds Play
  services' `GoogleApiActivity`, not exported, the meta-data of its version and of the Maps key, a
  query for the package of Google Maps, and OpenGL ES 2 as a required feature, which the app's
  manifest raises to 3.0 for MapLibre since package 3, as Maps says. MapLibre's library adds
  nothing to the merged manifest once its Wi-Fi permission and feature are gone.
- The sensor stops in `onStop`, and location updates too unless a path is recorded. No fix goes
  into a log or into saved state, which Android keeps outside the process, so the map's camera,
  which follows the user, is not saved either: neither map's view saves state, from a frame that
  saves none for the views inside it. MapLibre's ambient cache, which may hold PMTiles tiles since
  13.3.0†, is set to zero. Its empty cache database and preferences file lie in the app's own
  files, which the backup leaves out.
- Google's map keeps what it loaded in the app's own storage, which the backup rules leave out, by
  Marc's answer 3 of 2026-12-23. The app itself stores nothing from it.
- Backup includes only the preferences file and, by Marc's answer c) below, the saved journeys,
  in both the cloud and the device-transfer rules, plus the older format for Android 9 to 11. The
  cloud's rules take them only where a screen lock encrypts the backup end to end. The countries
  stay out: Auto Backup would otherwise take the app's files and, once they pass 25 MB as one
  country does, back up nothing at all ([Auto Backup][backup]).
- The download sends its own User-Agent, `Speedtrack`, because the default names the phone's
  model, and a Range header when it continues, and no other header of its own: since package 4,
  not the `Accept-Encoding: identity` that this plan named. Android adds `Accept-Encoding: gzip`,
  Host and Connection itself, and takes off a gzip that comes back, whose real length it then
  hides ([HttpURLConnection][http]). That changes nothing that counts as long as the map server
  sends its files uncompressed, which iOS's downloads rely on as well, since its URLSession asks
  for gzip too: the length that counts is that of the bytes written, which the list's size and
  SHA-256 check. No cache, no redirects, no retry. `CountryMapStoreTest` records the headers that
  the app sets itself, against a server of its own on 127.0.0.1; what Android's connection adds,
  only a phone shows.
- `PRIVACY.md` gains Android wording when the app ships: Google's backup, end-to-end encrypted
  with a screen lock, the settings path, the headers and the permissions.
- Invariants 3 and 5 name MapLibre as the iOS app's one dependency. On Android it brings OkHttp,
  Okio, Gson, Timber, coroutines and MapLibre's own GeoJSON, Turf and gestures libraries, and
  Compose needs AndroidX. All are pinned, and since Marc's "Yes to 1-3" of 2026-12-23 invariants 3,
  5, 6 and 7 say so.

## Testing without an Android phone

The VPS has no KVM, so it cannot run an emulator. GitHub's Linux runners can, free for this public
repository. The beginning needs no phone, no account, no credential and no money.

### The beginning

1. **Session:** builds the logic, the vectors and their tests; the box runs them.
2. **Session:** drafts `.github/workflows/android.yml` as `android/android.yml`, done on
   2026-12-22: a thin wrapper like `ios.yml`, on every push to main with no `paths` filter, a
   Linux runner with KVM enabled, `contents: read`, no secret, environment or `id-token`, no cache,
   GitHub's own actions pinned by hash, one step running `ci/android-build-test.sh`, and the
   artifact `emulator-test`, also when a test fails. The 1201-assistant session reviews it and
   prints it for Marc.
3. **Marc, once, about 5 minutes:** commits it. Expected: the next push shows a job `android`.
   Done on 2026-12-23 (195734a), after the 1201-assistant session's review.
4. **Every push:** the JVM tests, a debug APK and the APK of the emulator test, then a headless
   emulator: Android 16 without Google's apps, x86_64, software GPU, which
   `tools/install-android-sdk.sh --emulator` installs, pinned. The test, `EmulatorTest` in
   `android/app/src/androidTest`, is an `Instrumentation` from the framework alone, with no test
   library. It feeds one full fix a second through a test location provider, which the app-op
   `mock_location` lets in, and reads and taps the screen through its accessibility nodes. A
   train to 300 km/h with a 10-second tunnel gap checks the speed and the status line; a flight
   at 900 km/h and 11,000 m heading north-east checks "NE 45°" and "11,000 m" under the speed;
   route tracking goes from Start tracking through "Save the journey" to the journey in Journeys.
   The job records each as a video and prints a text summary that the session reads with
   `gh-runs`.
5. **Marc, when he likes:** opens the run on GitHub, signed in, on the iPhone or the Mac, and
   plays the video of the ride. Nothing is due per build.

Google's map is never drawn in CI: the debug APK has no Maps key, and the emulator has no Google
Play services, so the Outlines map takes its place, and the test checks the missing key's note, "No
key for Google's map: built-in map", and that MapLibre drew the outlines. Only a phone with both,
such as Marc's Pixel with a build from Play, shows Google's map.

The job never downloads from `maps.1201.de`, whose 10 GB a day are for users: the emulator test
taps no Download, and `CountryMapStoreTest`, the JVM test of the downloads, uses a server of its
own on 127.0.0.1 and a small file. At the end of the train the emulator test chooses
OpenStreetMap in Settings, which must list every country of the list with its Download button,
and checks that with no country the outlines show, with iOS's note "No country downloaded: see
Settings". Any signed-in GitHub user can read the artifacts, so routes are synthetic, never a real
trip. The run time, perhaps 10 to 15 minutes, is unmeasured.

### Later

- **Tapping through before a phone, optional:**
  - Android Device Streaming† (recommended): a real Pixel or Samsung in Google's data centre,
    mirrored on the Mac by the Android CLI, 30 free minutes a month ([streaming][stream]). The APK
    runs on Google's phone. It needs a Firebase project and a Google login on the Mac, from an
    account that cannot publish the app. The phone stands still, so a debug-only "play a ride",
    about 50 lines, feeds it the tests' routes.
  - Appetize† in Safari: no install, 30 free minutes a month in 3-minute sessions, upload by hand.
  - The emulator on the Mac: the most motion, but repository code then runs in a VM that reaches
    the Mac's localhost, network and internet ([10.0.2.2][loop]), and it wants 16 GB of RAM.
- **Once Play exists:** the internal track, and pre-launch reports on Google's devices.
- **A test phone, when phase 2 is green:** `adb install` from the Mac, which needs no developer
  verification, GPSTest for the satellites, then trains and flights beside the iPhone. Each CI
  build has its own debug key, so each install first removes the old build and its countries.

## Release route

Google Play never builds from source. Only F-Droid builds and signs on its own side.

- **Stage 0, now:** nothing ships. Marc committed `play.yml` on 2026-12-20, and set up its upload
  key and Google's side on 2026-12-21. It starts only on a change to `android/play-internal`. The
  first such commit makes the signed bundle that he uploads in Play Console by hand, once.
- **Stage 1, when testers should hold the app:** Play's internal track, the TestFlight
  counterpart: up to 100 testers, builds within minutes, only the first release reviewed.
  - An organisation account for the company: US$25 once, its D-U-N-S number, 1201.de verified,
    an ID, a company document and a developer phone. Play shows its address, email and phone.
  - Play App Signing: Google holds the app's key, and we hold an upload key that Google can reset.
  - `play.yml`, reviewed like `store.yml` and committed by Marc, starts on a release file under
    `android/`, never `release/`. Job `build` holds nothing. Job `sign` checks out nothing and runs
    `jarsigner` with the upload key, its one secret. Job `upload` stores no secret: Workload
    Identity Federation, pinned to this repository, `main` and the workflow, gives it a short-lived
    Google token, and `curl` puts the bundle on the track with `ERROR_IF_IN_REVIEW`, because the
    default cancels a review in progress ([edits.commit][commit]).
  - Once by hand: the first bundle, because the API needs an app that has one.
  - The result comes as Play Console mail, read through the assistant, as for App Store Connect.
- **Stage 2:** production by a promotion commit that points production at an uploaded build.
- **Once, in the Console:** Data safety, where Apple's "Data Not Collected" does not carry over by
  itself; a precise-location declaration from December 2026† ([policy][fine]), where continuous
  tracking while the app is open is an allowed case; trader status, where trader is the safe
  answer for a company; and a privacy policy that covers Android.
- **F-Droid, optional:** builds and signs itself and needs no credential of ours, but it has no
  test track, takes days per version and needs a git tag per release, which the box cannot push.
- **Not recommended:** GitHub Releases, where our own key would be the app's permanent identity.

Marc accepted the trade-offs on 2026-12-10: the upload key is Speedtrack's second credential after
`ASC_KEY_P8`, under the Android row of the shared rules' deployment table, and the sign job runs
`jarsigner` on the build next to it. The federated identity stores nothing. Cloud KMS, which would
have avoided the stored key for about 300 more lines, was not chosen.

## Phases

1. **Lean app:** SpeedReading, StillnessDetector and LocationAccess (272 of the 1,060 logic lines)
   with their vectors, location, motion, the speed screen, the unit, the top speed, no native
   library; `android.yml` with the train test. About 1,000 lines, 120 of them CI. Marc: one commit.
   Built on 2026-12-21 except `android.yml` and the train test, which come next, so that the first
   bundle can reach Play's internal track first: about 650 lines of app and 140 of scripts.
2. **Full parity:** airplane mode, both maps, downloads, licences, the flight test, videos and
   screenshots. About 2,000 lines more, 230 of them CI. Marc: nothing. Replaced on 2026-12-22 by
   the work packages below.
3. **Hands-on, optional:** the debug ride, about 50 lines. Marc: a Firebase project and a login.
4. **Test phone:** no code. Marc: buys one.
5. **Play internal track:** `play.yml`, about 250 inline lines, and a build script of about 80.
   Marc: about 20 console steps over days of verification, US$25 and the upload key.
6. **Production or F-Droid:** a few dozen lines each.

## Work packages

Phase 2 became these packages on 2026-12-22: what iOS has and Android lacks. The logic of each is
ported already; what is missing is the screens and the platform. Lines are estimates of app code.

| # | Package | What it brings | Lines | Marc |
|---|---|---|---|---|
| 1 | Instruments | compass from the course, GPS altitude above sea level, trends; built on 2026-12-22 | ~250 | – |
| 2 | Tabs, Settings | three tabs; unit, map; introduction, privacy, support, licences; built on 2026-12-22 without the map, and its choice of Google's map or Outlines with 3 on 2026-12-23 | ~300 | – |
| 3 | Outlines | MapLibre with the built-in overview, offline; position, zoom, font; built on 2026-12-23, also in place of Google's map where that cannot show | ~600 | – |
| 4 | OpenStreetMap | countries from `maps.1201.de`, resumed, hash-checked; network; built on 2026-12-23, as Maps says | ~450 | – |
| 5 | Route tracking | Start, Pause, Resume, Stop; path on the map; recording off screen; built on 2026-12-22, and the path on Google's map with 7 on 2026-12-23 | ~500 | declaration |
| 6 | Journeys | list, newest first; a page for each; delete after a question; one on the map; built on 2026-12-22, and its map with 7 on 2026-12-23 | ~400 | – |
| 7 | Google's map | the online map, the overview drawn on top; built on 2026-12-23, shown only where the build has the key and the phone Google Play services | ~300 | key, billing, cap |
| 8 | CI tests | `android.yml`, the emulator's train, flight and route tracking, videos; drafted on 2026-12-22, committed by Marc on 2026-12-23 (195734a) | ~250 | one commit |
| 9 | Polish | landscape, Android 9 to 13, R8, accessibility, iOS's cap on text size, Google's map in dark mode | ~200 | – |
| 10 | Production | Data safety, declarations, listing, release | small | console, decisions |

The order: version 2 of `play.yml` first, so that a test build reaches the Pixel with one commit
(committed by Marc on 2026-12-23, f487eab);
then 1 to 6, with the tests of 8 growing alongside; 7 as soon as the key exists; 9 last. Parity
is reached after 9; 10 is Marc's decision when it is due.

## Decisions for Marc

Marc answered decisions 1 to 7 on 2026-12-09, in these words: "1. full parity 2. Kotlin is fine
3. Online + Outlines + OSM 4. Check with 1201-assistant what a good deploy looks like, work with
the Developer account from the start, no local installation via cable 5. ok, check with 1201
6. yes 7 yes". What they mean here:

1. **Scope:** full parity, which since 2026-12-05 also means the instruments on every trip, route
   tracking that goes on off screen, and saved journeys.
2. **Route:** A, Kotlin checked by vectors.
3. **Maps:** three, as on iOS: an online map, Outlines and OpenStreetMap. The online map is
   Google's, by his word of the same day: "Google Maps for sure." Its map loads cost nothing
   without a map ID, but Google requires a Cloud billing account on the project, a key in the app,
   restricted to the app and to the Maps SDK for Android, and Google Play services on the phone.
   Google sees the phone's address, the area on screen, device data and the map's movements, as an
   independent controller, so the privacy policy, a notice of Google's terms in the app and the
   reviewer's invariant say so before the app ships. The app may not store Google's content
   itself, and the SDK keeps only what it loaded, by answer 3 of 2026-12-23 below, so offline it
   shows little, and the built-in overview is drawn on top, as on Apple's map. With a billing
   address in Portugal, Google's EEA terms apply, which allow it next to the two MapLibre maps.
4. **Deploy:** through Google Play from the first build, with no install by cable. The
   1201-assistant session is asked what a good deploy looks like; `android.yml` and the release
   workflow go through it, and the upload key stays his decision, as decision 8 says.
5. **Rules text:** accepted, and checked with the 1201-assistant session before it is committed.
6. **Trying the app:** the CI videos, and the Pixel through Play.
7. **The `gh-runs` artifact verb:** yes, if it widens nothing.

On 2026-12-10 he answered the release questions, put to him as b to f, with "B-d Ok", "F: tbd
haven't created the google dev yet.", then "But process for f ok." and "e: ok". What they mean
here:

- **b) Application ID** (decision 9): `vc.einszweinulleins.speedtrack`.
- **c) Saved journeys** go into Google's backup of the phone, as they go into the iPhone's. This
  changes the concept's backup rule, which kept only the preferences. The backup rules leave the
  countries out, so that the files in the backup stay under Auto Backup's 25 MB, beyond which it
  backs up nothing at all. That backup lies on Google's servers, which `PRIVACY.md` will say.
- **d) Distribution** (decision 8): Play's internal testing track from the first build, signed
  with an upload key kept as a GitHub secret. By his word it is Speedtrack's second credential
  after `ASC_KEY_P8`. Its dated row in the deployment table of the shared rules is on main since
  2026-12-10, and `play.yml` carries it out.
- **e) The release workflow's Google login:** Workload Identity Federation, so the upload job gets
  a short-lived Google login for one run and nothing is stored.
- **f) The Maps key** lives in a GitHub repository variable that Marc sets himself, so it never
  passes through the box, a session or git. The key itself waits for his Google developer account.
- **g) Google's servers for the build,** asked on 2026-12-21 because Maven Central holds neither
  the Android Gradle plugin nor AndroidX: "Yes, box and Actions". The plugin, AndroidX and Jetpack
  Compose come from Google's Maven, for Google's own groups only, and the SDK from dl.google.com,
  all pinned by SHA-256, and the box builds and tests the app as Actions does.

A build without the Maps key, which is every build but the bundle that `play.yml` makes from the
variable, shows the Outlines map in place of Google's map since package 3, with a note that says
why, and offers OpenStreetMap since package 4. The Play account will belong to his Google
account on 1201.de. Decision 10 is done: Marc has a Pixel 8a since 2026-12-09.

On 2026-12-22 he answered the two questions of the work packages: "go for 5 and 7 (as long as the
maps.google.com we use is free)". What they mean here:

- **Package 5:** while a path is recorded, location goes on off screen through a foreground service
  of type location, which the app starts on the screen when tracking starts and which shows its
  notification, as iOS shows its indicator. The app asks for no background location: the service
  uses the access granted while the app is in use. This replaced "never a foreground service"
  under Privacy. Play asks for a declaration of the service in the Console, which is Marc's.
- **Package 7:** Google's map, on his condition that it costs nothing. Google's price list, last
  updated on 2026-12-16, lists the SDK's map loads as the SKU "Maps SDK", Essentials, with
  "Unlimited" free usage and no price ([pricing][gprice]). A map ID would bill them as "Dynamic
  Maps", free for 10,000 a month and US$7 per 1,000 above, so the app uses none; the SDK's Dynamic
  Street View is free for 5,000 a month and US$14 per 1,000 above. Google still requires a billing
  account on the project. It stays at no cost with a Cloud project of its own, not the one of the
  Play login; only the Maps SDK for Android enabled; the key restricted to that API and to this app,
  `vc.einszweinulleins.speedtrack`, with the SHA-1 of its app signing key, which Play Console shows
  under App integrity, not of the upload key, because Google signs what reaches the phone and a key
  it refuses leaves the map blank, with no caption; no map ID; the quota of Dynamic Street View at
  its lowest; and a budget alert as a tripwire, because a budget caps nothing. Marc sets them, and
  the key as the repository variable `MAPS_API_KEY`, which `play.yml` already passes to the build.

On 2026-12-23 he answered the three questions that packages 7, 3 and 4 waited for, "Yes to 1-3".
They were put to him as: "1. May Google Play services' map library go into the Android build?
2. May MapLibre for Android go into the Android build? 3. May Google's map keep its cache inside
the app on the phone, as Apple's map does on the iPhone?" What they mean here:

- **Google's map library:** `com.google.android.gms:play-services-maps` at an exact version from
  Google's Maven, with the artifacts of its own group that it brings in, pinned by SHA-256. Not
  Google's Compose wrapper `maps-compose` or its other map utilities, whose group comes from
  Maven Central, and no other library of Google Play services: location still comes from the
  platform's GPS provider, and the position on Google's map from the app's own fixes.
- **MapLibre:** MapLibre Native Android as `android-sdk-opengl`, at an exact version from Maven
  Central, with the libraries it brings in, pinned by SHA-256.
- **The map's cache:** the Maps SDK keeps what it loaded in the app's own storage on the phone,
  which the backup rules leave out, as iOS may cache Apple's map. The app itself stores nothing
  from Google's map.

The order: 7, then 3, then 4, each with its tests in the emulator.

The decisions as they were put on 2026-12-01:

Before phase 1:

1. **Scope:** lean first, about 1,000 lines, or full parity, about 3,000. Recommended: lean first.
2. **Route:** A, Kotlin checked by vectors, or B, the Swift SDK for Android. Recommended: A, with
   B as a spike once swift-java reaches 1.0.
3. **Online map:** none, Google's, or an online OpenStreetMap service. Recommended: none.
4. **`android.yml`:** one commit, no secret. Recommended: yes, when phase 1 starts, with no `paths`
   filter on `ios.yml`, because a release needs a green iOS run of its exact commit.
5. **Rules text:** invariants 3 to 5 gain the Android traps, MapLibre's dependencies and
   `asset://` for files inside the APK. Recommended: accept them with phase 1.
6. **Trying the app before a phone:** the CI videos, Device Streaming, Appetize or the emulator on
   the Mac. Recommended: the videos, plus Device Streaming for tapping through.
7. **A read-only `gh-runs` artifact verb,** one install line. Recommended: yes, if nothing widens.

Later:

8. **Distribution:** Play, with the upload key as a second credential; F-Droid alone, with tags;
   or neither. Recommended: Play, with production by promotion commit rather than a new click.
9. **Application ID,** permanent once published. Recommended: `vc.einszweinulleins.speedtrack`.
10. **The phone.** Recommended: a Pixel 8 or later, refurbished is fine, once phase 2 is green.

## Open questions and risks

- Untested: MapLibre and screen recording on the emulator's software renderer, the 888 MB Germany
  file on Android, Gradle under the box's 2 GB cap, and inline video in iOS Safari.
- Only the Pixel shows Google's map, because the emulator has neither the key nor Google Play
  services: that the key's restriction lets it load; the following and its zoom; a gesture and
  Follow my position; the dot, the path and a journey's area, also after a turn of the phone; the
  overview offline; Google's logo clear of the buttons and of the rounded corners; no dialog of
  Google's; and the SDK's cache outside the backup.
- A phone's clock can be seconds off GPS time in airplane mode. Ages from elapsed realtime avoid
  it; an emulator test with a wrong clock checks it, which the vectors cannot.
- Phone makers can change what airplane mode turns off. AOSP leaves GNSS on, so the Settings text
  may need "on most phones".
- Only a real phone shows whether fixes come fast enough for the flight check (15 in 20 seconds)
  and whether the filtered accelerometer matches CoreMotion at 0.03 g.
- CI tests Android 16 first; Android 9 to 13 need a second, shorter emulator pass.
- Two languages: a feature that was never ported stays invisible to the vectors.
- Developer verification† reaches all certified phones in 2027. A browser install of an
  unregistered APK then needs a one-time flow with a 24-hour wait. adb installs are exempt, and
  Play registers its own apps ([verification][verify]).
- Play documents the 12-tester test and the device check for personal accounts only, and fastlane,
  not Google, documents federated tokens for its API. A rejection costs a click.
- Android users would share `maps.1201.de`'s 10 GB a day and 100 GB a month with iOS users.

[time]: https://developer.android.com/reference/android/location/Location#getTime()
[appid]: https://developer.android.com/build/configure-app-module
[vulkan]: https://maplibre.org/maplibre-native/android/examples/artifacts/
[backup]: https://developer.android.com/identity/data/autobackup
[http]: https://developer.android.com/reference/java/net/HttpURLConnection
[stream]: https://developer.android.com/studio/run/android-device-streaming
[loop]: https://developer.android.com/studio/run/emulator-networking-address
[commit]: https://developers.google.com/android-publisher/api-ref/rest/v3/edits/commit
[fine]: https://support.google.com/googleplay/android-developer/answer/17033915
[verify]: https://developer.android.com/developer-verification
[gprice]: https://developers.google.com/maps/billing-and-pricing/pricing
