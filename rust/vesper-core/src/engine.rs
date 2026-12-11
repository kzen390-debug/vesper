use crate::bible::{builtin_hymns, builtin_verses, paginate_slide, search_verses, ScriptureVerse};
use crate::choirsync::{default_choir_songs, ChoirSong, ChoirSyncSession, ChoirTrack};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::fs;
use std::path::PathBuf;
use std::time::{SystemTime, UNIX_EPOCH};

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "UPPERCASE")]
pub enum OutputStatus {
    Standby,
    Live,
    Blackout,
    Logo,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SlidePayload {
    pub title: String,
    pub subtitle: String,
    pub raw_body: String,
    pub pages: Vec<String>,
    pub current_page: usize,
    pub source_kind: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LiveSnapshot {
    pub status: OutputStatus,
    pub slide: Option<SlidePayload>,
    pub scale_percent: u32,
    pub theme_id: String,
    #[serde(default = "default_font_family")]
    pub font_family: String,
    #[serde(default = "default_font_weight")]
    pub font_weight: String,
    #[serde(default = "default_text_align")]
    pub text_align: String,
    #[serde(default = "default_line_spacing")]
    pub line_spacing_pct: u32,
    #[serde(default)]
    pub custom_bg_path: String,
    pub updated_at_ms: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ServiceItem {
    pub id: String,
    pub kind: String,
    pub title: String,
    pub subtitle: String,
    pub body: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct HymnItem {
    pub id: String,
    pub title: String,
    pub author: String,
    pub body: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SermonNote {
    pub title: String,
    pub body: String,
    pub updated_at_ms: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PersistedData {
    pub scale_percent: u32,
    #[serde(default = "default_rev")]
    pub manifest_rev: u64,
    #[serde(default = "default_theme_id")]
    pub theme_id: String,
    #[serde(default = "default_font_family")]
    pub font_family: String,
    #[serde(default = "default_font_weight")]
    pub font_weight: String,
    #[serde(default = "default_text_align")]
    pub text_align: String,
    #[serde(default = "default_line_spacing")]
    pub line_spacing_pct: u32,
    #[serde(default)]
    pub custom_bg_path: String,
    pub service_order: Vec<ServiceItem>,
    pub hymns: Vec<HymnItem>,
    pub sermon_note: SermonNote,
    #[serde(default)]
    pub choir_songs: Vec<ChoirSong>,
}

fn default_theme_id() -> String {
    "obsidian".to_string()
}
fn default_font_family() -> String {
    "serif".to_string()
}
fn default_font_weight() -> String {
    "normal".to_string()
}
fn default_text_align() -> String {
    "center".to_string()
}
fn default_line_spacing() -> u32 {
    135
}

fn default_rev() -> u64 {
    1
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct UiStateResponse {
    pub engine_version: String,
    pub manifest_rev: u64,
    pub preview: Option<SlidePayload>,
    pub live: LiveSnapshot,
    pub service_order: Vec<ServiceItem>,
    pub hymns: Vec<HymnItem>,
    pub sermon_note: SermonNote,
    pub choir_songs: Vec<ChoirSong>,
    pub choir_session: ChoirSyncSession,
    pub can_undo_hymn: bool,
    pub state_sha256: String,
    pub lan_running: bool,
    pub lan_port: u16,
    pub lan_token: String,
}

pub struct VesperEngine {
    data_dir: Option<PathBuf>,
    pub manifest_rev: u64,
    verses: Vec<ScriptureVerse>,
    preview: Option<SlidePayload>,
    live: LiveSnapshot,
    service_order: Vec<ServiceItem>,
    hymns: Vec<HymnItem>,
    removed_hymn_undo: Option<(usize, HymnItem)>,
    sermon_note: SermonNote,
    choir_songs: Vec<ChoirSong>,
    pub choir_session: ChoirSyncSession,
    state_sha256: String,
    pub lan_running: bool,
    pub lan_port: u16,
    pub lan_token: String,
}

fn now_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}

fn sha256_hex(bytes: &[u8]) -> String {
    let mut hasher = Sha256::new();
    hasher.update(bytes);
    hasher
        .finalize()
        .iter()
        .map(|b| format!("{:02x}", b))
        .collect()
}

impl VesperEngine {
    pub fn new(data_dir: Option<PathBuf>) -> Self {
        let mut engine = Self {
            data_dir: data_dir.clone(),
            manifest_rev: 1,
            verses: builtin_verses(),
            preview: None,
            live: LiveSnapshot {
                status: OutputStatus::Standby,
                slide: None,
                scale_percent: 100,
                theme_id: "obsidian".to_string(),
                font_family: default_font_family(),
                font_weight: default_font_weight(),
                text_align: default_text_align(),
                line_spacing_pct: default_line_spacing(),
                custom_bg_path: String::new(),
                updated_at_ms: now_ms(),
            },
            service_order: vec![
                ServiceItem {
                    id: "svc-call-to-worship".to_string(),
                    kind: "SCRIPTURE".to_string(),
                    title: "Psalm 95:1-2".to_string(),
                    subtitle: "KJV • Call to Worship".to_string(),
                    body: "O come, let us sing unto the LORD: let us make a joyful noise to the rock of our salvation. Let us come before his presence with thanksgiving, and make a joyful noise unto him with psalms.".to_string(),
                },
                ServiceItem {
                    id: "svc-benediction".to_string(),
                    kind: "SCRIPTURE".to_string(),
                    title: "Philippians 4:6-7".to_string(),
                    subtitle: "KJV • Benediction".to_string(),
                    body: "Be careful for nothing; but in every thing by prayer and supplication with thanksgiving let your requests be made known unto God. And the peace of God, which passeth all understanding, shall keep your hearts and minds through Christ Jesus.".to_string(),
                },
            ],
            hymns: builtin_hymns()
                .into_iter()
                .map(|(id, title, author, body)| HymnItem { id, title, author, body })
                .collect(),
            removed_hymn_undo: None,
            sermon_note: SermonNote {
                title: "Sunday Message Draft".to_string(),
                body: "Private operator notes — never projected to the audience display.".to_string(),
                updated_at_ms: now_ms(),
            },
            choir_songs: default_choir_songs(data_dir.as_deref()),
            choir_session: ChoirSyncSession::default(),
            state_sha256: String::new(),
            lan_running: false,
            lan_port: 18770,
            lan_token: String::new(),
        };
        engine.load_from_disk();
        engine
    }

    fn state_path(&self) -> Option<PathBuf> {
        self.data_dir.as_ref().map(|d| d.join("vesper-state.json"))
    }

    fn hash_path(&self) -> Option<PathBuf> {
        self.data_dir
            .as_ref()
            .map(|d| d.join("vesper-state.sha256"))
    }

    fn load_from_disk(&mut self) {
        let Some(path) = self.state_path() else {
            return;
        };
        if let Ok(bytes) = fs::read(&path) {
            let computed = sha256_hex(&bytes);
            if let Some(hp) = self.hash_path() {
                if let Ok(expected) = fs::read_to_string(&hp) {
                    if !expected.trim().is_empty() && expected.trim() != computed {
                        let backup = path.with_extension("json.corrupt-backup");
                        let _ = fs::write(backup, &bytes);
                        return;
                    }
                }
            }
            if let Ok(data) = serde_json::from_slice::<PersistedData>(&bytes) {
                self.manifest_rev = data.manifest_rev.max(1);
                self.live.scale_percent = data.scale_percent.clamp(70, 160);
                self.live.theme_id = data.theme_id;
                self.live.font_family = data.font_family;
                self.live.font_weight = data.font_weight;
                self.live.text_align = data.text_align;
                self.live.line_spacing_pct = data.line_spacing_pct.clamp(105, 190);
                self.live.custom_bg_path = data.custom_bg_path;
                self.service_order = data.service_order;
                self.hymns = data.hymns;
                let builtin_map: std::collections::HashMap<String, String> = builtin_hymns()
                    .into_iter()
                    .map(|(id, _title, _author, body)| (id, body))
                    .collect();
                for h in &mut self.hymns {
                    let has_bare_num_stanza = h.body.split("\n\n").any(|block| {
                        let t = block.trim();
                        !t.is_empty()
                            && t.len() <= 3
                            && t.chars().all(|c| c.is_ascii_digit() || c == '.')
                    });
                    if (h.id.starts_with("hymn-ohm-") && has_bare_num_stanza)
                        || (h.id == "hymn-ghs-105" && !h.body.contains("\n\n"))
                    {
                        if let Some(fixed_body) = builtin_map.get(&h.id) {
                            h.body = fixed_body.clone();
                        }
                    }
                    h.body = crate::bible::clean_hymn_body(&h.body);
                }
                if self.hymns.len() < 20 {
                    for (id, title, author, body) in builtin_hymns() {
                        if !self
                            .hymns
                            .iter()
                            .any(|h| h.id == id || h.title.eq_ignore_ascii_case(&title))
                        {
                            self.hymns.push(HymnItem {
                                id,
                                title,
                                author,
                                body,
                            });
                        }
                    }
                }
                self.sermon_note = data.sermon_note;
                if !data.choir_songs.is_empty() {
                    self.choir_songs = data.choir_songs;
                    let defaults = default_choir_songs(None);
                    for def_song in &defaults {
                        if let Some(existing) =
                            self.choir_songs.iter_mut().find(|s| s.id == def_song.id)
                        {
                            if existing.lyrics.trim().is_empty()
                                && !def_song.lyrics.trim().is_empty()
                            {
                                existing.lyrics = def_song.lyrics.clone();
                            }
                        }
                    }
                    if let Some(dox) = self.choir_songs.iter_mut().find(|s| s.id == "cs-doxology") {
                        if dox.tracks.is_empty() {
                            dox.tracks =
                                crate::choirsync::ensure_demo_tracks(self.data_dir.as_deref());
                        }
                    }
                }
                self.state_sha256 = computed;
            }
        }
    }

    pub fn save_to_disk(&mut self) {
        let persisted = PersistedData {
            scale_percent: self.live.scale_percent,
            manifest_rev: self.manifest_rev,
            theme_id: self.live.theme_id.clone(),
            font_family: self.live.font_family.clone(),
            font_weight: self.live.font_weight.clone(),
            text_align: self.live.text_align.clone(),
            line_spacing_pct: self.live.line_spacing_pct,
            custom_bg_path: self.live.custom_bg_path.clone(),
            service_order: self.service_order.clone(),
            hymns: self.hymns.clone(),
            sermon_note: self.sermon_note.clone(),
            choir_songs: self.choir_songs.clone(),
        };
        if let Ok(bytes) = serde_json::to_vec_pretty(&persisted) {
            let digest = sha256_hex(&bytes);
            self.state_sha256 = digest.clone();
            if let Some(dir) = &self.data_dir {
                let _ = fs::create_dir_all(dir);
                if let Some(path) = self.state_path() {
                    let tmp = path.with_extension("json.tmp");
                    if fs::write(&tmp, &bytes).is_ok() {
                        let _ = fs::rename(&tmp, &path);
                        if let Some(hp) = self.hash_path() {
                            let htmp = hp.with_extension("sha256.tmp");
                            if fs::write(&htmp, &digest).is_ok() {
                                let _ = fs::rename(&htmp, &hp);
                            }
                        }
                    }
                }
            }
        }
    }

    pub fn search_scripture(&self, query: &str, translation: &str) -> Vec<ScriptureVerse> {
        search_verses(&self.verses, query, translation)
    }

    pub fn set_preview(
        &mut self,
        title: String,
        subtitle: String,
        body: String,
        source_kind: String,
    ) {
        let pages = paginate_slide(
            &title,
            &subtitle,
            &body,
            &source_kind,
            self.live.scale_percent,
        );
        self.preview = Some(SlidePayload {
            title,
            subtitle,
            raw_body: body,
            pages,
            current_page: 0,
            source_kind,
        });
    }

    pub fn publish_preview(&mut self) {
        if let Some(slide) = self.preview.clone() {
            self.live.slide = Some(slide);
            self.live.status = OutputStatus::Live;
            self.live.updated_at_ms = now_ms();
        }
    }

    pub fn publish_direct(
        &mut self,
        title: String,
        subtitle: String,
        body: String,
        source_kind: String,
    ) {
        let pages = paginate_slide(
            &title,
            &subtitle,
            &body,
            &source_kind,
            self.live.scale_percent,
        );
        let slide = SlidePayload {
            title,
            subtitle,
            raw_body: body,
            pages,
            current_page: 0,
            source_kind,
        };
        self.preview = Some(slide.clone());
        self.live.slide = Some(slide);
        self.live.status = OutputStatus::Live;
        self.live.updated_at_ms = now_ms();
    }

    pub fn custom_bg_path(&self) -> String {
        self.live.custom_bg_path.clone()
    }

    pub fn set_custom_bg_path(&mut self, path: String) {
        self.live.custom_bg_path = path.trim().to_string();
        self.live.updated_at_ms = now_ms();
        self.save_to_disk();
    }

    pub fn set_presentation_style(
        &mut self,
        font_family: String,
        font_weight: String,
        text_align: String,
        line_spacing_pct: u32,
    ) {
        self.live.font_family = font_family;
        self.live.font_weight = font_weight;
        self.live.text_align = text_align;
        self.live.line_spacing_pct = line_spacing_pct.clamp(105, 190);
        self.live.updated_at_ms = now_ms();
        self.save_to_disk();
    }

    pub fn set_choir_song_lyrics(&mut self, song_id: &str, lyrics: String) {
        if let Some(song) = self.choir_songs.iter_mut().find(|s| s.id == song_id) {
            song.lyrics = lyrics;
            self.manifest_rev += 1;
            self.choir_session.manifest_rev = self.manifest_rev;
            self.save_to_disk();
        }
    }

    pub fn set_theme(&mut self, theme_id: String) {
        self.live.theme_id = theme_id;
        self.live.updated_at_ms = now_ms();
        self.save_to_disk();
    }

    pub fn set_scale_percent(&mut self, scale: u32) {
        let clamped = scale.clamp(70, 160);
        self.live.scale_percent = clamped;
        if let Some(ref mut p) = self.preview {
            p.pages = paginate_slide(&p.title, &p.subtitle, &p.raw_body, &p.source_kind, clamped);
            if p.current_page >= p.pages.len() {
                p.current_page = p.pages.len().saturating_sub(1);
            }
        }
        if let Some(ref mut l) = self.live.slide {
            l.pages = paginate_slide(&l.title, &l.subtitle, &l.raw_body, &l.source_kind, clamped);
            if l.current_page >= l.pages.len() {
                l.current_page = l.pages.len().saturating_sub(1);
            }
        }
        self.live.updated_at_ms = now_ms();
        self.save_to_disk();
    }

    pub fn step_live_page(&mut self, delta: i32) {
        if let Some(ref mut slide) = self.live.slide {
            if slide.pages.is_empty() {
                return;
            }
            let next = (slide.current_page as i32 + delta).clamp(0, (slide.pages.len() - 1) as i32)
                as usize;
            slide.current_page = next;
            self.live.updated_at_ms = now_ms();
        }
    }

    pub fn set_output_mode(&mut self, mode: &str) {
        self.live.status = match mode.to_uppercase().as_str() {
            "BLACKOUT" => OutputStatus::Blackout,
            "LOGO" => OutputStatus::Logo,
            "LIVE" => {
                if self.live.slide.is_some() {
                    OutputStatus::Live
                } else if let Some(pv) = self.preview.clone() {
                    self.live.slide = Some(pv);
                    OutputStatus::Live
                } else {
                    OutputStatus::Standby
                }
            }
            _ => OutputStatus::Standby,
        };
        self.live.updated_at_ms = now_ms();
    }

    pub fn toggle_blackout(&mut self) {
        if self.live.status == OutputStatus::Blackout {
            self.set_output_mode("LIVE");
        } else {
            self.set_output_mode("BLACKOUT");
        }
    }

    pub fn clear_live(&mut self) {
        self.live.status = OutputStatus::Standby;
        self.live.slide = None;
        self.live.updated_at_ms = now_ms();
    }

    pub fn add_service_item(
        &mut self,
        kind: String,
        title: String,
        subtitle: String,
        body: String,
    ) {
        self.service_order.push(ServiceItem {
            id: format!("svc-{}", now_ms()),
            kind,
            title,
            subtitle,
            body,
        });
        self.save_to_disk();
    }

    pub fn remove_service_item(&mut self, id: &str) {
        self.service_order.retain(|item| item.id != id);
        self.save_to_disk();
    }

    pub fn move_service_item(&mut self, id: &str, direction: i32) {
        if let Some(idx) = self.service_order.iter().position(|i| i.id == id) {
            let target = (idx as i32 + direction)
                .clamp(0, self.service_order.len().saturating_sub(1) as i32)
                as usize;
            if target != idx {
                let item = self.service_order.remove(idx);
                self.service_order.insert(target, item);
                self.save_to_disk();
            }
        }
    }

    pub fn upsert_hymn(&mut self, id: String, title: String, author: String, body: String) {
        let clean_id = if id.trim().is_empty() {
            format!("hymn-{}", now_ms())
        } else {
            id
        };
        if let Some(existing) = self.hymns.iter_mut().find(|h| h.id == clean_id) {
            existing.title = title;
            existing.author = author;
            existing.body = body;
        } else {
            self.hymns.push(HymnItem {
                id: clean_id,
                title,
                author,
                body,
            });
        }
        self.save_to_disk();
    }

    pub fn remove_hymn(&mut self, id: &str) {
        if let Some(idx) = self.hymns.iter().position(|h| h.id == id) {
            let removed = self.hymns.remove(idx);
            self.removed_hymn_undo = Some((idx, removed));
            self.save_to_disk();
        }
    }

    pub fn undo_remove_hymn(&mut self) {
        if let Some((idx, item)) = self.removed_hymn_undo.take() {
            let insert_at = idx.min(self.hymns.len());
            self.hymns.insert(insert_at, item);
            self.save_to_disk();
        }
    }

    pub fn save_sermon_note(&mut self, title: String, body: String) {
        self.sermon_note = SermonNote {
            title,
            body,
            updated_at_ms: now_ms(),
        };
        self.save_to_disk();
    }

    // ChoirSync Song & Vocal Part Management
    pub fn data_dir_path(&self) -> Option<PathBuf> {
        self.data_dir.clone()
    }

    pub fn bump_manifest_rev(&mut self) -> u64 {
        self.manifest_rev += 1;
        self.manifest_rev
    }

    pub fn upsert_choir_song(
        &mut self,
        id: String,
        title: String,
        key_signature: String,
        bpm: u32,
        youtube_ref_url: String,
    ) -> String {
        let clean_id = if id.trim().is_empty() {
            format!("cs-{}", now_ms())
        } else {
            id
        };
        if let Some(existing) = self.choir_songs.iter_mut().find(|s| s.id == clean_id) {
            existing.title = title;
            existing.key_signature = key_signature;
            existing.bpm = bpm;
            existing.youtube_ref_url = youtube_ref_url;
        } else {
            self.choir_songs.push(ChoirSong {
                id: clean_id.clone(),
                title,
                key_signature,
                bpm,
                youtube_ref_url,
                tracks: Vec::new(),
                lyrics: String::new(),
            });
        }
        self.bump_manifest_rev();
        self.save_to_disk();
        clean_id
    }

    pub fn add_choir_track_full(
        &mut self,
        song_id: &str,
        role: String,
        label: String,
        local_path: String,
        source_url: String,
        sha256: String,
        duration_ms: u64,
        source_label: String,
    ) {
        let computed_sha = if sha256.is_empty() {
            crate::choirsync::sha256_file_hex(std::path::Path::new(&local_path))
        } else {
            sha256
        };
        if let Some(song) = self.choir_songs.iter_mut().find(|s| s.id == song_id) {
            // Replace any previous track for the same vocal role so re-importing a part
            // immediately updates playback & sync instead of leaving a shadowed duplicate.
            song.tracks.retain(|t| !t.role.eq_ignore_ascii_case(&role));
            song.tracks.push(ChoirTrack {
                id: format!("trk-{}", now_ms()),
                role,
                label,
                local_path,
                source_url,
                sha256: computed_sha,
                duration_ms,
                source_label,
            });
            self.bump_manifest_rev();
            self.save_to_disk();
        }
    }

    pub fn add_choir_track(
        &mut self,
        song_id: &str,
        role: String,
        label: String,
        local_path: String,
        source_url: String,
    ) {
        self.add_choir_track_full(
            song_id,
            role,
            label,
            local_path,
            source_url,
            String::new(),
            0,
            "Local File".to_string(),
        );
    }

    pub fn remove_choir_track(&mut self, song_id: &str, track_id: &str) {
        if let Some(song) = self.choir_songs.iter_mut().find(|s| s.id == song_id) {
            song.tracks.retain(|t| t.id != track_id);
            self.bump_manifest_rev();
            self.save_to_disk();
        }
    }

    pub fn remove_choir_song(&mut self, song_id: &str) {
        self.choir_songs.retain(|s| s.id != song_id);
        if self.choir_session.active_song_id == song_id {
            self.choir_session.is_playing = false;
            self.choir_session.start_at_host_ms = 0;
            self.choir_session.start_position_ms = 0;
            if let Some(first) = self.choir_songs.first() {
                self.choir_session.active_song_id = first.id.clone();
                self.choir_session.active_song_title = first.title.clone();
            } else {
                self.choir_session.active_song_id.clear();
                self.choir_session.active_song_title.clear();
            }
        }
        self.bump_manifest_rev();
        self.save_to_disk();
    }

    pub fn choir_songs_clone(&self) -> Vec<ChoirSong> {
        self.choir_songs.clone()
    }

    pub fn live_snapshot(&self) -> LiveSnapshot {
        self.live.clone()
    }

    pub fn ui_state(&self) -> UiStateResponse {
        UiStateResponse {
            engine_version: env!("CARGO_PKG_VERSION").to_string(),
            manifest_rev: self.manifest_rev,
            preview: self.preview.clone(),
            live: self.live.clone(),
            service_order: self.service_order.clone(),
            hymns: self.hymns.clone(),
            sermon_note: self.sermon_note.clone(),
            choir_songs: self.choir_songs.clone(),
            choir_session: self.choir_session.clone(),
            can_undo_hymn: self.removed_hymn_undo.is_some(),
            state_sha256: self.state_sha256.clone(),
            lan_running: self.lan_running,
            lan_port: self.lan_port,
            lan_token: self.lan_token.clone(),
        }
    }
}
