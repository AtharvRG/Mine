# Release signing (do this once, before the first GitHub release)

Every update must be signed with the **same key**, forever. If the key is lost, nobody can update;
they have to uninstall, and they lose their data unless they made a backup.

## 1. Make the key (once)

On your PC, outside the repo folder:

```bash
keytool -genkeypair -v -keystore mine-release.jks -alias mine -keyalg RSA -keysize 4096 -validity 36500
```

Pick a strong password, and save it in a password manager.

## 2. Back it up in two places

For example a password manager attachment plus an encrypted USB drive or cloud folder. **Never
commit it to git.**

## 3. Point the build at it

Add these lines to `local.properties` (it's already git-ignored, and the build reads it):

```
RELEASE_STORE_FILE=C:/Users/you/keys/mine-release.jks
RELEASE_STORE_PASSWORD=...
RELEASE_KEY_ALIAS=mine
RELEASE_KEY_PASSWORD=...
```

## 4. Build

```bash
./gradlew :app:assembleRelease
```

The APK is at `app/build/outputs/apk/release/app-release.apk`.

## 5. One-time switch from debug builds

Your phone has debug-signed builds, and Android won't install a release-signed APK over them.
**Before** installing the first release:

1. In Mine: Settings → Backup → Export a backup.
2. Uninstall the debug app.
3. Install the release APK and import the backup.

From then on, updates install over each other normally.

## 6. Version numbers

`versionCode = MAJOR*10000 + MINOR*100 + PATCH` (e.g. 1.1.0 → 10100). Bump it on every release;
Android refuses to install a lower one. The in-app updater (a later phase) compares it against the
`latest.json` attached to the GitHub release.
