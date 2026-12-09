# Vesper

**Word and worship, in sync.**

Vesper is a fast, offline-first Scripture projection, worship service order, LAN receiver, and multi-part choir rehearsal (**ChoirSync**) application built on a shared **Rust core** (`rust/vesper-core`) with a native **Kotlin + Jetpack Compose** Android shell (`android/`).

## Highlights
- **Rust Core (`libvesper_core.so`):** Instant offline Scripture search (KJV, Tagalog Ang Biblia, Hiligaynon Biblica® CC BY-SA 4.0) + 413+ classic hymns, deterministic lossless slide pagination (70%–160% scaling), strict Preview vs. Live/Logo/Blackout state isolation, and atomic SHA-256-verified state persistence.
- **Worship Present & LAN Receiver:** Native Android `DisplayManager` + `Presentation` for HDMI/USB-C/wireless external displays, plus a token-protected read-only LAN Browser Receiver (TCP `18770`).
- **ChoirSync Studio:** Multi-part vocal rehearsal over local Wi-Fi or Android hotspot with UDP discovery (`18764`), 6-digit Host pairing code + Host approval, bearer-token-authenticated session & track delivery (`18765`), automatic NTP clock sync, and drift correction.
- **Verified In-App Updater & Offline APK Share:** Checks GitHub Releases (`kzen390-debug/vesper`) over HTTPS, enforces trusted GitHub redirect hosts and SHA-256 checksum verification (`SHA256SUMS.txt`) before invoking Android's `FileProvider` installer, and supports temporary token-protected offline LAN APK sharing (`18780`).

## Operations & Security Documentation
- See [`docs/PRODUCTION_READINESS.md`](docs/PRODUCTION_READINESS.md) for architecture, signing identity, CI/CD release procedures, LAN security model, permissions audit, backup rules, and manual device testing checklists.
- See [`docs/DEVELOPMENT_CHECKPOINT.md`](docs/DEVELOPMENT_CHECKPOINT.md) for verified milestone history and test results.

## Rights & Attribution
- Built-in KJV and Tagalog (Ang Biblia) Scripture resources: Public Domain.
- Hiligaynon Scripture resources: Biblica® Libre Ang Pulong Sang Dios (CC BY-SA 4.0 © Biblica, Inc.).
- Users manage and import their own legally held song and rehearsal audio libraries.
