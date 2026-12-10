# ChiraLaunch

An open-source Android launcher for Minecraft: Java Edition built with Kotlin, Jetpack Compose (Material 3), Gradle Kotlin DSL, and GitHub Actions.

> **Disclaimer:** Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft. ChiraLaunch never bundles or redistributes Minecraft client jars, libraries, or assets; all game files are fetched from Mojang's official servers at runtime.

## Architecture & Runtime Strategy

Android does not ship a desktop JVM, desktop OpenGL, or GLFW. ChiraLaunch uses **Strategy (b)**: a clean-room Kotlin launcher that verifies and loads external prebuilt Android/bionic runtime components inside app-private storage (`filesDir/runtimes/`) with SHA-256 pinning:

1. **OpenJDK 8 / 17 / 21 (bionic arm64-v8a)** — GPL-2.0 with Classpath Exception (`PojavLauncherTeam/android-openjdk-build-multiarch`)
2. **GL4ES** (legacy OpenGL 2.1/3.x) — MIT License (`PojavLauncherTeam/gl4es`)
3. **MobileGlues** (modern OpenGL 4.0+) — LGPL-2.1 License (`MobileGL-Dev/MobileGlues`)
4. **Android GLFW Surface & Input Bridge** — LGPL-3.0 License (`PojavLauncherTeam/PojavLauncher`)

If any required binary is missing, ChiraLaunch **explicitly blocks launch** with a clear remediation message instead of failing silently.

## Building an APK from a Phone (No PC Required)

1. Download and unzip the `ChiraLaunch-android-repo.zip` archive.
2. Create a new repository on [github.com](https://github.com/new) named `ChiraLaunch` (branch `main`).
3. Upload all files preserving folder structure (including `.github/workflows/build.yml`).
4. Open the **Actions** tab, select **Build ChiraLaunch APK**, and tap **Run workflow**.
5. Wait ~3–5 minutes for `testDebugUnitTest` and `assembleDebug` to pass.
6. Scroll to **Artifacts** and download **ChiraLaunch-apk** (`ChiraLaunch.apk`), or install OTA updates from the in-app **Updates** tab.
7. Extract and install `ChiraLaunch.apk` on Android 8.0+ (arm64-v8a).

*Note: No `gradle-wrapper.jar` is needed because the workflow pins Gradle 8.9 via `gradle/actions/setup-gradle@v6`.*

## Optional Repository Secrets

Go to **Settings → Secrets and variables → Actions** to configure (the debug build still succeeds if all are omitted):

- `AZURE_CLIENT_ID` — Your Azure public-client App Registration ID (personal accounts enabled, device-code flow enabled, approved for Minecraft Services API). Can also be overridden directly in Settings.
- `CURSEFORGE_API_KEY` — Optional CurseForge Core API key.
- `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` — Required only for signed release builds triggered by `v*` tags.

## Custom Controls Guide

Control profiles are stored as versioned JSON (`schemaVersion: 1`) under `getExternalFilesDir(null)/ChiraLaunch/controls/`:

- Positions use `xPercent` / `yPercent` plus `offsetXDp` / `offsetYDp` so layouts survive rotation and display cutouts.
- Sizes use independent `widthDp` / `heightDp` scaled by `globalScale` (`0.5`–`2.0`).
- Corrupt or unreadable profiles automatically fall back to the built-in Default Survival layout.
- In-game rendering uses a custom Android `View` (`ControlsOverlayView`) with multitouch tracking and a dedicated `HandlerThread` (`ChiraInputBridge`) so touch input never triggers Compose recomposition or blocks the UI thread.

### PojavLauncher Control JSON Mapping

| PojavLauncher Field | ChiraLaunch Field |
| --- | --- |
| `name` | `label` |
| `dynamicX` / `dynamicY` | `xPercent` / `yPercent` |
| `width` / `height` | `widthDp` / `heightDp` |
| `keycodes[0..3]` | `keys` (negative mouse codes mapped to `mouseButton`) |
| `opacity` | `opacity` |
| `isToggle` | `type: "TOGGLE"` |
| `isSwipeable` | `swipeable` |
| `displayInGame` / `displayInMenu` | `visibility` (`ALWAYS` / `IN_GAME` / `IN_MENU`) |

## What Works / What Is Pending

| Feature | Status | Notes |
| --- | --- | --- |
| Gradle Kotlin DSL + Material 3 Compose + DataStore settings | DONE | Verified structure; run GitHub Actions to compile `ChiraLaunch.apk` |
| GitHub Actions CI (`build.yml`) + public OTA `Updates` tab | DONE | Rolling `latest` pre-release publishes `ChiraLaunch.apk` + `update-manifest.json` |
| Mojang `version_manifest_v2.json` + legacy natives/virtual assets | DONE | Extracts `extract.exclude` natives & materializes `<1.13` virtual assets |
| Parallel downloader (`.part` resume, retry x3, HTTP 429, SHA-1, FGS) | DONE | Background app-scope queue with cancel & MB progress |
| Offline mode UUID v3 & full Microsoft device-code login | DONE | Encrypted refresh tokens + silent refresh before launch |
| Command builder, rules evaluator, `inheritsFrom` + Fabric/Quilt | DONE | One-tap Fabric/Quilt install per instance + unit tests |
| Modrinth API v2 search & one-tap SHA-512 mod install | DONE | Installs directly into selected instance's `mods/` folder |
| In-app Runtimes downloader & local importer (`.tar.xz`/`.apk`/`.so`) | DONE | Verified SHA-256 OpenJDK 8/17 + MobileGlues + custom package import |
| NDK-compiled JNI Surface Bridge (`libpojavexec.so` `ANativeWindow`) | PARTIAL | Readiness & preflight command verified; Android 10+ requires NDK JNI `.so` bundled in `jniLibs` to spawn the 3D GL window |
| Forge / NeoForge headless installer processor runner | NOT DONE | Planned for Milestone 7b |
| Gamepad & hardware pointer capture activity integration | NOT DONE | Planned for Milestone 9c |

## Troubleshooting

- **XErr 2148916233 (No Xbox account):** Sign in once at `xbox.com` to create a Gamertag.
- **XErr 2148916238 (Child account):** Add the account to a Microsoft Family group with multiplayer/gaming enabled.
- **HTTP 403 on `login_with_xbox`:** Your Azure Client ID has not been approved for the Minecraft Services API.
- **Gradle failure in Actions:** Open the failed job, expand the red step, copy the first `e: file://...` line, and fix the symbol or dependency mismatch.
