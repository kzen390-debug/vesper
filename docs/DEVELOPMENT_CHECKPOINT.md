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
