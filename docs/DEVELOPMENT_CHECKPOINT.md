# Vesper Development Checkpoint — v2.2.30

## Summary of Completed Phases

### Phase 1 — Audio Synchronization & Connection Repair
- **1.1 Strict Host-to-Listener Part Assignment (`ChoirSyncScreen.kt`):** Removed the fallback chain (`?: Full Mix ?: firstOrNull()`) in the Singer sync loop. Singers now match tracks strictly by exact assigned role (`it.role.equals(snap.assignedRole, ignoreCase = true)`). When a part has no assigned audio track, playback stops immediately, cached track references are cleared, and the Singer remains silent (`"Silent — No <Part> track assigned"`).
- **1.2 Automatic Synchronization & Drift Correction (`ChoirSyncScreen.kt`, `ChoirSyncListenerClient.kt`):** Preserved Host audible-head heartbeat (`startPositionMs` + `startAtHostMs`), automatic NTP-style multi-sample clock sync on join, automatic clock re-sync on Wi-Fi reconnect recovery, and continuous phase-locked drift correction (`±28ms` gentle rate adjustment, `>130ms` hard seek).
- **1.3 Zero-Calibration Normal Workflow:** Removed the mandatory manual calibration slider from the primary Singer screen; optional fine-tune offset and manual clock re-sync remain tucked inside a collapsed Troubleshooting drawer (`Tune` icon).

### Phase 2 — Simplified Rehearsal Player Interface
- Redesigned the connected Singer screen into a **Lyrics-First Rehearsal View**: compact top strip (Assigned Part badge, Song Title, live sync status, mute toggle, troubleshooting drawer) above a full-height scrollable lyrics canvas with active LRC line highlighting and auto-scroll. Assigned audio runs cleanly in the background.

### Phase 3 — Song Lyrics Acquisition & Editing
- **3.1 Legitimate Online Lyrics (`OnlineSongsClient.kt`):** Added LRCLIB (`https://lrclib.net/api/search`) client returning plain lyrics and synced LRC timestamps (`[mm:ss.xx]`).
- **3.2 Host Lyrics Editor (`ChoirSyncScreen.kt`, `choirsync.rs`, `engine.rs`, `jni_bridge.rs`):** Added persisted `ChoirSong.lyrics`, `VesperNative.setChoirSongLyrics(songId, lyrics)`, live broadcast via `/api/session.json` (`active_song_lyrics`), and an in-app Host Lyrics Editor supporting online LRCLIB lookup, raw/LRC text editing, and line-by-line add/delete/reorder.
- **3.3 Lyric Alignment:** Uses synced LRC timestamps from LRCLIB or director-edited `[mm:ss.xx]` markers for accurate real-time line highlighting rather than unreliable raw frequency-to-text extraction.

### Phase 4 — Worship Presentation Bug Fixes & Typography
- **4.1 Stray `"1 csn"` Investigation:** Audited `hymns.tsv.gz`, `VesperProjector.kt`, `lan_server.rs`, and `WorshipPresentScreen.kt`; verified zero occurrences of `"csn"` in bundled data/templates and eliminated repeated slide title headers and text truncation artifacts.
- **4.2 Song Slide Structure (`bible.rs`, `engine.rs`, `VesperProjector.kt`, `lan_server.rs`, `WorshipPresentScreen.kt`):** Enforced **Slide 1 = Song Title Slide** (title + subtitle only) and **Slide 2+ = Lyrics Only** (no repeated title header).
- **4.3 Zero Clipping & Auto-Fit:** Removed `maxLines = 4` / `TextOverflow.Ellipsis` from `StagePreviewCanvas`; added dynamic auto-fit font sizing across `StagePreviewCanvas`, HDMI `VesperProjector.kt`, and LAN Browser Receiver `lan_server.rs`.
- **4.4 Font Customization:** Added persisted `font_family` (`serif`, `sans`, `mono`), `font_weight` (`normal`, `medium`, `bold`), `text_align` (`left`, `center`, `right`), and `line_spacing_pct` (`105%–180%`) via `VesperNative.setPresentationStyle(...)`.

### Phase 5 — WYSIWYG Preview & Connected Device Mirroring
- Synchronized exact 16:9 layout, Title/Lyrics slide rules, auto-fit sizing, and typography settings across Stage Preview, HDMI Projector, and LAN Browser Receiver.

