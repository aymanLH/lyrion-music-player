# Lyrion Music Player — Follow-Up Guide

This document summarizes everything done during the architecture/bug-fix and BitChord-backdrop sessions, plus the repository layout, build/versioning workflow, signing setup, and design constraints future agents should follow.

---

## 1. Repository & Branch Structure

- **Local repo path:** `C:\code projects\music app\lotus-music-player`
- **Git remote (`origin`):** `https://github.com/aymanLH/lyrion-music-player.git`
- **Reference repos (read-only, cloned alongside Lyrion in `C:\code projects\music app\`):**
  - `BitChord` (`https://github.com/kushagrasinghx/BitChord.git`) — source of the mesh backdrop, full-blur backdrop, and cover fade design.
  - `Mochy-Music` (`https://github.com/realidkroo/Mochy-Music.git`) — inspected, prototype reverted (see history below).
  - `PixelPlayer` & `Seal` — earlier reference repos.
- **Release output folder (outside git repo):** `C:\code projects\music app\lyrion-releases\`

### Branches
| Branch | Base / HEAD | Purpose |
| --- | --- | --- |
| `main` | `78c126c` (`origin/main`) | Stable baseline prior to this series of fixes. **Do not merge into `main` unless explicitly asked.** |
| `fix/architecture-and-bugs` | Active working branch (`origin/fix/architecture-and-bugs`) | All bug fixes, architecture/performance refactors, build hardening, animations, and BitChord backdrop work live here so changes remain cleanly revertable. |
| `old-pc-work` | `4f75b13` | Legacy branch from a previous machine. Do not delete or rewrite. |

**Workflow rule:** Always commit logically grouped changes to `fix/architecture-and-bugs` and push to `origin/fix/architecture-and-bugs` before or after verifying builds.

---

## 2. What Has Been Done (Chronological History)

All commits below are on `fix/architecture-and-bugs`, branched from `origin/main` (`78c126c`):

| Commit | Version | Summary |
| --- | --- | --- |
| `074f96a` | — | **Critical bugs & runtime safety (14 files):** Moved `ACTION_VIEW` handling out of Composable body; moved file I/O to `Dispatchers.IO`; fixed `openOutputStream(uri, "rwt"/"wt")`; stopped silently overwriting clipboard with stack traces; fixed `SleepTimer` callback leak and `/5*5` bug; removed `mediaSession?.player!!`; added `DownloadService.onTimeout` (Android 15); fixed `toSyncedLyrics` & embedded LRC parsing; fixed `cancelImpl()`; filtered `IS_MUSIC != 0` + escaped SQL `LIKE` + API 30+ direct `GENRE` column; guarded JSON/enum reads; recycled bitmap in `averageColorOf`. |
| `5d6353e` | — | **Architecture & performance (13 files):** Replaced 5s MediaStore polling with debounced `ContentObserver` + `HashSet` diff; moved playlist grouping to `Dispatchers.Default`; replaced `while (player == null)` spin loop with `_playerFlow` + clean listener attach/detach & `MediaController.releaseFuture` in `onDispose`; switched `resolveAudioStream` to NewPipeExtractor first (yt-dlp fallback); made `YtDlpEngine` lazy-init; shared single `Json` instance; lowered Ktor timeouts (`180s` → `30s`, `10s` connect); reused Ktor `HttpClient` in `ensureOpusThumbnail`; hardened Realm repos; gated verbose `YT_DEBUG` logs behind `BuildConfig.DEBUG`. |
| `08715c5` | — | **Build, release & permission gaps (11 files):** Added `maxSdkVersion` (`32`/`28`) to legacy storage permissions; removed deprecated `android:extractNativeLibs`; added optional `keystore.properties`/env release signing with debug fallback; enabled `isShrinkResources = true` & `isCrunchPngs = true`; re-enabled `CompileArtProfileTask`; defaulted `ABI_FILTERS` to `arm64-v8a`; enabled Room `exportSchema = true` (`app/schemas/.../1.json`); aligned `kotlinxSerializationPlugin` to `2.0.20`; added `.github/workflows/android-ci.yml` & `keystore.properties.example`; updated `build-releases.ps1` (`-Clean` switch); updated `origin` & `README.md` URLs to `lyrion-music-player`; added `LyricsParsingTest.kt`. |
| `6b49bbc` | `1.3.0.15` | Version bump to upgrade cleanly over device build `1.3.0.14`. |
| `25421c1` | — | Improved track slide-in animation & fixed top-anchor scroll jump (`TrackList.kt`, `PlayerScreen.kt`, `Playlist.kt`, `MutablePlaylist.kt`, `Queue.kt`). |
| `ba36eed` | `1.3.0.16` | Version bump & installed on device. |
| `4a24e44` | `1.3.0.17` | Slowed down track slide-in animation (`580ms` ease-out from `-64.dp`, `520ms` placement, `550ms`/`320ms` fade, `850ms` expiry). |
| `fa4b267` | — | *(Reverted)* Mochy-style 48×48 AGSL warped blur backdrop prototype. |
| `f980414` | — | Cleanly reverted `fa4b267` after user disliked the warped shader look. |
| `2864a18` | `1.3.0.19` | **BitChord-style backdrop & cover:** Added `BitChordCoverBackdrop.kt`, `CoverArt` `fillBounds` param, `Settings.recentCoverArtUris` fallback chain (up to 20 covers). Renamed existing `PaletteStyle.AlbumCover` (ordinal `9`) label to **"Album Colour"** and added new `PaletteStyle.AlbumCoverBackdrop` (ordinal `10`) labeled **"Album Cover"** (EN/RU/UK strings). Added `FullArtworkBlurBackdrop` on track list and `ArtworkMeshBackdrop` + `artworkBottomFade` on expanded player. |
| `a87a265` | `1.3.0.20` | Included `AlbumCoverBackdrop` in cover-tint `displayedScheme` so mini player & surfaces follow cover palette; changed cover to 1:1 edge-to-edge (`fillBounds = false`); restored exact original title/slider/controls vertical position via cover-sized `Spacer`; dimmed inactive Shuffle icon. |
| `3351d33` | `1.3.0.21` | Lowered cover by `44.dp`, slightly expanded height to `maxWidth * 1.06f` (`fillBounds = true`), added optional `topFraction` feather to `artworkBottomFade`, added `FullArtworkBlurBackdrop` to `LyricsSheet`, matched `TrackListItem` active highlight to mini player bar color formula. |
| `b4d0d60` | `1.3.0.22` | Added cached `topLuminance` & `overallLuminance` analysis in `BitChordCoverBackdrop.kt` for adaptive darkening on bright/white artwork (stronger top scrim up to `0.72` + lower backdrop darkening up to `+0.28` in dark theme); added `iconTint` to `TrackMenuButton`; raised cover to `(statusBarTop - 4.dp).coerceAtLeast(0.dp)` with tight `topFraction = 0.05f`; softened `FullArtworkBlurBackdrop` (`FULL_BLUR_PASSES = 2`, `radius = min/16`, lifted vibrance, scrim `0.18/0.26/0.38` dark); extended `FullArtworkBlurBackdrop` to `Queue`, `SettingsSheet` (including `AboutPage`), and `TrackInfoSheet`; removed hardcoded `lyrionPurple` / `lyrionBranded()` on `AboutPage` in Album Cover mode; softened `SettingsItem` opacity to `0.78f`; matched `QueueItem` active highlight to mini player bar. |
| *(this commit)* | `1.3.0.23` | Made **Shuffle** and **Repeat ("boucle")** top bar buttons use the exact same color as their peer icons (`topBarIconTint` / `onSurfaceVariant` when active, dimmed `.copy(alpha = 0.38f)` when inactive/off) across all 3 `ExpandedPlayer` layouts instead of `MaterialTheme.colorScheme.primary`. Added this `FOLLOW_UP.md` guide. |
| `a6f0315` | `1.3.0.24` | Optimized seek bar animation drawing, removed global Coil crossfades, and softened sheet/navigation transitions. |
| *(this work)* | `1.3.0.25` | Studied Mochy-Music and BitChord motion patterns; added optional cached-art glass mini player, spring press feedback, animated play/pause icons, and a current-track equalizer/stop indicator; removed the track-row highlight. |
| *(this work)* | `1.3.0.26` | Registered YouTube text shares and routed shared video URLs into Downloads; upgraded `youtubedl-android` to `0.18.1` for bundled QuickJS support, addressing the missing-runtime / YouTube 403 extraction failure. |

---

## 3. Build, Versioning & Release Process

### Environment Requirements
- **OS / Shell:** Windows PowerShell 5.1 (use `;`, **not** `&&` or `||`, and do not pipe `adb` to `Select-Object -First` when checking exit codes).
- **JDK:** `JAVA_HOME = "C:\Program Files\Java\jdk-17"` (already configured inside `build-releases.ps1`, must be set explicitly when calling `.\gradlew.bat` directly).
- **ADB:** `C:\Android\platform-tools\adb.exe`
- **Gradle unit tests:**
  ```powershell
  $env:JAVA_HOME = "C:\Program Files\Java\jdk-17"
  $env:Path = "$env:JAVA_HOME\bin;$env:Path"
  Set-Location "C:\code projects\music app\lotus-music-player"
  .\gradlew.bat testDebugUnitTest
  ```

### Version Bumping (`app/build.gradle.kts`)
Every local build installed to the phone **must** bump both `versionCode` and `versionName` in `app/build.gradle.kts`:
```kotlin
versionCode = 1_003_026
// Local laptop build: bump the last digit for every build made here.
versionName = "1.3.0.26"
```
- **Scheme:** `1.3.0.XX` maps to `versionCode = 1_003_0XX` (strictly monotonic so `adb install -r` never hits `INSTALL_FAILED_VERSION_DOWNGRADE`).
- Next local build after this doc: `1.3.0.27` / `1_003_027`.

### Building Release APKs
Run from the repo root:
```powershell
Set-Location "C:\code projects\music app\lotus-music-player"
.\build-releases.ps1          # incremental build (fast: ~4 min first ABI, ~4s second ABI)
.\build-releases.ps1 -Clean   # optional full clean build
```
Outputs go to `C:\code projects\music app\lyrion-releases\`:
- `lyrion-<version>-armeabi-v7a.apk` (32-bit — used by the user's Samsung `SM_A137F`)
- `lyrion-<version>-arm64-v8a.apk` (64-bit)

Each APK is sanity-checked by `build-releases.ps1` to verify it only contains native libs for its target ABI, and its SHA-256 hash is printed.

### Signing & Application ID
- `applicationId = "com.dn0ne.lotus"` with `applicationIdSuffix = ".release"` → installed package name is `com.dn0ne.lotus.release` (`.debug` for debug builds).
- `signingConfigs` loads `keystore.properties` or env vars (`KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`).
- On this laptop there is no release keystore, so release builds fall back to `C:\Users\Sicar\.android\debug.keystore`. **Keep this fallback intact** so updates install seamlessly over `1.3.0.15`–`1.3.0.26+` without wiping user data (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`).
- `isMinifyEnabled = true`, `isShrinkResources = true`, `isCrunchPngs = true`, `compileSdk = 35`, `targetSdk = 35`, `minSdk = 24`.

