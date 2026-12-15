# Lumen 1.3.6

A maintenance and reliability release that handles Android 14+ partial photo access cleanly, speeds up remote deduplication, and fixes several background sync, multi-account, and updater edge cases.

---

### New Features & UI
- **Android 14+ Partial Photo Access**: Added `MediaPermissionState` (`Full`, `PartialOnly`, `None`) so Lumen spots when Android only grants access to manually selected photos (`READ_MEDIA_VISUAL_USER_SELECTED`). When access is limited, **Backup**, **Device Folders**, and **Onboarding** now show a non-blocking banner with direct links to **App Settings** or **All Files Access**, and **Log Viewer** and **Dev Diagnostics** flag the limited permission with a **Fix** button.
- **What's New Catalog**: Added `v1.3.6` release highlights for the post-update sheet and **What's New** history in **About**.

---

### Bug Fixes & Improvements
- **Background Watermark Safety**: Guarded MediaStore watermark scans in `LumenApplication` and `FolderWatcherManager` so watermarks do not advance past newly captured photos while media access is partial or missing.
- **Parallel Remote Dedup & Auth Circuit Breaker**: Narrowed `remoteDedupMutex` in `UploadRepository` to pace only the 60ms request slot instead of holding the lock across full network calls. Also caught `SIGN_IN_REQUIRED`, `ACCOUNT_RESTRICTED`, and `RATE_LIMITED` errors on `TOKEN_EXPIRED` retries so a blocked account stops immediately instead of retrying every queued item.
- **Album Sync Restart Race**: Guarded `syncFoldersToAlbums` cleanup with an identity check (`albumSyncJob === job`) so cancelling an album sync and starting a new one no longer wipes the new sync's folder list.
- **Multi-Account & Concurrency Fixes**: Synchronized `AccountRepository` state updates, made the `InMemorySharedPreferences` fallback thread-safe, and fixed `SettingsRepository.removeAccountData()` clearing `_recentAlbumsFlow` for other signed-in accounts.
- **Updater Fallback Checksums**: Wired SHA-256 checksum extraction from release notes into `UpdateRepository.checkForUpdatesViaWebRedirect()`.
- **Logger, UI Thread & Lint Cleanup**: Added `SupervisorJob()` and 512 KB `.1` rotation to `LumenLogger`, moved crash-log reads off the main thread in `LogViewerDialog`, moved `GooglePhotosClient.resolveAlbumInput` to a companion method so adding an album no longer allocates a new `OkHttpClient` on the UI thread, and cleared Compose `MutableCollectionMutableState`, `AutoboxingStateCreation`, and `LumenLogger` compiler warnings.

---

### Internationalization & Translations
- **Synced Strings**: Added English and Indonesian (`values-in`) strings for the partial media access banner, limited permission status, and Fix actions.