### Phase 6 — Multi-Verse Bible Presentation Fix
- Fixed `combinedSelection()` in `OrganizedBibleBrowser` to generate exact verse-range headers (e.g., `John 3:16–17`, never `+ 1 more`) and join selected verses with single newlines (`"16 ...\n17 ..."`) so `paginate_slide(..., "SCRIPTURE")` displays all selected verses simultaneously on one slide, splitting only when exceeding safe readable capacity.

### Phase 7 — Separate Local & Online Song Browser
- Split `SongsOperatorTab` into **`Local | Online`** tabs with LRCLIB search, loading/error/offline states, `"Saved Offline"` badge detection, one-tap offline import, and direct `Show Live` presentation.

### Phase 8 — Automatic Song Presenter (Auto Slider)
- Added a single-timer `LaunchedEffect` Auto Presenter bar (`5s`, `8s`, `12s`, `18s`, `25s`, Play/Pause, optional Loop) that auto-stops on the final slide (unless Loop is enabled) and resets cleanly on manual `< / >` navigation or slide changes.

### Phase 9 — Automated Tests & Verification
- Added Rust unit tests in `rust/vesper-core/src/bible.rs` covering song Title Slide 1 + Lyrics Slide 2+ pagination, multi-verse simultaneous scripture grouping, and oversized passage auto-splitting, executed in CI via `cargo test`.

### Known Limitations
- Automatic word-level lyric alignment from raw unlabelled audio files (without LRC timestamps or cloud ASR) is intentionally not simulated; songs without LRC timestamps display full readable lyrics and support manual `[mm:ss.xx]` timestamping or LRCLIB synced lookup.
- Online song/lyrics lookup requires internet connectivity and depends on LRCLIB availability; all imported songs and all 413 bundled hymns + 92,538 offline Bible verses remain 100% offline-ready.


---

# Production Readiness & Security Hardening Checkpoint (Branch `hardening/production-readiness`)

## Summary of Verified Changes

### Phase 1 — Production Build & Release Security
- **Strict Release Signing (`android/app/build.gradle.kts`):** Removed silent fallback to the debug keystore. Release builds fail fast with `GradleException` if any signing secret (`ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`) is missing or unreadable, or if `vesperVersionName` is not strict semver (`X.Y.Z`) / `vesperVersionCode < 42`.
- **Preserved Production Signing Identity:** Audited published `Vesper-v2.2.42.apk` (APK Signature Scheme v2, `CN=Vesper Worship, O=Vesper, C=PH`, SHA-256 `C2:ED:FB:50:BF:15:01:BF:3E:A7:BF:15:60:CD:23:D8:C3:56:ED:CB:C1:3E:4F:8F:EF:D4:F9:4F:B8:23:04:29`). CI release job verifies this exact fingerprint via `apksigner verify --verbose --print-certs`.
- **Separated CI & Release Pipeline (`.github/workflows/build-apk.yml`):**
  - `verify` job (`permissions: contents: read`): runs `cargo fmt -- --check`, `cargo clippy`, `cargo test`, `cargo ndk` (`arm64-v8a` & `armeabi-v7a`), `gradle testDebugUnitTest`, `gradle lintDebug`, `gradle assembleDebug`, ABI/badging checks, and a negative test proving `assembleRelease` rejects missing signing secrets.
  - `release` job (`permissions: contents: write`, gated strictly to `refs/tags/v*`): builds signed Release APK with deterministic monotonic `versionCode = MAJOR*10000 + MINOR*100 + PATCH`, verifies signature/fingerprint/ABIs, generates `SHA256SUMS.txt`, and publishes to GitHub Releases.

### Phase 2 — Built-In Updater Hardening (`VesperUpdater.kt`)
- Enforced HTTPS-only downloads, trusted GitHub download hosts on all redirect hops (max 5 hops, loop detection, no HTTP downgrade), download size limits (1 MB – 150 MB), strict semver tag validation, SHA-256 verification against release asset digest / `SHA256SUMS.txt`, automatic `.part` cleanup on error/corruption, and installation strictly after integrity verification passes.

