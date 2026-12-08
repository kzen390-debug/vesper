# Vesper

**Word and worship, in sync.**

Vesper is a fast, offline-first Scripture projection, worship service order, and LAN receiver application built on a shared **Rust core** (`rust/vesper-core`) with a native **Kotlin + Jetpack Compose** Android shell (`android/`).

## Highlights
- **Rust Core (`libvesper_core.so`):** Instant offline Scripture search, deterministic lossless slide pagination (70%–160% scaling), strict Preview vs. Audience/Live/Blackout state isolation, atomic SHA-256-verified state persistence, and an embedded LAN Receiver HTTP server (port `18770`).
- **Native Android Projection:** Uses Android `DisplayManager` + `Presentation` for external HDMI/USB-C/wireless displays.
- **Built-In App Updater:** Checks GitHub Releases (`kzen390-debug/vesper`), compares semantic versions in Rust, downloads the signed APK with progress tracking, and installs in-place via `FileProvider`.

## Rights & Attribution
- Built-in KJV and Tagalog (Ang Biblia) Scripture excerpts: Public Domain.
- Hiligaynon excerpts: Biblica® Libre Ang Pulong Sang Dios (CC BY-SA 4.0 © Biblica, Inc.).
- No unreviewed third-party hymn catalogs are redistributed; users manage and import their own legally held song libraries.
