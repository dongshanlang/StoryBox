# AGENTS.md

Offline, child-friendly local audio story player for Android (single `:app` module, Kotlin + Jetpack Compose).

## Current state & docs

- MVP (phases 0–6) is implemented: data/domain/playback/UI layers, import flow, parent lock, settings, and unit tests. Phase 7 (device polish, release signing) is pending.
- `doc/StoryBoxPRD.md` (Chinese) = product rules; `doc/StoryBox详细设计.md` (Chinese) = technical design (package layout, DB schema, playback, tests; §19 records implementation deviations); `doc/StoryBox实施方案.md` = implementation plan.
- Trust `app/build.gradle.kts` and `gradle/libs.versions.toml` for exact versions (SDK 37, AGP 9 DSL, KSP 2.3.16). If an implementation intentionally deviates from the SDD, update the SDD.

## Build & test (Windows PowerShell)

`java` is not on PATH in this environment; set `JAVA_HOME` first (JDK 25 is required by `gradle/gradle-daemon-jvm.properties`):

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat assembleDebug
.\gradlew.bat testDebugUnitTest
.\gradlew.bat testDebugUnitTest --tests "com.storybox.domain.usecase.AlbumProgressCalculatorTest"
.\gradlew.bat lintDebug
.\gradlew.bat connectedDebugAndroidTest   # requires device/emulator
```

- Build uses Gradle 9.6, AGP 9.5.3, Kotlin 2.2.10, `compileSdk`/`targetSdk` 37, `minSdk` 26, Java 11 target, configuration cache + build cache enabled.
- AGP 9's built-in Kotlin is used: do **not** add the old `org.jetbrains.kotlin.android` plugin or `composeOptions`; only `kotlin-compose` plugin is applied.
- Dependencies go through `gradle/libs.versions.toml`; no version literals in `app/build.gradle.kts`.
- Release R8 config uses the AGP 9 `optimization {}` block; keep rules live in `app/src/main/keepRules/*.keep` (not `proguard-rules.pro`).
- SDK location is in gitignored `local.properties`.

## Non-negotiable product constraints (SDD §1.1, §16)

- No `INTERNET` permission, network SDKs, ads, or analytics; app must work fully offline.
- Audio comes only from local folders via SAF (`ContentResolver` + persisted URIs); never copy audio files, store URI references only.
- Single child profile: no `childId` columns.
- Deleting entries removes DB rows only by default; deleting source files requires a separate checkbox + second confirmation.
- Playback speed is global (`app_setting`); `track` must have no speed field.
- Background/lock-screen playback via Media3 `MediaSessionService`; only the service (`PlaybackModule`) creates `ExoPlayer`, UI/ViewModels use `MediaController` (`PlaybackConnection`).
- Bad/unsupported files must degrade gracefully, never crash.

## Architecture & coding rules (SDD §2.2, §16)

- Target layers: `ui` -> `domain` (interfaces) -> `data` (Room/SAF) -> `playback` (see SDD §3.1 for the intended package tree).
- UI must not import `androidx.room.*` or `androidx.media3.exoplayer.*`; DAOs are only called from repositories/use-cases. `Application` only wires dependencies.
- Composables take `(state: XUiState, onEvent: ...)` and hold no mutable business state; no `runBlocking`/`Thread.sleep` in UI/ViewModel.
- Kotlin official style, 4-space indent, no wildcard imports, explicit return types on public APIs, don't swallow `CancellationException`.
- All user-visible strings belong in `res/values/strings.xml`.
- Any Room schema change requires a Migration plus a migration test.