### Phase 3 — LAN & ChoirSync Security
- **ChoirSync Pairing & Auth (`choirsync.rs`, `ChoirSyncListenerClient.kt`, `ChoirSyncScreen.kt`):** Added Host-generated 6-digit pairing code (15-min TTL, rotatable), Host Approve/Remove controls, 8-hour bearer token auth on `/api/session.json`, `/api/member_status` (bound to token owner), and `/api/track/{id}`, seamless token-based reconnects, minimal `/api/discover` endpoint, and scrubbed UDP discovery responses.
- **LAN Browser Receiver (`lan_server.rs`, `WorshipPresentScreen.kt`):** Added rotatable 8-char Receiver Access Code embedded in QR URL and enforced on `/api/live.json` and `/api/bg`, with a dark-themed TV/browser code-entry gate if opened without `?token=`.
- **Local APK Share (`LocalApkShareServer.kt`, `HomeScreen.kt`):** Added `SecureRandom` 16-char session token, 10-minute auto-expiry, bounded 4-worker thread pool + semaphore, max 15 downloads per session, 15s socket read timeout, GET-only enforcement, and clean shutdown.
- **Network Security Config (`network_security_config.xml`, `AndroidManifest.xml`):** Enforced HTTPS for all external domains (`github.com`, `githubusercontent.com`, `lrclib.net`, `youtube.com`, `youtu.be`, `googlevideo.com`) while preserving offline RFC1918 LAN HTTP guarded at the application layer by `ChoirSyncListenerClient.isPrivateLanHost()`.

### Phase 4 — Data Protection & Backup Rules
- Added `backup_rules.xml` and `data_extraction_rules.xml` preserving `vesper_state.json` / `.sha256` across backups/transfers while excluding temporary `updates/` caches and cloud backup of large `tracks/` directories.

### Phase 5 — Automated Verification Results (CI Run #44 on `hardening/production-readiness`)
- `cargo fmt -- --check`: Passed
- `cargo clippy --all-targets`: Passed
- `cargo test`: **15 passed, 0 failed** (including ChoirSync pairing/approval/expiry/revocation, LAN token verification, quick-reference Bible parser, lossless pagination, preview/live isolation, and semver comparison)
- `cargo ndk` (`arm64-v8a` & `armeabi-v7a`): Passed
- `gradle testDebugUnitTest`: Passed (`VesperUpdaterTest` + `LanSecurityTest`)
- `gradle lintDebug`: Passed
- `gradle assembleDebug`: Passed (verified `com.vesperworship.app`, `minSdkVersion:'26'`, both `arm64-v8a` & `armeabi-v7a` packaged)


---

## v2.4.0 Release Checkpoint — Offline QR Fix, ChoirSync Reliability, Boxless Lyrics & Interactive Tutorials

### Bug Fixes
- **Offline QR Sharing (`LocalApkShareServer.kt`, `VesperModels.kt`, `HomeScreen.kt`)**:
  - Added strict `isValidPrivateLanIp()` validation so `LocalApkShareServer` never generates invalid QR URLs when offline or on cellular data, surfacing clear Wi-Fi/Hotspot instructions with a Retry/Refresh action.
  - Expanded LAN interface detection for Android hotspot/tether interfaces (`softap*`, `tether*`, `bridge*`, `rndis*`) while filtering cellular/VPN/link-local (`v4-rmnet*`, `epdg*`, `ims*`, `p2p*`, `169.254.x.x`).
  - Added HTTP `HEAD`, `/favicon.ico` (`204`), and `Range` (`206 Partial Content` + `Accept-Ranges: bytes`) support for reliable Android browser/DownloadManager pre-flight and resumable transfers.
  - Enabled `ServerSocket.reuseAddress = true` and per-session `Semaphore` permits to prevent restart port/permit leaks.
- **ChoirSync Rust Host & Discovery (`choirsync.rs`, `jni_bridge.rs`, `ChoirSyncListenerClient.kt`)**:
  - Moved TCP client handling onto bounded worker threads (`MAX_TCP_WORKERS = 16`) so multi-MB track downloads never block `/api/discover`, `/api/time`, `/api/join`, or `/api/session.json`.
  - Added `maintain_host_session()` to automatically rotate expired 15-minute pairing codes and prune stale disconnected members (>35s without heartbeat), refreshing `last_seen_ms` on `/api/session.json` polls.
  - Added seamless token reconnect for both `Approved` and `Pending` members and distinct expired vs. incorrect pairing code errors.
  - Improved UDP broadcast discovery (dual-probe burst) and LAN subnet scanner (up to 2 subnets, 420–450ms timeouts, full deduplication).
