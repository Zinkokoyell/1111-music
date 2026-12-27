# ZeroWasteMusic

ZeroWasteMusic is an Android music player that finds and plays music with less network and less cloud cost. It uses a three-tier hybrid design: cheap local work first, on-device AI second, and an optional cloud proxy last.

## 3-Tier Hybrid Architecture

- **Tier 1 - Local rules and search:** Local search, rule-based parsing and NewPipeExtractor run on the device. Most requests stop here.
- **Tier 2 - On-device MediaPipe:** Intent and text tasks run on the device with MediaPipe Tasks Text / TFLite. No data leaves the phone.
- **Tier 3 - Optional Cloudflare Worker + Gemini proxy:** Only when Tier 1 and Tier 2 cannot answer, the app can call an optional Cloudflare Worker that forwards to the Gemini API.

## Tech Stack

- Kotlin, Jetpack Compose (Material 3), AGP 9.5.3, Kotlin 2.4.21, Java 17
- Room 2.8.5 (KSP), Media3 (ExoPlayer, Session, Common)
- MediaPipe Tasks Text / TFLite
- NewPipeExtractor v0.27.1 (with Rhino)
- Optional Cloudflare Worker proxy

## Clone and Build

```bash
git clone <YOUR_REPO_URL> zerowastemusic
cd zerowastemusic
```

1. Copy `local.properties.example` to `local.properties` and set `sdk.dir`, `TIER3_PROXY_URL` and `TIER3_PROXY_TOKEN`. Leave the Tier 3 values empty to disable the proxy.
2. Build a debug APK: `./gradlew.bat assembleDebug` (Windows) or `./gradlew assembleDebug`.
3. Release builds are conditional. Without a keystore the release APK is unsigned. To sign it, copy `keystore.properties.example` to `keystore.properties` and fill in `storeFile`, `storePassword`, `keyAlias` and `keyPassword`, or set the `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD` environment variables. Then run `./gradlew.bat assembleRelease`.
4. Release builds use R8 (`isMinifyEnabled = true`, `isShrinkResources = true`) with `app/proguard-rules.pro`.

## Beta APK Install and Update

- The beta version is `0.1.0-beta` (`versionCode = 1`), arm64-v8a only.
- Install the APK with `adb install -r app-release.apk` or open it on the phone and allow installs from unknown sources.
- Updates must use the same signing key as the installed build. If the key changes, uninstall the old app first; local app data will be lost.
- Keep a backup of your release keystore. If you lose it, you cannot sign updates for the same install.

## Security

No keys, passwords or tokens are committed to this repository. `keystore.properties`, `local.properties`, `*.jks` and `*.keystore` stay local and are ignored by git. Only the `.example` templates are tracked. Never put real secrets in the templates, in code or in commits.

## License

MIT. See [LICENSE](LICENSE).
