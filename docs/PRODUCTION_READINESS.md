# Vesper — Production Readiness, Security & Operations Guide

## 1. Application Architecture

Vesper is an offline-first Android worship projection and choir rehearsal application combining a native Rust core with a Kotlin + Jetpack Compose shell:

- **Rust Core (`rust/vesper-core`, compiled to `libvesper_core.so` for `arm64-v8a` and `armeabi-v7a`):**
  - Offline Scripture search & lossless slide pagination (`bible.rs`) across bundled KJV, Tagalog (Ang Biblia), and Hiligaynon (Biblica® Libre Ang Pulong Sang Dios, CC BY-SA 4.0) resources, plus 413+ bundled classic hymns.
  - Worship state machine (`engine.rs`) with strict Preview vs. Live / Logo / Blackout isolation and atomic SHA-256-verified state persistence (`vesper_state.json`).
  - ChoirSync LAN host discovery (UDP `18764`) and authenticated HTTP session/audio server (TCP `18765`, `choirsync.rs`).
  - LAN Browser Receiver HTTP server (TCP `18770`, `lan_server.rs`) for TV/laptop/tablet audience projection.
  - JNI bridge (`jni_bridge.rs`) exposing thread-safe native entry points to Kotlin.
- **Android Shell (`android/app`, package `com.vesperworship.app`, `minSdk = 26`, `targetSdk = 35`):**
  - Jetpack Compose UI (`HomeScreen.kt`, `WorshipPresentScreen.kt`, `ChoirSyncScreen.kt`).
  - Native HDMI / USB-C / wireless external display projection via `DisplayManager` + `Presentation` (`VesperProjector.kt`).
  - ChoirSync audio engine & LAN listener client (`VesperAudioManager.kt`, `ChoirSyncListenerClient.kt`).
  - SHA-256-verified in-app GitHub Releases updater (`VesperUpdater.kt`) and temporary token-protected offline APK sharing (`LocalApkShareServer.kt`).

---

## 2. Production Build & Signing Requirements

Release builds are strictly protected in `android/app/build.gradle.kts`:

- **No debug signing fallback:** Release builds never fall back to the Android debug keystore. If any required signing credential or keystore file is missing, Gradle aborts immediately with a `GradleException` without printing secrets.
- **Required environment variables (mapped from GitHub Actions Secrets):**
  - `ANDROID_KEYSTORE_PATH` (decoded in CI from `ANDROID_KEYSTORE_BASE64`)
  - `ANDROID_KEYSTORE_PASSWORD`
  - `ANDROID_KEY_ALIAS`
  - `ANDROID_KEY_PASSWORD`
- **Preserved Production Signing Identity (verified from published `v2.2.42` APK):**
  - **Subject / Issuer:** `CN=Vesper Worship, O=Vesper, C=PH`
  - **Validity:** `2026-12-08` to `2054-04-25`
  - **APK Signature Scheme:** v2 + v3
  - **SHA-256 Certificate Fingerprint:**
    `C2:ED:FB:50:BF:15:01:BF:3E:A7:BF:15:60:CD:23:D8:C3:56:ED:CB:C1:3E:4F:8F:EF:D4:F9:4F:B8:23:04:29`
  - **SHA-1 Certificate Fingerprint:**
    `08:13:EB:9C:DE:35:26:A4:50:5A:10:6C:7B:BE:D0:4A:B4:E6:2F:07`
  - **Important:** Never generate or substitute a replacement signing key. Changing the signing key breaks in-place Android upgrades for existing Vesper installations.
- **Version Consistency:**
  - Local/dev builds default to `versionName = "2.2.42-dev"` and `versionCode = 42`.
  - Production release builds enforce strict semantic versioning (`X.Y.Z`) and deterministic monotonic `versionCode = MAJOR * 10000 + MINOR * 100 + PATCH` (e.g., `v2.3.0` -> `versionCode = 20300`, strictly greater than `42`).

---

## 3. GitHub Actions CI/CD Configuration

`.github/workflows/build-apk.yml` strictly separates verification from production release publishing using least-privilege permissions:

1. **`verify` job (`permissions: contents: read`):** Runs on pushes to `main` / `hardening/**`, pull requests to `main`, `workflow_dispatch`, and release tags.
   - `cargo fmt -- --check`
   - `cargo clippy --all-targets`
   - `cargo test`
   - `cargo ndk` release build for `arm64-v8a` and `armeabi-v7a`
   - `gradle testDebugUnitTest`
   - `gradle lintDebug`
   - `gradle assembleDebug`
   - Verifies Debug APK packages both ABIs, package ID `com.vesperworship.app`, and `minSdkVersion:'26'`
   - Negative security check: verifies `gradle assembleRelease` fails fast when signing credentials are absent
   - Uploads Debug APK as a 7-day non-release CI artifact
