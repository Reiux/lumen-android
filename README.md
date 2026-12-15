<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset=".github/assets/banner-dark.png" />
  <source media="(prefers-color-scheme: light)" srcset=".github/assets/banner-light.png" />
  <img src=".github/assets/banner-light.png" alt="Lumen Android Banner" width="100%" />
</picture>

# Lumen

**Open-source Android backup client for Google Photos in original quality.**

<p align="center"><a href="https://github.com/Reiux/lumen-android/releases/latest"><img src="https://img.shields.io/github/v/release/Reiux/lumen-android?style=for-the-badge&logo=github&label=Release&labelColor=1E1B2E&color=6C63FF" alt="Latest Release" /></a> <a href="https://github.com/Reiux/lumen-android/releases"><img src="https://img.shields.io/github/downloads/Reiux/lumen-android/total?style=for-the-badge&logo=github&label=Downloads&labelColor=1E1B2E&color=4F46E5" alt="Downloads" /></a> <a href="https://developer.android.com"><img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white&labelColor=1E1B2E" alt="Android 8.0+" /></a> <a href="LICENSE"><img src="https://img.shields.io/github/license/Reiux/lumen-android?style=for-the-badge&label=License&labelColor=1E1B2E&color=3B82F6" alt="GPL-3.0 License" /></a> <a href="https://hosted.weblate.org/engage/lumen-android/"><img src="https://img.shields.io/weblate/progress/lumen-android?style=for-the-badge&logo=weblate&logoColor=white&label=Weblate&labelColor=1E1B2E&color=14B8A6" alt="Weblate Translations" /></a></p>

<p align="center"><a href="#download--verification"><b>Download</b></a> · <a href="#screenshots">Screenshots</a> · <a href="#features">Features</a> · <a href="#privacy--network-access">Privacy</a> · <a href="https://reiux.github.io/lumen-site/">Website</a> · <a href="https://github.com/Reiux/Lumen">Desktop App</a></p>

</div>

**Lumen** is an open-source Android client that backs up photos and videos straight from your phone to Google Photos in original quality. No root, no middleman servers, no ads, and no telemetry.