### Installing on the Test Device (Wireless ADB)
- **Device:** Samsung `SM_A137F`, `armeabi-v7a`, Android 14 (paired over wireless debugging).
- **Last known endpoint:** `192.168.11.100:39427` (IP/port may change if wireless debugging restarts; check with `adb devices -l` or `adb mdns services`).
- **Install & verify command:**
  ```powershell
  $adb = "C:\Android\platform-tools\adb.exe"
  $apk = "C:\code projects\music app\lyrion-releases\lyrion-1.3.0.26-armeabi-v7a.apk"
  & $adb -s 192.168.11.100:39427 install -r $apk
  Write-Host "INSTALL_EXIT=$LASTEXITCODE"
  if ($LASTEXITCODE -eq 0) {
      & $adb -s 192.168.11.100:39427 shell dumpsys package com.dn0ne.lotus.release | Select-String "versionCode=|versionName="
  }
  ```

---

## 4. Key Architecture & Design Constraints to Remember

1. **`PaletteStyle` enum ordinals are persisted:**
   - Ordinal `9` = `AlbumCover` (UI label: **"Album Colour"** — extracts color palette only).
   - Ordinal `10` = `AlbumCoverBackdrop` (UI label: **"Album Cover"** — extracts color palette AND enables BitChord-style cover backdrop across the app).
   - **Never reorder existing ordinals** or rename enum entries without migration.
