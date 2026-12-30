# Robolectric unit tests (Android/Kotlin, local toolchain)

Recipe for JVM unit tests that exercise real Android pieces (SQLite via SQLiteOpenHelper, `android.util.Base64`, files under `filesDir`) on the sejours/plume-demo projects. Verified with AGP 8.5.2 / Kotlin 1.9.24 / SDK 34.

## Gradle setup (app/build.gradle.kts)

```kotlin
android {
    testOptions { unitTests { isIncludeAndroidResources = true } }
}
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.13")
}
```

First run downloads the android-all instrumented jars from Maven — allow a long timeout; later runs are seconds. Run with `gradle.bat :app:testDebugUnitTest` (env per SKILL.md).

## Test class shape

```kotlin
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SejourJsonTest {
    @Before fun setup() {
        val ctx = RuntimeEnvironment.getApplication()   // no androidx.test needed
        db = Db(ctx); filesDir = ctx.filesDir
    }
}
```

- `SQLiteOpenHelper` and `android.util.Base64` work as-is under Robolectric; `filesDir` is writable — create fixture files with plain `File.writeBytes`.
- Each test method gets a FRESH database: this is the oracle for `onCreate` schema parity. A column added only in `onUpgrade` makes `insert…` silently return -1 (no exception) and every later read come back null — assert `id > 0` right after inserts so the drift fails loudly at the insert, not three lines later.
- Round-trip tests beat unit-per-field tests here: export the whole séjour, import it, assert files written, links by name, trace/rang/trajet preserved, merge via `sejour_cible`.

## Debugging a failing suite

- Gradle does NOT print test stdout in the console log: read `app/build/test-results/testDebugUnitTest/TEST-*.xml` (`<failure>` message) for assertions and probe output.
- The console summary « N tests completed, M failed » AGGREGATES every test class (e.g. SejourJsonTest + GalerieTest): before concluding a class lost or gained tests, count per class from its own `TEST-<class>.xml` (`tests=` attribute + `<testcase>` names) — a misread aggregate looks like deleted test methods.
- Probe pattern for silent DB failures: throw `AssertionError("sid=$sid count=$n")` (or a raw `writableDatabase.insert` + `sqlite_master` listing) inside the test — the message lands in the XML; delete the probe once diagnosed.
- Kotlin has no `String.replace(old, new, count)` (that is Java): to tweak exported JSON in a test, parse with `JSONObject`, `put(...)` the field, re-serialize — never splice strings.
- Fuzzy `patch` on near-identical blocks (two `CREATE TABLE journees (…)`) can land on the wrong one and delete a neighbouring table definition: always read the returned diff, and when a repair is needed, anchor `old_string` on the DUPLICATED span and rebuild both blocks in `new_string`.
