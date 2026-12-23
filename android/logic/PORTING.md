# Porting the Swift logic to Kotlin

`android/logic` is the Kotlin mirror of the Swift files in `App/` that need only Foundation, the
ones `ci/local-check.sh` copies. It is a Gradle build of its own, plain Kotlin on the JVM (JVM 17
bytecode, compiled against JDK 17's API), which the Android app will take in. Golden vectors keep
the two in step: the Swift tests write what Swift gives into `spec/<Name>.json`, and both sides
check against that file. `build.gradle.kts` says why these versions.

## Layout and names

- `App/<Name>.swift` becomes `src/main/kotlin/speedtrack/logic/<Name>.kt`, package
  `speedtrack.logic`. `Tests/<Name>VectorTests.swift` writes and checks `spec/<Name>.json`, and
  `src/test/kotlin/speedtrack/logic/<Name>Test.kt` checks the port against it.
- `StillnessDetector.kt` and `MapZoom.kt` are the templates: the same type, member and constant
  names, the same doc comments as KDoc, and the same behaviour bit for bit, NaN, infinities and
  -0.0 included.
- A Swift argument label is the Kotlin parameter name: `span(speed:accuracy:offline:)` becomes
  `span(speed, accuracy, offline)` and `record(x:y:z:at:)` becomes `record(x, y, z, at)`. Static
  members go into a `companion object`, as `const val` where Kotlin allows one.
- `Foundation.kt` and `Json.kt` hold what the Swift logic takes from its standard library and
  Foundation. Use them, never Kotlin's look-alikes (see Traps).

## Golden vectors

A file is one object: `about`, and `cases`, a list of objects with a unique `name` that says what
the case shows, a `call` that tells the Kotlin test what to do, an `input` and an `output` object,
and an optional `tolerance`.

- A double is written as Swift prints it, which reads back to the same bits, and is compared bit
  for bit, so -0.0 is not 0.0. NaN and the infinities are the strings `"nan"`, `"inf"` and `"-inf"`.
- A Swift `Int` is a JSON integer, which Kotlin reads as a `Long` and compares exactly. A nil is
  `null`. A `Date` is its seconds since 2001 (`timeIntervalSinceReferenceDate`). A locale is Swift's
  identifier, such as `en_US`. Labels formatted for a locale go through `normalizedSpaces` on both
  sides, which turns no-break and narrow no-break spaces into plain ones.
- A type with state gets a list of steps or fixes as its input and one output per step, `null` for
  a step that returns nothing, as in `spec/StillnessDetector.json`.
- `tolerance` is only for results of cos, sin, log2, atan2, pow and the like, whose last bits
  differ between Apple, glibc and Android: a double may then be off by tolerance × max(1, |Swift's|).
- No file is edited by hand.
- The box writes the vectors with Linux's Swift and Foundation, and the iOS run on Actions checks
  them against Apple's, which the app uses. A case on which the two differ fails there, as twelve
  did on 2026-12-10. Apple's answer is the app's: make the Swift give it on both, as `\z` does in
  CountryMap, or leave out a case whose difference cannot matter to the app.

To write one, model `Tests/<Name>VectorTests.swift` on `Tests/MapZoomVectorTests.swift`: `var spec
= Spec("<Name>")`, then `spec.add(name, call:, input:, output:, tolerance:)` per case, where `x.spec`
turns a Double, Int, Bool, String, optional or array into a value, and `try spec.finish()`. Cover
every branch and every edge case of the existing `Tests/<Name>Tests.swift`. Then write the file, and
the same command writes it again after a deliberate change in Swift (read `git diff spec/` and port
the change):

```
systemd-run --user --scope -q -p MemoryMax=3G -p MemorySwapMax=0 -- env WRITE_SPEC=1 ci/local-check.sh --filter MapZoomVectorTests
```

Without `WRITE_SPEC=1` the Swift test checks instead: in every run of `ci/local-check.sh`, which
sets `SPEC_DIR`, and in the simulator run on Actions, which finds `spec/` from `#filePath`. Only the
Swift vector test of one file, followed by all Kotlin tests:

```
systemd-run --user --scope -q -p MemoryMax=3G -p MemorySwapMax=0 -- ci/local-check.sh --filter MapZoomVectorTests
```

The Kotlin test runs every case through a `when (case.call)` and returns a map shaped like the
case's output: a `Double` for a double, a `Long` for an Int, a `String`, a `Boolean`, `null`, a
`List` or a `Map`. `check` fails with every difference and its path. `VectorSupport.kt` reads inputs
with `double`, `doubleOrNull`, `doubles`, `long`, `bool`, `string`, `list`, `obj` and `locale`.

```kotlin
class MapZoomTest {
    @Test
    fun vectors() = Spec.load("MapZoom").check { case ->
        when (case.call) {
            "span" -> mapOf("spans" to case.input.list("fixes").map { /* … */ })
            else -> error("no such call")
        }
    }
}
```

Only one Kotlin test class:

```
flock -w 900 ~/.cache/speedtrack-heavy.lock systemd-run --user --scope -q -p MemoryMax=2G -p MemorySwapMax=0 -- env JAVA_HOME="$(tools/install-jdk.sh --path)" android/logic/gradlew -p android/logic --no-daemon --console=plain --quiet test --tests speedtrack.logic.MapZoomTest
```

Every Swift or Gradle run is heavy: capped, and one at a time. `ci/local-check.sh` takes the lock
`~/.cache/speedtrack-heavy.lock` by itself. A Gradle command of its own takes it with `flock`, as
above, and gives up after 15 minutes, as the script does. Never wrap `ci/local-check.sh` in it,
because the script would then wait for itself.

## Helpers

| Swift | Kotlin | Why not Kotlin's own |
|---|---|---|
| `Date`, `TimeInterval` | `Date(secondsSince2001)`, `TimeInterval` | The same arithmetic gives the same bits. |
| `Date(timeIntervalSince1970:)` | `Date.since1970(x)` | |
| `JSONEncoder`/`JSONDecoder` `.iso8601` | `date.iso8601()`, `Date.fromIso8601(text)` | UTC, whole seconds, the fraction dropped. Swift also reads offsets and fractions, which nothing here writes. |
| `max(x, y)`, `min(x, y)` | `swiftMax(x, y)`, `swiftMin(x, y)` | `maxOf` and `minOf` treat NaN and -0.0 otherwise. |
| `sequence.max()`, `.min()` | `swiftMax()`, `swiftMin()` | The same, and null when empty. |
| `x.rounded()` | `x.rounded()` | A half goes away from zero: `roundToInt()` gives -2 for -2.5, `round()` 2 for 2.5. |
| `Int(x)` | `swiftInt(x)` | Throws where Swift stops the app (NaN, infinity, beyond 64 bits); `toInt()` saturates and gives 0 for NaN. |
| `String(format:)` | `swiftFormat(format, …)` | `%d`, `%0Nd`, `%.Nf` and `%%` only. The exact binary value, a tie to even: "%.1f" of 0.35 is "0.3". |
| `n.formatted(.number.locale(l))` | `n.formatted(locale)` on a `Long` | |
| `x.formatted(.number.precision(.fractionLength(n)).locale(l))` | `x.formatted(n, locale)` | ICU rounds the shortest decimal, a tie to even: 0.35 gives "0.4". |
| `x.truncatingRemainder(dividingBy: y)` | `x % y` | `mod` is floored. `remainder(dividingBy:)` is `Math.IEEEremainder`. |
| `JSONSerialization`, `JSONEncoder` | `Json.parse(text)`, `Json.write(value)` | See below. |

`Json.kt` is the one JSON approach, written here and with no dependency. `Json.parse` gives what
`JSONSerialization` gives: objects as maps that keep their keys' order, lists, strings, booleans,
`null`, and numbers as `Long` when the text is a whole number that fits, else `Double`. It reads
strict RFC 8259 and throws `JsonException` on anything else, a key that comes twice, a lone
surrogate, a number beyond a double or nesting deeper than 512. `Json.write` writes such trees
compactly in key order and refuses NaN and infinities. `asObject`, `asArray` and `asDouble` read
typed values. The reasons: the same code on the JVM and on Android, no library whose version is tied
to Kotlin's (kotlinx.serialization needs a compiler plugin), none that differs between platforms
(Android's built-in org.json is not org.json:json), and trees of maps suit `LibreStyle`, which builds
MapLibre's style as literal JSON. Compare JSON by parsed value, never by text: Kotlin writes 1.0E-5
where Swift writes 1e-05.

## Traps

- A Swift struct is copied on assignment and when passed; a Kotlin class is shared. Where Swift
  changes a copy, copy explicitly.
- Swift's `Int` has 64 bits and stops the app on overflow; Kotlin's `Int` has 32 and `Long` wraps
  silently. Use `Long` unless the range is small, and `Math.addExact` and the like where Swift
  would stop.
- `String.format`, `"%.1f".format(x)` and `toString()` are not labels: they round half up from the
  shortest decimal (0.5 gives "1") and use the default locale's digits and separators. Both of
  Swift's ways keep a minus on a value that rounds to zero, "-0" and "-0.0".
- Doubles inside lists, maps and data classes compare with `equals`: NaN equals NaN and -0.0 differs
  from 0.0. Swift's `==` is IEEE's everywhere.
- Strings: Swift's `count` counts characters, Kotlin's `length` UTF-16 units. Swift's `==` takes
  precomposed and decomposed é as equal, Kotlin's does not. `Int("٣")` is nil, `"٣".toIntOrNull()`
  is 3. `.trimmingCharacters(in: .whitespaces)` keeps newlines, `trim()` removes them. Swift's
  `.whitespaces` also holds U+200B, which Kotlin's `isWhitespace` lacks: see `isSwiftWhitespace`.
- `range(of:options: .regularExpression)` searches. Its `$` matches only at the very end on Apple,
  but on Linux also before a final line break, so a pattern that must reach the end ends in `\z`,
  the very end on both, as in CountryMap. Kotlin's `matches` needs the whole text, the same.
- Swift's `Date` compares NaN by IEEE, so `<=` and `>=` are false; `Date.compareTo` in Foundation.kt
  gives 0, so they are true. Compare `timeIntervalSinceReferenceDate` wherever a NaN can reach them.
- A Swift label that is a Kotlin keyword, such as `in`, keeps its name in backticks.
- `Json.parse` is strict RFC 8259. Swift's readers also take one trailing comma and a key twice
  (the first wins). The app reads only files that its own code and tools write, so strict stays.
- Swift's `Dictionary` and `Set` change their order from run to run: no vector's output may depend on
  it.
- Locales in vectors: en_US, en_GB, de_DE and fr_FR give the same on every platform, with negative
  numbers only in en_US and de_DE. Keep out es, pt_PT and pl (ICU writes 1234 where the JDK writes
  1.234), sv, fi and nb (a minus of their own), de_CH, en_IN and locales with digits of their own.
- `-0.0.toRawBits()` is `-(0.0.toRawBits())`: write `(-0.0).toRawBits()`.
- The jar runs on Android API 28 and later. java.time, java.math and java.text are there. The build
  compiles against JDK 17's API, so JDK 21's `List.removeFirst()` cannot slip in, but some JDK 17
  API is newer than API 28: prefer Kotlin's standard library to java.util.

## The build

- `tools/install-jdk.sh` installs the pinned Temurin JDK under `~/.local/share/jdk`, and
  `tools/install-jdk.sh --path` prints where it is. The wrapper fetches Gradle 9.8.1 and checks it
  against `distributionSha256Sum`. `gradle.properties` turns the Gradle and Kotlin daemons off, so
  nothing stays running after a capped run.
- Dependencies come only from Maven Central, and `gradle/verification-metadata.xml` holds the
  SHA-256 of each. A new or changed dependency fails the build until the command below records it.
  Then read the diff against invariant 7 of `.claude/agents/security-reviewer.md`: a newer version
  of a pinned plugin or library is fine, but a plugin or library newly declared in the build, or a
  group the file did not hold, waits for Marc's dated word, and its group joins this list. The
  groups on 2026-12-10: com.google.code.gson and com.google.errorprone (Gson and Error Prone, for
  the Kotlin plugin's build statistics), junit, org.hamcrest, org.jetbrains, org.jetbrains.kotlin,
  org.jetbrains.kotlin.jvm (the plugin's marker) and org.jetbrains.kotlinx. On 2026-12-09 all 100
  artifacts matched the SHA-1 that Maven Central publishes. Kotlin 2.5.0's plugin pins
  kotlin-build-tools-impl 2.4.0 for its ABI validation, so some 2.4.0 artifacts are there too.
- Write the file with an empty Gradle home, as the commands below do, because a runner starts with
  one. Gradle records only what the build reads, and on the box a file that an earlier build left
  in `~/.gradle` can go unread and so unrecorded. So the pom of kotlinx-coroutines-bom 1.8.0 was
  missing from both files until 2026-12-22, when `play.yml`'s first build failed on it. The
  commands leave their Gradle home in `/tmp`, which can go afterwards.

```
flock -w 900 ~/.cache/speedtrack-heavy.lock systemd-run --user --scope -q -p MemoryMax=2G -p MemorySwapMax=0 -- env GRADLE_USER_HOME="$(mktemp -d)" JAVA_HOME="$(tools/install-jdk.sh --path)" android/logic/gradlew -p android/logic --no-daemon --console=plain --write-verification-metadata sha256 build test
```

- The Android app in `android/app` is a Gradle build of its own that includes this one and runs
  with its wrapper. `tools/install-android-sdk.sh` installs the two SDK packages it needs, pinned,
  and `tools/install-android-sdk.sh --path` prints where they are. With `--emulator` the script
  also installs platform-tools, the emulator and an Android 16 system image, about 1.2 GB, for the
  emulator test of `ci/android-build-test.sh`, which asks for them only where KVM is, so never on
  the box. The app's own `gradle/verification-metadata.xml` holds the SHA-256 of every artifact that
  it and this build fetch, 664 files of 403 components on 2026-12-23, with MapLibre, and is written
  the same way. With the box's Gradle home it needs 3G, as in `ci/local-check.sh`, which runs it;
  with an empty one, as below, it peaked at 3.9G on 2026-12-22 and needs 5G. The shared rules allow
  more than 2G on vmi3829000 only:

```
flock -w 900 ~/.cache/speedtrack-heavy.lock systemd-run --user --scope -q -p MemoryMax=5G -p MemorySwapMax=0 -- env GRADLE_USER_HOME="$(mktemp -d)" JAVA_HOME="$(tools/install-jdk.sh --path)" ANDROID_HOME="$(tools/install-android-sdk.sh --path)" android/logic/gradlew -p android/app --no-daemon --console=plain --write-verification-metadata sha256 testDebugUnitTest bundleRelease lintRelease
```

- By Marc's word of 2026-12-21 the app's build may also fetch from Google's Maven, for Google's own
  groups only, which `android/app/settings.gradle.kts` names and fetches from nowhere else. The app
  declares the Android Gradle plugin, Compose's BOM with material3, activity-compose and Kotlin's
  test library; what they bring in is no new dependency, but its groups are listed here. From
  Google's Maven on 2026-12-21: androidx.activity, androidx.annotation, androidx.arch.core,
  androidx.autofill, androidx.collection, androidx.compose and its animation, foundation, material,
  material3, runtime and ui, androidx.concurrent, androidx.core, androidx.customview,
  androidx.databinding, androidx.emoji2, androidx.graphics, androidx.interpolator,
  androidx.lifecycle, androidx.navigationevent, androidx.profileinstaller, androidx.savedstate,
  androidx.startup, androidx.tracing, androidx.versionedparcelable, androidx.window, com.android,
  com.android.application (the plugin's marker), com.android.databinding and com.android.tools with
  its analytics-library, androidtest, build, build.jetifier, ddms, external.com-intellij,
  external.org-jetbrains, layoutlib, lint and utp. From Maven Central, beyond this build's groups:
  com.google.auto, com.google.auto.value, com.google.code.findbugs, com.google.crypto.tink,
  com.google.dagger, com.google.flatbuffers, com.google.guava, com.google.j2objc, com.google.jimfs,
  com.google.protobuf, com.googlecode.juniversalchardet, com.squareup, com.sun.activation,
  com.sun.istack, com.sun.xml.bind, com.sun.xml.bind.mvn, com.sun.xml.fastinfoset, commons-codec,
  commons-io, commons-logging, jakarta.activation, jakarta.xml.bind, javax.inject,
  net.java.dev.jna, net.sf.jopt-simple, net.sf.kxml, org.apache, org.apache.commons,
  org.apache.groovy, org.apache.httpcomponents, org.bitbucket.b_c, org.bouncycastle,
  org.checkerframework, org.eclipse.ee4j, org.glassfish.jaxb, org.jdom,
  org.jetbrains.kotlin.plugin.compose (the Compose compiler plugin's marker), org.jspecify,
  org.junit, org.junit.platform, org.jvnet.staxex, org.opentest4j, org.ow2, org.ow2.asm, org.slf4j,
  org.sonatype.oss and org.tensorflow, almost all for the plugin and its lint. Since 2026-12-23, by
  Marc's "Yes to 1-3", the app also declares play-services-maps, and androidx.fragment above the
  versions that Google Play services asks for, as `android/app/build.gradle.kts` says why. From
  Google's Maven for them: com.google.android.gms, the group of Google Play services, for
  play-services-maps and the three libraries of its group that it brings in, and androidx.fragment,
  androidx.loader and androidx.viewpager. By the same "Yes to 1-3", the app declares MapLibre Native
  Android, `org.maplibre.gl:android-sdk-opengl`, for the Outlines map. From Maven Central for it:
  org.maplibre.gl, for it and MapLibre's GeoJSON, Turf and gestures libraries, com.squareup.okhttp3,
  com.squareup.okio and com.jakewharton.timber. Its other new artifacts are of groups already here:
  other versions of Gson, of Kotlin's standard library and coroutines and of JetBrains'
  annotations, and from Google's Maven androidx.annotation 1.8.2.
- A newer Gradle: run the wrapper task with `--gradle-version`, `--distribution-type bin` and
  `--gradle-distribution-sha256-sum` from gradle.org, then once more, because the first run keeps
  the old `gradle-wrapper.jar`. Delete `gradlew.bat`, compare `gradle-wrapper.jar` with the
  checksum that gradle.org lists for it, and stay inside the compatibility tables named in
  `build.gradle.kts`.
- When the Android app's build takes this one in, its own dependency verification has to cover
  these dependencies too, and Android lint may not check this jar's calls against API 28.