- **ChoirSync Controls & Audio (`ChoirSyncScreen.kt`, `VesperAudioManager.kt`)**:
  - Fixed onset-compensated Host seek (`clamped - hostTrackOnsetMs`) so singers remain phase-locked after scrubbing or 10-second jumps.
  - Fixed collapsed Host dock Play/Pause toggle to pause/resume active sessions instead of restarting from 0ms.
  - Added monotonic `playbackGeneration` guard in `VesperAudioManager` so stale `MediaPlayer` completion callbacks cannot corrupt active playback state during rapid song switches.
  - Added Listener `lastSongId` stale-command guard on song transitions.

### Improvements
- Added **Previous Song** and **Next Song** buttons to the ChoirSync Host transport dock.
- Removed boxed bordered containers around lyrics in **Host Focus Song** and **Singer** views for a clean, readable layout.
- Extracted reusable `VesperCollapsibleAudioSection` in `VesperComponents.kt` and applied it consistently in both **ChoirSync** and **Library → ChoirSync**.
- Added live pairing code expiry countdown on Host and upfront 6-digit code validation on Singer.

### New Features
- **Boxless Fullscreen Lyrics (`VesperFullscreenLyricsOverlay`)**: Distraction-free fullscreen lyrics mode accessible from both ChoirSync Host Focus and Singer views.
- **Animated Interactive Tutorials (`InteractiveTutorial.kt`)**: 6 step-by-step animated walkthroughs (Getting Started, Worship Present & Displays, Library & Collapsible Audio, ChoirSync Host & Controls, Joining as Singer & Pairing, Offline QR Sharing) with progress indicators, Previous/Next/Skip/Exit controls, reduced-motion support, and direct "Try It Now" workflow launchers under **Settings → Interactive Tutorials**.


## v2.5.0 — Multi-Device ChoirSync Anti-Stutter, Gesture Dock, Circular Sliders & First-Install Tutorials

- **Multi-Device ChoirSync Sync & Exit Fix:**
  - Increased Rust ChoirSync TCP worker concurrency (`MAX_TCP_WORKERS`: 16 -> 48) with `TCP_NODELAY` enabled so large groups of simultaneous phones never contend for Host sockets.
  - Added 3-sample median drift filtering, wider anti-stutter deadband (`<= 45ms` normal speed, `55..280ms` gentle `1.025x/0.975x` rate trim, `> 280ms` for 2 consecutive polls + 3.5s seek cooldown), staggered per-device polling (`650ms + jitter` playing / `420ms + jitter` idle), and scaled multi-device `leadTimeMs` (`1400ms` for 2+ singers, `2200ms` for fresh track).
  - Fixed exit/disconnect orphan playback: Host exit and Broadcast Server toggle-off now broadcast `isPlaying = false` with a 550ms grace window before shutting down, and Singers automatically stop audio if Host disconnects (`consecutiveFailures >= 5`).
- **ChoirSync UX Improvements:**
  - Placed a 1-tap **Connect** button directly beside the 6-digit Host Pairing Code input (auto-scans if needed and connects immediately).
  - Removed the Play icon from the **Start Sync** / **Start Anyway** button for a cleaner label.
  - Replaced the collapsible controller chevron button with vertical swipe gestures (swipe up to expand, swipe down to collapse) and a top drag handle pill.
- **Tactile Circular Sliders (`VesperCircleSlider`):**
  - Replaced all Material 3 vertical-line sliders across Worship Present and ChoirSync with a custom circular thumb slider that smoothly enlarges with a soft halo when pressed or dragged.
- **First-Install Interactive Tutorial & Inset Fix:**
  - Fixed bottom button clipping (`All Topics` / `Next Step`) behind Android gesture navigation bars using proper system bar insets and scrollable step content.
  - Added automatic first-install onboarding launch of the Interactive Tutorial (persisted via `SharedPreferences`).
