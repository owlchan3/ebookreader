---
name: android-build-verify
description: >-
  Builds, runs JVM unit tests, lints, and verifies the EBookReader Android app on Windows or attached adb devices.
  Use this skill whenever validating code changes, diagnosing compilation/Gradle errors, or running device smoke tests.
---

# Android Build & Verification SOP

## 1. Environment Pre-Check (Windows)
Before running `.\gradlew.bat` at the repository root (see `docs/dev-setup.md` for local machine paths):
- Ensure JDK 17 is active. If `$env:JAVA_HOME` points to an invalid path (e.g. `D:\Java`), set:
  ```powershell
  $env:JAVA_HOME = 'C:\Program Files\Java\jdk-17'
  ```
- Keep `gradle.properties` free of new machine-specific absolute paths.

## 2. Verification Ladder (Fastest First)
Run only as high as the change requires, always starting from the bottom:

1. **Pure Logic / Unit Tests (seconds)**:
   ```powershell
   .\gradlew.bat :app:testDebugUnitTest --console=plain
   ```
2. **Kotlin & KSP Compilation (includes Room schema generation)**:
   ```powershell
   .\gradlew.bat :app:compileDebugKotlin --console=plain
   ```
3. **Signed Release APK Build** (default local delivery artifact whenever `keystore.properties` exists, because `debug` and `release` share `applicationId = com.ebookreader` and only Release can overwrite-install on the user's phone without losing data):
   ```powershell
   .\gradlew.bat :app:assembleRelease --console=plain
   ```
   Output: `app\build\outputs\apk\release\app-release.apk`
4. **Full Debug APK Build** (for CI or when debugging with `BuildConfig.DEBUG` / USB debugger):
   ```powershell
   .\gradlew.bat :app:assembleDebug --console=plain
   ```
5. **Android Lint** (before merging PRs or releases):
   ```powershell
   .\gradlew.bat :app:lintDebug --console=plain
   ```

## 3. Optional Device Smoke Check (`adb`)
If a physical device or emulator is attached:
```powershell
adb devices
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb logcat -c
adb logcat *:E AndroidRuntime:E
```
Minimum smoke checklist for reader/UI changes:
- Open an EPUB and a TXT/MOBI book; verify progress persists after exit and reopen.
- Test text selection + highlight in both paginated (左右翻页) and scrolled (上下滚动) modes.
- Verify no crashes or ANRs in logcat.

## 4. Validation Criteria
- Exit code `0` on every executed Gradle task.
- Zero new compiler errors; inspect any new compiler warnings introduced in touched files.
- Report exact commands run and pass/fail counts when finishing the task.