> [!NOTE]
> Lumen is an independent open-source project and is not affiliated with, endorsed by, or supported by Google LLC. Google Photos is a trademark of Google LLC. Read [Account Safety & Risks](#account-safety--risks) before signing in with a personal account.

---

## Screenshots

| Active Backup | Backup Folders | Accounts | Settings & Themes |
| :---: | :---: | :---: | :---: |
| <img src=".github/assets/screenshots/backup-active.jpg" width="210" alt="Active Backup" /> | <img src=".github/assets/screenshots/folders.jpg" width="210" alt="Backup Folders" /> | <img src=".github/assets/screenshots/accounts.jpg" width="210" alt="Accounts" /> | <img src=".github/assets/screenshots/settings-themes.jpg" width="210" alt="Settings & Themes" /> |

<details>
<summary><b>More screenshots (Onboarding & Additional Screens)</b></summary>
<br />

**Onboarding Flow**

| 1. Welcome | 2. Permissions | 3. Connect Account | 4. Preferences | 5. Ready |
| :---: | :---: | :---: | :---: | :---: |
| <img src=".github/assets/screenshots/onboarding-1-welcome.jpg" width="165" alt="Welcome" /> | <img src=".github/assets/screenshots/onboarding-2-permissions.jpg" width="165" alt="Permissions" /> | <img src=".github/assets/screenshots/onboarding-3-account.jpg" width="165" alt="Connect Account" /> | <img src=".github/assets/screenshots/onboarding-4-preferences.jpg" width="165" alt="Preferences" /> | <img src=".github/assets/screenshots/onboarding-5-ready.jpg" width="165" alt="Setup Complete" /> |

**Additional Screens**

| Idle State | Device Folders | Album Manager | Storage Settings |
| :---: | :---: | :---: | :---: |
| <img src=".github/assets/screenshots/backup-idle.jpg" width="210" alt="Backup Idle" /> | <img src=".github/assets/screenshots/device-folders.jpg" width="210" alt="Device Folders" /> | <img src=".github/assets/screenshots/albums.jpg" width="210" alt="Album Manager" /> | <img src=".github/assets/screenshots/settings-storage.jpg" width="210" alt="Storage Settings" /> |

</details>

---

## Download & Verification

Requires **Android 8.0 (API 26) or later**. Install directly from GitHub Releases, **Orion Store**, or add Lumen to Obtainium in one tap.

<p><a href="https://github.com/Reiux/lumen-android/releases/latest"><img src="https://img.shields.io/badge/GitHub-Releases-181717?style=for-the-badge&logo=github&logoColor=white" alt="Download from GitHub Releases" /></a> <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22com.reiux.lumen%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2FReiux%2Flumen-android%22%2C%22author%22%3A%22Reiux%22%2C%22name%22%3A%22Lumen%22%2C%22preferredApkIndex%22%3A0%2C%22additionalSettings%22%3A%22%7B%5C%22apkFilterRegEx%5C%22%3A%5C%22lumen-release%5C%5C.apk%5C%22%7D%22%7D"><img src="https://img.shields.io/badge/Add%20to-Obtainium-6C63FF?style=for-the-badge&logo=android&logoColor=white&labelColor=1E1B2E" alt="Add to Obtainium" /></a> <a href="https://rookieenough.github.io/Orion-Data/app/?id=lumen-android"><img src="https://img.shields.io/badge/Get%20it%20on-Orion%20Store-3B82F6?style=for-the-badge&logo=android&logoColor=white&labelColor=1E1B2E" alt="Get it on Orion Store" /></a></p>

| Build | Package ID | Purpose |
|---|---|---|
| `lumen-release.apk` | `com.reiux.lumen` | Signed production build for everyday use |
| `lumen-test-debug.apk` | `com.reiux.lumen.dev` | Debug build with developer diagnostics (installs side-by-side) |

**Release APK Certificate SHA-256**

```text
697c9d2360ae5714a88695e4c9e8bc1c370b1c5bd1a0a0c57b637e16c271fbf3
```

Every GitHub release includes per-APK SHA-256 checksums, and the built-in updater verifies downloaded APKs against them before installing.

---

## Features

| Capability | What it does |
|---|---|
| **Original Quality & EXIF GPS** | Uploads photos and videos in full resolution while preserving EXIF GPS location metadata. |
| **Pause, Resume & Per-Item Retry** | Streams files in 512 KiB resumable chunks so pausing mid-file keeps progress. Control from the app, notification, or Quick Settings tile. |
| **Folders, Album Sync & Auto-Delete** | Browse local device folders, map folders to Google Photos albums, sync already-uploaded photos into albums, and enable **Delete after backup** per folder. |
| **Deduplication & Smart Sync** | Checks local and remote hashes before uploading, respects Wi-Fi/charging rules, and detects Android 14+ partial photo access before auto-backup misses new shots. |
| **Share Sheet & Shortcuts** | Send media directly to Lumen from any gallery or file manager, or long-press the launcher icon for quick actions. |
| **Material 3 Expressive & Adaptive UI** | Built with Jetpack Compose, custom themes, Android 16+ Live Update progress chips, and hinge-aware Tabletop and two-pane layouts for foldables and tablets. |
| **Diagnostics & OEM Guides** | Built-in self-diagnostics, live redacted logs, and battery setup guides for Xiaomi, Samsung, and OnePlus devices. |

<details>
<summary><b>Supported file formats</b></summary>
<br />

| Category | Formats |
|---|---|
| Images | JPEG, PNG, WEBP, HEIC, GIF, RAW (DNG) |
| Videos | MP4, MOV, WEBM, MKV, 3GP, AVI |

</details>

---

## Privacy & Network Access

Lumen runs locally on your phone with zero analytics, ads, or telemetry. Sign-in issues a Google OAuth token scoped to Google Photos uploads — Lumen never sees your password, Gmail, or Google Drive.

| Endpoint | Purpose | Required |
|---|---|---|
| `android.clients.google.com` | OAuth token exchange for Google Photos | Yes |
| `photos.googleapis.com` & `photosdata-pa.googleapis.com` | Direct media uploads, remote hash dedup, and album sync | Yes |
| `api.github.com` / `github.com` / `raw.githubusercontent.com` | Optional in-app update checks and release notes | No (can be disabled in Settings) |

---

## Account Safety & Risks

> [!WARNING]
> Lumen is an unofficial client that uses Google's mobile upload endpoints rather than a public API.
>
> - **Terms of Service**: Using unofficial clients may violate Google's Terms of Service. Google can sign you out, rate-limit, or restrict an account at any time.
> - **Use a secondary account**: Avoid signing in with your primary personal, work, school, or banking Google account.
> - **Keep local copies**: Never rely on Google Photos as your only copy. Keep originals until you have verified your backups.
> - **Avoid repeated sign-ins**: If Google logs you out or flags your account, Lumen pauses automatically. Do not spam sign-in attempts.

---

## Translations

Help translate Lumen into your language on [Hosted Weblate](https://hosted.weblate.org/engage/lumen-android/) or read [TRANSLATING.md](TRANSLATING.md).

<p><a href="https://hosted.weblate.org/engage/lumen-android/"><img src="https://hosted.weblate.org/widget/lumen-android/app/multi-auto.svg" alt="Translation status" /></a></p>

---

## Building from Source

<details>
<summary><b>Build instructions (JDK 17/21, Android SDK)</b></summary>
<br />

Official releases are signed with a private keystore. Local builds without `keystore.properties` or `LUMEN_KEYSTORE_*` environment variables should build the `debug` variant (`com.reiux.lumen.dev`), which installs side-by-side with official releases:

```bash
git clone https://github.com/Reiux/lumen-android.git
cd lumen-android

# Build debug APK
env -u ANDROID_PREFS_ROOT ./gradlew assembleDebug

# Run unit tests
env -u ANDROID_PREFS_ROOT ./gradlew testDebugUnitTest
```

To build a signed release APK locally, provide `keystore.properties` (or `LUMEN_KEYSTORE_FILE`, `LUMEN_KEYSTORE_PASSWORD`, `LUMEN_KEY_ALIAS`, `LUMEN_KEY_PASSWORD`) and run `./gradlew assembleRelease`.

</details>

---

## Credits & License

- **Developer**: [Reiux](https://github.com/Reiux)
- **Core Protocol**: [xob0t/gotohp](https://github.com/xob0t/gotohp) for reverse-engineering the Google Photos upload protocol and authentication flow.

Licensed under the [GNU General Public License v3.0 (GPL-3.0)](LICENSE). Provided "as-is" without warranty.
