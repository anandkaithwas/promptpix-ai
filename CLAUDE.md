# Aurix.Photos

Free Android photo editor that restyles a photo with AI on the phone itself (repository: `promptpix-ai`).
Kotlin, Jetpack Compose and a C++ image engine. Android 8+ (minSdk 26).

Application ID is `com.aurix.photos`; the code package and namespace are still `com.promptpix.ai`. Leave both as they
are unless asked: the C++ bridge and `proguard-rules.pro` look classes up by that package name.

## Build and check

There is no Gradle wrapper. Use JDK 17, Android SDK 36, NDK, CMake 3.22.1 and an installed Gradle 8.11.1:

```bash
gradle testDebugUnitTest
gradle assembleDebug
gradle assembleRelease    # also needed: code shrinking can break the C++ bridge only here
```

- CI (`android.yml`) runs on pushes to `main` and `feature/high-feasibility-aura-tools`, and on pull requests to `main`.
- Changes in `app/src/main/cpp/` also run `engine-smoke.yml`, which makes real pictures with the real model. Look at them.
- `android-build.yml` (MNN) is manual and the app doesn't use its library.

## Where things are

| Area | Place in `app/src/main/java/com/promptpix/ai/` |
|---|---|
| Main screen and most app state | `MainActivity.kt` |
| Other tabs, creative controls, comparison | `AppScreens.kt`, `V1FeatureUi.kt` |
| Generate, try again, progress, cancel | `V1GenerationCoordinator.kt` |
| Engine, model download and checks | `LocalDiffusionEngine.kt`, `LeanModelPackStore.kt` |
| Prompt built from styles and text | `DiffusionPrompt.kt` |
| Style catalogue | `app/src/main/assets/catalogue/styles.json` |
| C++ engine and bridge | `app/src/main/cpp/` |

Read `docs/IMAGE_GENERATION.md` before engine work: it replaces the MNN and Sana plans in the older documents.

## Rules that must not break

- Never fake a result. Progress, previews and "done" come only from the real engine.
- Photos never leave the phone. No cloud service, account, ads or paid API.
- Never overwrite the original photo. Save results as new files.
- Ask before downloading the model, and show its size. Keep the size and SHA-256 checks.
- The app must open and stay usable on phones that can't run the model, and say so plainly.
- Decode photos at a limited size, off the main thread.
- Don't show raw prompts in the app.
- Features listed as future in `docs/HIGH_FEASIBILITY_ROADMAP.md` get no buttons until they work.

## Known weak spots

- `MainActivity.kt` holds screen, state and logic together, and there is no ViewModel. Put new logic in its own class
  with a test, and move old code out only as part of a task that touches it.
- Speed, memory and heat on real phones are not measured yet. Don't state figures for them.

## Finishing a change

1. Keep existing behaviour and other people's edits. Change only what the task needs.
2. Add or update a test for logic.
3. Run the checks and report the real result. If they could not run, say so; never claim a build passed.
4. Work on a branch. Commit, push, merge or release only when asked.
