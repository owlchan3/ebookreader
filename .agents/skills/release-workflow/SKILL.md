---
name: release-workflow
description: >-
  Standardized checklist for cutting a new EBookReader release (version bump, changelog/docs sync, offline dictionary asset check, signed Release APK build, and Git tag).
  Use this skill when the user asks to prepare, package, or publish a new version.
---

# Release Workflow SOP

## 1. Pre-Release Gate
1. Confirm `git status` is clean on `main` (or the release branch) and CI is green.
2. Verify offline dictionary assets exist locally before building a Release APK:
   - `app/src/main/assets/dictionaries/ecdict.jsonl`
   - `app/src/main/assets/dictionaries/moedict.jsonl`
   (They are gitignored; do not commit them.)
3. Verify `keystore.properties` and the keystore file exist locally (also gitignored; never commit or print passwords).

## 2. Version & Documentation Sync
1. Increment `versionCode` (strictly monotonic integer) and update `versionName` in `app/build.gradle.kts`.
2. Move items from `[Unreleased]` to `[<versionName>] - YYYY-MM-DD` in `CHANGELOG.md`.
3. Update `README.md` (features and 「已知限制」) and `HelpScreen.kt` if user-facing behavior changed.

## 3. Build & Verification
```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17'
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleRelease --console=plain
```
Confirm `app\build\outputs\apk\release\app-release.apk` is produced and install-tested on a real device (verify upgrade install preserves existing library, bookmarks, and annotations).

## 4. Tag & Publish (Only on User Confirmation)
- Commit release prep: `chore(release): v<versionName>`
- Create annotated tag: `git tag -a v<versionName> -m "v<versionName>"`
- Push branch and tag only when explicitly requested by the user.