2. **`release` job (`needs: verify`, `if: startsWith(github.ref, 'refs/tags/v')`, `permissions: contents: write`):** Runs ONLY when an approved semantic version tag (`vX.Y.Z`) is pushed.
   - Validates tag format and presence of all 4 signing secrets
   - Decodes keystore to `$RUNNER_TEMP` (`chmod 600`) and deletes it in `if: always()`
   - Builds Rust native libraries (`arm64-v8a` & `armeabi-v7a`) and signed Release APK
   - Verifies APK signature via `apksigner verify --verbose --print-certs` and asserts the certificate SHA-256 fingerprint matches the production key (`C2:ED:FB:50:...`)
   - Validates `aapt2 dump badging` metadata and both native ABIs inside the APK
   - Generates `SHA256SUMS.txt` and publishes `Vesper-v<X.Y.Z>.apk`, `Vesper-latest.apk`, and `SHA256SUMS.txt` to GitHub Releases

### Required GitHub Repository Secrets
All 4 secrets are already configured on `kzen390-debug/vesper`:
- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

---

## 4. Release, Verification, Update & Rollback Procedures

### Generating the Next Production Release
1. Merge the verified working branch (`hardening/production-readiness`) into `main` after review and passing CI.
2. Update `rust/vesper-core/Cargo.toml` version to match the target release (e.g., `2.3.0`) if desired.
3. Create and push an annotated semantic version tag from `main`:
   ```bash
   git checkout main
   git pull origin main
   git tag -a v2.3.0 -m "Release Vesper v2.3.0"
   git push origin v2.3.0
   ```
4. Monitor the `Vesper CI & Production Release` workflow until both `verify` and `release` jobs succeed.

### Manual APK & SHA-256 Verification
```bash
sha256sum -c SHA256SUMS.txt
apksigner verify --verbose --print-certs Vesper-v2.3.0.apk
unzip -l Vesper-v2.3.0.apk | grep libvesper_core.so
```

### In-App Update Verification (`VesperUpdater.kt`)
1. Queries `https://api.github.com/repos/kzen390-debug/vesper/releases/latest` over HTTPS.
2. Validates semantic version tag and compares against `BuildConfig.VERSION_NAME`.
3. Selects the versioned APK asset (`Vesper-v<X.Y.Z>.apk`), verifies trusted GitHub HTTPS URLs on all redirect hops (max 5 hops, loop detection, no HTTP downgrade), and enforces size bounds (1 MB – 150 MB).
4. Retrieves expected SHA-256 from asset metadata or `SHA256SUMS.txt`, computes SHA-256 while streaming to `.part`, rejects missing/mismatched checksums or truncated downloads, and deletes partial files on failure.
5. Launches Android's Package Installer via `FileProvider` only after full integrity verification passes.

### Rollback Procedure
Android prevents installing a lower `versionCode` over a higher one without uninstalling. To roll back a faulty production release while preserving user data:
1. Delete or mark the faulty GitHub Release as pre-release so the built-in updater stops offering it.
2. Revert the offending commit(s) on `main`.
3. Tag a new forward patch release (e.g., `v2.3.1`, higher `versionCode`) so affected devices can upgrade cleanly in-place without data loss.

---

## 5. LAN Ports, Protocols & Device Pairing Security

| Port | Protocol | Service | Access Control |
|---|---|---|---|
| `18764` | UDP | ChoirSync LAN discovery | Responds with Host name & port only (`Pairing Required`); no song list, lyrics, or credentials broadcast. |
| `18765` | TCP (HTTP) | ChoirSync Host API | `/api/discover` & `/api/time` expose minimal non-sensitive metadata. `/api/join` requires active 6-digit Host Pairing Code (15-min TTL) or valid reconnect token. New devices start `Pending` until Host approves. `/api/session.json`, `/api/member_status` (bound to token owner), and `/api/track/{id}` require `Authorization: Bearer <token>` (8-hour TTL, revocable by Host via Remove). |
| `18770` | TCP (HTTP) | LAN Browser Receiver | Read-only GET server. `/api/live.json` and `/api/bg` require 8-char Receiver Access Code (`?token=` or `X-Vesper-Token`), embedded in the QR code and rotatable from Worship Present → Display. |
| `18780` | TCP (HTTP) | Local APK Share | Explicitly user-initiated, protected by a 16-char `SecureRandom` token, 10-minute auto-expiry, max 4 concurrent clients, max 15 downloads per session, 15s socket timeout, GET-only. |