2. **Cover backdrop fallback chain:**
   - `Settings.recentCoverArtUris` persists up to 20 unique cover URIs.
   - `resolveArtworkBackdrop()` walks `[currentTrack.coverArtUri, ...recentCoverArtUris]` and caches `ArtworkMesh`, `fullBlur`, and `(topLuminance, overallLuminance)` in LRU caches.
3. **CompositionLocals provided in `PlayerScreen.kt`:**
   - `LocalAlbumCoverBackdropActive` (`Boolean`)
   - `LocalResolvedArtworkBackdrop` (`ResolvedArtworkBackdrop?`)
   - `LocalArtworkBackdropDarkTheme` (`Boolean`)
   - Any new full-screen overlay should check `LocalAlbumCoverBackdropActive.current` and render `FullArtworkBlurBackdrop` behind its content instead of an opaque `.background(surface)` / `.background(background)`.
4. **Expanded player geometry & colors:**
   - **Do not** alter button order, layout, or vertical position of title, artist, seekbar, or playback controls (the `Spacer` in `PlayerSheet.kt` mirrors the original 1:1 cover height so controls stay locked in place).
   - Top bar buttons (expand, queue, lyrics, shuffle, repeat, overflow menu) all share `topBarIconTint` (`MaterialTheme.colorScheme.onSurfaceVariant` outside backdrop mode). Inactive shuffle/repeat dim to `.copy(alpha = 0.38f)` rather than switching to `primary`.
5. **Mini player & active track highlight color formula:**
   - Both `PlayerSheet.kt` (mini player bar), `TrackListItem.kt`, and `QueueItem.kt` use:
     ```kotlin
     Color.White.copy(alpha = 0.14f).compositeOver(MaterialTheme.colorScheme.background)
     ```
6. **Current scope boundary:**
   - Earlier the user explicitly asked **not** to borrow other unrequested features from `BitChord` or `Mochy-Music` yet. Only implement features the user asks for.
7. **Always verify before installing:**
   - Run `.\gradlew.bat testDebugUnitTest` → commit & push to `fix/architecture-and-bugs` → run `.\build-releases.ps1` → install the `armeabi-v7a` APK via `adb install -r` → report commit hash, APK links, and SHA-256 hashes.
