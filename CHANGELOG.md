# Changelog

## v1.3.6

### Android 14+ Partial Photo Access
- Added `MediaPermissionState` (`Full`, `PartialOnly`, `None`) so Lumen distinguishes limited photo selection (`READ_MEDIA_VISUAL_USER_SELECTED`) from full media access on Android 14+.
- Added a non-blocking banner on Backup, Device Folders, and Onboarding when only partial photo access is granted, with direct buttons to open App Settings or All Files access.
- Updated Log Viewer diagnostics and Dev Diagnostics to flag partial-only access instead of reporting storage access as healthy.
- Guarded background MediaStore watermark scans in `LumenApplication` and `FolderWatcherManager` so watermarks do not skip over newly captured photos while access is limited.

### Upload, Dedup & Sync Reliability
- Narrowed `remoteDedupMutex` in `UploadRepository` to pace the 60ms request slot without blocking other upload workers during network calls.
- Fixed a circuit-breaker gap where a `TOKEN_EXPIRED` retry that hit `SIGN_IN_REQUIRED`, `ACCOUNT_RESTRICTED`, or `RATE_LIMITED` could keep retrying remaining queued items instead of blocking the account.
- Guarded `syncFoldersToAlbums` cleanup with an identity check (`albumSyncJob === job`) so a cancelled sync cannot wipe state for a newly started sync.

### Multi-Account, Updater & Diagnostics
- Synchronized `AccountRepository` state mutations and made `InMemorySharedPreferences` thread-safe.
- Fixed `SettingsRepository.removeAccountData()` wiping `_recentAlbumsFlow` for other signed-in accounts.
- Wired SHA-256 checksum extraction from release notes into `UpdateRepository.checkForUpdatesViaWebRedirect()`.
- Added `SupervisorJob()` and 512 KB `.1` crash-log rotation in `LumenLogger`, moved crash-log reads off the main thread in `LogViewerDialog`, and moved `GooglePhotosClient.resolveAlbumInput` to a companion method so adding an album does not allocate a new `OkHttpClient` on the UI thread.
- Cleared Compose `MutableCollectionMutableState` and `AutoboxingStateCreation` Lint warnings and all Kotlin compiler warnings in `LumenLogger`.