### Network Security Policy (`network_security_config.xml`)
- External services (`github.com`, `githubusercontent.com`, `lrclib.net`, `youtube.com`, `youtu.be`, `googlevideo.com`) strictly enforce HTTPS (`cleartextTrafficPermitted="false"`).
- Because Android's `network_security_config.xml` does not support RFC1918 IPv4 CIDR wildcards, base cleartext remains permitted solely for offline local LAN/hotspot HTTP; `ChoirSyncListenerClient.isPrivateLanHost()` strictly blocks non-RFC1918/non-loopback targets at the application layer.

---

## 6. Android Permissions & Data Protection

### Permissions Audit (`AndroidManifest.xml`)
- `INTERNET`: HTTPS GitHub update checks/downloads, LRCLIB online lyrics search, and local LAN HTTP servers/clients.
- `ACCESS_NETWORK_STATE`: Detect offline vs. online status gracefully.
- `ACCESS_WIFI_STATE`: Identify active Wi-Fi/hotspot interface for LAN IP display and subnet scanning.
- `CHANGE_WIFI_MULTICAST_STATE`: Acquire `WifiManager.MulticastLock` during ChoirSync UDP `18764` discovery.
- `REQUEST_INSTALL_PACKAGES`: Invoke Android Package Installer via `FileProvider` for verified direct APK updates.

### Backup & Restore (`backup_rules.xml`, `data_extraction_rules.xml`)
- **Cloud Backup:** Includes `vesper_state.json` and `vesper_state.json.sha256` (custom hymns, service plans, sermon notes, presentation settings). Excludes `updates/` (temporary APK downloads) and `tracks/` (large audio files).
- **Device-to-Device Transfer (Android 12+):** Includes `vesper_state.json`, `vesper_state.json.sha256`, and `tracks/`; excludes `updates/`.

---

## 7. Manual Physical-Device Testing Checklist

Automated CI validates Rust/Kotlin unit logic, formatting, lint, ABI packaging, and signing enforcement, but cannot validate physical hardware radios or displays. Before publishing a public tag, verify on physical Android devices:
- [ ] **Upgrade-in-place:** Install new signed APK over existing `v2.2.42` installation; verify custom hymns, service items, and sermon notes survive.
- [ ] **Offline core:** Enable Airplane Mode; verify KJV/TAG/HIL Bible search, bundled hymns, and Worship Present slide projection work with zero internet.
- [ ] **Physical HDMI / Wireless Cast:** Connect external display; verify 16:9 Live, Logo, Blackout, and custom background projection.
- [ ] **Wi-Fi & Android Hotspot ChoirSync:** Host starts session -> displays 6-digit pairing code -> Singer enters code -> Host taps Approve -> Singer syncs audio/lyrics -> Host taps Remove -> Singer is immediately disconnected.
- [ ] **LAN Browser Receiver:** Scan QR from TV/laptop browser; verify slides update live and unauthenticated `/api/live.json` returns `401`.
- [ ] **Local APK Share:** Open Share dialog -> scan QR on second phone -> download APK -> verify dialog dismissal stops the server immediately.

---

## 8. Known Limitations

- **LAN Transport Encryption:** Local offline LAN services (`18765`, `18770`, `18780`) use HTTP over the church Wi-Fi/hotspot because self-signed HTTPS certificates are rejected by standard TV browsers and mobile webviews without manual CA installation. Access is controlled via short-lived pairing codes, host approval, and revocable bearer tokens; use a trusted local Wi-Fi or Android hotspot.
- **Background Screen-Lock Audio:** ChoirSync Host currently runs in the active Activity lifecycle rather than a dedicated Android `ForegroundService`; keep the Host screen awake during active rehearsal broadcasts.
- **Google Play Store Distribution:** Direct APK distribution uses `REQUEST_INSTALL_PACKAGES` for self-updating. If publishing to Google Play Store in the future, create a Play flavor without `REQUEST_INSTALL_PACKAGES` and distribute via signed AAB.
- **Online Features:** LRCLIB lyrics lookup and GitHub release checks require internet access and report offline states gracefully when unavailable.
