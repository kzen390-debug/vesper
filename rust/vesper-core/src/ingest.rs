use async_trait::async_trait;
use reqwest::header::{ACCEPT, CONTENT_TYPE, RANGE, USER_AGENT};
use rusty_ytdl::{Video, VideoOptions, VideoQuality, VideoSearchOptions};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::collections::HashMap;
use std::fmt;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};
use tokio::fs::{self, OpenOptions};
use tokio::io::AsyncWriteExt;
use tokio::sync::mpsc;

pub const VESPER_USER_AGENT: &str = "Vesper/2.2 (ChoirSync Audio Ingest; +https://github.com/kzen390-debug/vesper)";
const CACHE_TTL_SECS: u64 = 30 * 60;
const MAX_AUDIO_BITRATE_BPS: u64 = 160_000;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum IngestSource {
    YouTube(String),
    DirectUrl(String),
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Resolved {
    pub audio_url: String,
    pub mime: String,
    pub title: String,
    pub duration_ms: u64,
    pub size: Option<u64>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum IngestError {
    BadUrl(String),
    Unavailable(String),
    AgeRestricted(String),
    Live(String),
    NoAudioStream(String),
    ExtractorOutdated(String),
    Network(String),
    Cancelled,
    Io(String),
    Decode(String),
}

impl fmt::Display for IngestError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            IngestError::BadUrl(m) => write!(f, "Invalid URL: {}", m),
            IngestError::Unavailable(m) => write!(f, "Audio unavailable: {}", m),
            IngestError::AgeRestricted(m) => write!(f, "Age-restricted content cannot be imported: {}", m),
            IngestError::Live(m) => write!(f, "Live streams cannot be imported as rehearsal tracks: {}", m),
            IngestError::NoAudioStream(m) => write!(f, "No compatible audio stream found: {}", m),
            IngestError::ExtractorOutdated(m) => write!(f, "YouTube extractor needs update or fallback: {}", m),
            IngestError::Network(m) => write!(f, "Network error: {}", m),
            IngestError::Cancelled => write!(f, "Import cancelled"),
            IngestError::Io(m) => write!(f, "Storage error: {}", m),
            IngestError::Decode(m) => write!(f, "Audio decode/probe error: {}", m),
        }
    }
}

impl std::error::Error for IngestError {}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct IngestProgress {
    pub stage: String, // "Resolving" | "Downloading" | "Verifying"
    pub bytes_done: u64,
    pub bytes_total: Option<u64>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TrackIngestResult {
    pub track_id: String,
    pub sha256: String,
    pub local_path: String,
    pub title: String,
    pub duration_ms: u64,
    pub source_label: String,
    pub reused_cached: bool,
}

#[async_trait]
pub trait Resolver: Send + Sync {
    async fn resolve(&self, url: &str) -> Result<Resolved, IngestError>;
}

/// Normalizes youtu.be/<id>, /watch?v=<id>, /shorts/<id>, and bare 11-char IDs.
pub fn normalize_youtube_id(raw: &str) -> Result<String, IngestError> {
    let s = raw.trim();
    if s.is_empty() {
        return Err(IngestError::BadUrl("URL is empty".into()));
    }
    if is_valid_yt_id(s) {
        return Ok(s.to_string());
    }
    let parsed = reqwest::Url::parse(s)
        .map_err(|_| IngestError::BadUrl(format!("Unrecognized YouTube URL: {}", s)))?;
    let host = parsed.host_str().unwrap_or("").to_lowercase();

    if host == "youtu.be" || host.ends_with(".youtu.be") {
        let seg = parsed.path_segments().and_then(|mut p| p.next()).unwrap_or("");
        if is_valid_yt_id(seg) {
            return Ok(seg.to_string());
        }
        return Err(IngestError::BadUrl("Missing video ID in youtu.be link".into()));
    }

    if host.contains("youtube.com") || host.contains("youtube-nocookie.com") {
        for (k, v) in parsed.query_pairs() {
            if k == "v" && is_valid_yt_id(&v) {
                return Ok(v.to_string());
            }
        }
        let segs: Vec<&str> = parsed.path_segments().map(|p| p.collect()).unwrap_or_default();
        if segs.len() >= 2 && (segs[0] == "shorts" || segs[0] == "embed" || segs[0] == "live") && is_valid_yt_id(segs[1]) {
            return Ok(segs[1].to_string());
        }
        return Err(IngestError::BadUrl("Could not find a valid YouTube video ID".into()));
    }

    Err(IngestError::BadUrl(format!("Not a YouTube host: {}", host)))
}

fn is_valid_yt_id(id: &str) -> bool {
    id.len() == 11 && id.chars().all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_')
}

fn build_http_client(timeout_secs: u64) -> Result<reqwest::Client, IngestError> {
    reqwest::Client::builder()
        .use_rustls_tls()
        .tls_built_in_webpki_certs(true)
        .timeout(Duration::from_secs(timeout_secs))
        .user_agent(VESPER_USER_AGENT)
        .build()
        .map_err(|e| IngestError::Network(format!("{:?}", e)))
}

fn has_valid_http_url(u: &str) -> bool {
    let t = u.trim();
    t.starts_with("https://") || t.starts_with("http://")
}

pub struct RustyYtdlResolver;

#[async_trait]
impl Resolver for RustyYtdlResolver {
    async fn resolve(&self, url: &str) -> Result<Resolved, IngestError> {
        let video_id = normalize_youtube_id(url)?;
        let opts = VideoOptions {
            quality: VideoQuality::HighestAudio,
            filter: VideoSearchOptions::Audio,
            ..Default::default()
        };
        let video = Video::new_with_options(&video_id, opts)
            .map_err(|e| IngestError::BadUrl(format!("rusty_ytdl init failed: {}", e)))?;

        let info = video.get_info().await.map_err(|e| {
            let msg = e.to_string();
            let lower = msg.to_lowercase();
            if lower.contains("live") {
                IngestError::Live(msg)
            } else if lower.contains("age") || lower.contains("sign in") {
                IngestError::AgeRestricted(msg)
            } else if lower.contains("unavailable") || lower.contains("private") || lower.contains("removed") {
                IngestError::Unavailable(msg)
            } else if lower.contains("cipher") || lower.contains("signature") || lower.contains("player") {
                IngestError::ExtractorOutdated(msg)
            } else if lower.contains("builder") {
                IngestError::Network(format!("{} ({:?})", msg, e))
            } else {
                IngestError::Network(msg)
            }
        })?;

        if info.video_details.is_live_content {
            return Err(IngestError::Live("Cannot import active YouTube livestreams".into()));
        }

        // Only accept formats with a direct http(s) stream URL (skip empty/undeciphered entries).
        let valid_formats: Vec<_> = info
            .formats
            .iter()
            .filter(|f| f.has_audio && has_valid_http_url(&f.url))
            .collect();
        if valid_formats.is_empty() {
            return Err(IngestError::ExtractorOutdated(
                "rusty_ytdl returned no direct audio stream URL".into(),
            ));
        }

        // Prefer audio-only formats <= 160 kbps (m4a preferred for Android MediaPlayer); fall back to any audio-only, then muxed.
        let mut audio_only_under_160: Vec<_> = valid_formats
            .iter()
            .copied()
            .filter(|f| !f.has_video && f.bitrate <= MAX_AUDIO_BITRATE_BPS)
            .collect();
        audio_only_under_160.sort_by_key(|f| {
            let is_mp4 = f.mime_type.mime.to_string().to_lowercase().contains("mp4");
            (is_mp4, f.bitrate)
        });

        let chosen = audio_only_under_160
            .into_iter()
            .last()
            .or_else(|| valid_formats.iter().copied().filter(|f| !f.has_video).max_by_key(|f| f.bitrate))
            .or_else(|| valid_formats.iter().copied().min_by_key(|f| f.bitrate))
            .ok_or_else(|| IngestError::NoAudioStream("No audio formats returned".into()))?;

        let duration_ms = info
            .video_details
            .length_seconds
            .parse::<u64>()
            .map(|s| s * 1000)
            .unwrap_or(0);
        let size = chosen.content_length.as_deref().and_then(|s| s.parse::<u64>().ok());

        Ok(Resolved {
            audio_url: chosen.url.clone(),
            mime: chosen.mime_type.mime.to_string(),
            title: info.video_details.title.clone(),
            duration_ms,
            size,
        })
    }
}

pub struct InnertubeResolver {
    endpoint: String,
}

impl InnertubeResolver {
    pub fn new() -> Self {
        Self {
            endpoint: "https://www.youtube.com/youtubei/v1/player?prettyPrint=false".to_string(),
        }
    }

    pub fn with_endpoint(endpoint: String) -> Self {
        Self { endpoint }
    }

    async fn resolve_with_profile(
        &self,
        client: &reqwest::Client,
        video_id: &str,
        client_id: &str,
        client_version: &str,
        ua: &str,
        client_ctx: serde_json::Value,
    ) -> Result<Resolved, IngestError> {
        let body = serde_json::json!({
            "videoId": video_id,
            "context": { "client": client_ctx },
            "contentCheckOk": true,
            "racyCheckOk": true
        });
        let resp = client
            .post(&self.endpoint)
            .header(CONTENT_TYPE, "application/json")
            .header(USER_AGENT, ua)
            .header("X-YouTube-Client-Name", client_id)
            .header("X-YouTube-Client-Version", client_version)
            .header("Origin", "https://www.youtube.com")
            .json(&body)
            .send()
            .await
            .map_err(|e| IngestError::Network(format!("Innertube request failed: {}", e)))?;

        if !resp.status().is_success() {
            return Err(IngestError::ExtractorOutdated(format!(
                "Innertube HTTP {}",
                resp.status()
            )));
        }

        let json: serde_json::Value = resp
            .json()
            .await
            .map_err(|e| IngestError::Decode(format!("Invalid Innertube JSON: {}", e)))?;

        let status = json
            .pointer("/playabilityStatus/status")
            .and_then(|v| v.as_str())
            .unwrap_or("");
        let reason = json
            .pointer("/playabilityStatus/reason")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .to_string();

        if status != "OK" {
            let lower = reason.to_lowercase();
            return Err(if status == "LIVE_STREAM_OFFLINE" || lower.contains("live") {
                IngestError::Live(if reason.is_empty() { "Live stream".into() } else { reason })
            } else if lower.contains("age") {
                IngestError::AgeRestricted(reason)
            } else if status == "LOGIN_REQUIRED" {
                IngestError::ExtractorOutdated(if reason.is_empty() {
                    "YouTube requested sign-in".into()
                } else {
                    reason
                })
            } else {
                IngestError::Unavailable(if reason.is_empty() {
                    format!("Playability status: {}", status)
                } else {
                    reason
                })
            });
        }

        if json
            .pointer("/videoDetails/isLiveContent")
            .and_then(|v| v.as_bool())
            .unwrap_or(false)
            && json
                .pointer("/videoDetails/lengthSeconds")
                .and_then(|v| v.as_str())
                .and_then(|s| s.parse::<u64>().ok())
                .unwrap_or(0)
                == 0
        {
            return Err(IngestError::Live("Cannot import active YouTube livestreams".into()));
        }

        let title = json
            .pointer("/videoDetails/title")
            .and_then(|v| v.as_str())
            .unwrap_or("YouTube Audio")
            .to_string();
        let duration_ms = json
            .pointer("/videoDetails/lengthSeconds")
            .and_then(|v| v.as_str())
            .and_then(|s| s.parse::<u64>().ok())
            .map(|s| s * 1000)
            .unwrap_or(0);

        let adaptive = json
            .pointer("/streamingData/adaptiveFormats")
            .and_then(|v| v.as_array())
            .cloned()
            .unwrap_or_default();
        let muxed = json
            .pointer("/streamingData/formats")
            .and_then(|v| v.as_array())
            .cloned()
            .unwrap_or_default();

        let extract_fmt = |v: &serde_json::Value| -> Option<(String, String, u64, Option<u64>, bool)> {
            let url = v.get("url").and_then(|u| u.as_str())?.trim().to_string();
            if !has_valid_http_url(&url) {
                return None;
            }
            let mime = v.get("mimeType").and_then(|m| m.as_str()).unwrap_or("").to_string();
            let bitrate = v.get("bitrate").and_then(|b| b.as_u64()).unwrap_or(0);
            let size = v
                .get("contentLength")
                .and_then(|c| c.as_str())
                .and_then(|s| s.parse::<u64>().ok());
            let is_audio_only = mime.to_lowercase().starts_with("audio/");
            Some((url, mime, bitrate, size, is_audio_only))
        };

        let audio_formats: Vec<_> = adaptive
            .iter()
            .filter_map(extract_fmt)
            .filter(|(_, _, _, _, is_audio)| *is_audio)
            .collect();

        let mut under_160: Vec<_> = audio_formats
            .iter()
            .cloned()
            .filter(|(_, _, br, _, _)| *br <= MAX_AUDIO_BITRATE_BPS)
            .collect();
        under_160.sort_by_key(|(_, mime, br, _, _)| (mime.to_lowercase().contains("audio/mp4"), *br));

        let chosen = under_160
            .into_iter()
            .last()
            .or_else(|| audio_formats.into_iter().max_by_key(|(_, _, br, _, _)| *br))
            .or_else(|| muxed.iter().filter_map(extract_fmt).min_by_key(|(_, _, br, _, _)| *br))
            .ok_or_else(|| {
                IngestError::ExtractorOutdated("Innertube returned no direct audio stream URL".into())
            })?;

        Ok(Resolved {
            audio_url: chosen.0,
            mime: chosen.1,
            title,
            duration_ms,
            size: chosen.3,
        })
    }
}

#[async_trait]
impl Resolver for InnertubeResolver {
    async fn resolve(&self, url: &str) -> Result<Resolved, IngestError> {
        let video_id = normalize_youtube_id(url)?;
        let client = build_http_client(20)?;

        let ios_ctx = serde_json::json!({
            "clientName": "IOS",
            "clientVersion": "20.10.4",
            "deviceMake": "Apple",
            "deviceModel": "iPhone16,2",
            "osName": "iPhone",
            "osVersion": "18.3.2.22D82",
            "hl": "en",
            "gl": "US"
        });
        match self
            .resolve_with_profile(
                &client,
                &video_id,
                "5",
                "20.10.4",
                "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
                ios_ctx,
            )
            .await
        {
            Ok(r) => return Ok(r),
            Err(IngestError::Live(m)) => return Err(IngestError::Live(m)),
            Err(IngestError::AgeRestricted(m)) => return Err(IngestError::AgeRestricted(m)),
            Err(first_err) => {
                let vr_ctx = serde_json::json!({
                    "clientName": "ANDROID_VR",
                    "clientVersion": "1.65.10",
                    "deviceMake": "Oculus",
                    "deviceModel": "Quest 3",
                    "osName": "Android",
                    "osVersion": "12L",
                    "androidSdkVersion": 32,
                    "hl": "en",
                    "gl": "US"
                });
                self.resolve_with_profile(
                    &client,
                    &video_id,
                    "28",
                    "1.65.10",
                    "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                    vr_ctx,
                )
                .await
                .map_err(|_| first_err)
            }
        }
    }
}

pub struct CobaltResolver {
    pub instance_url: String,
    client: reqwest::Client,
}

impl CobaltResolver {
    pub fn new(instance_url: String) -> Self {
        let client = build_http_client(20).unwrap_or_else(|_| reqwest::Client::new());
        Self { instance_url, client }
    }
}

#[derive(Deserialize)]
struct CobaltResp {
    _status: Option<String>,
    url: Option<String>,
    filename: Option<String>,
    error: Option<CobaltErr>,
}

#[derive(Deserialize)]
struct CobaltErr {
    code: Option<String>,
}

#[async_trait]
impl Resolver for CobaltResolver {
    async fn resolve(&self, url: &str) -> Result<Resolved, IngestError> {
        let video_id = normalize_youtube_id(url)?;
        let canonical = format!("https://www.youtube.com/watch?v={}", video_id);
        let endpoint = self.instance_url.trim();
        if endpoint.is_empty() {
            return Err(IngestError::ExtractorOutdated("No Cobalt fallback instance configured".into()));
        }

        let resp = self
            .client
            .post(endpoint)
            .header(ACCEPT, "application/json")
            .header(CONTENT_TYPE, "application/json")
            .json(&serde_json::json!({
                "url": canonical,
                "downloadMode": "audio",
                "audioBitrate": "128"
            }))
            .send()
            .await
            .map_err(|e| IngestError::Network(format!("Cobalt request failed: {}", e)))?;

        if !resp.status().is_success() {
            return Err(IngestError::ExtractorOutdated(format!("Cobalt HTTP {}", resp.status())));
        }

        let parsed: CobaltResp = resp
            .json()
            .await
            .map_err(|e| IngestError::Decode(format!("Invalid Cobalt JSON: {}", e)))?;

        if let Some(err) = parsed.error {
            let code = err.code.unwrap_or_else(|| "unknown".into());
            return Err(if code.contains("live") {
                IngestError::Live(code)
            } else if code.contains("age") {
                IngestError::AgeRestricted(code)
            } else {
                IngestError::Unavailable(code)
            });
        }

        let audio_url = parsed
            .url
            .filter(|u| !u.trim().is_empty())
            .ok_or_else(|| IngestError::NoAudioStream("Cobalt response missing stream URL".into()))?;

        Ok(Resolved {
            audio_url,
            mime: "audio/mpeg".into(),
            title: parsed.filename.unwrap_or_else(|| format!("YouTube {}", video_id)),
            duration_ms: 0,
            size: None,
        })
    }
}

pub struct CachedYouTubeResolver {
    resolvers: Vec<Box<dyn Resolver>>,
    cache: Mutex<HashMap<String, (Instant, Resolved)>>,
}

impl CachedYouTubeResolver {
    pub fn new(primary: Box<dyn Resolver>, fallback: Box<dyn Resolver>) -> Self {
        Self {
            resolvers: vec![primary, fallback],
            cache: Mutex::new(HashMap::new()),
        }
    }

    pub fn with_cobalt_instance(cobalt_url: String) -> Self {
        Self {
            resolvers: vec![
                Box::new(RustyYtdlResolver),
                Box::new(InnertubeResolver::new()),
                Box::new(CobaltResolver::new(cobalt_url)),
            ],
            cache: Mutex::new(HashMap::new()),
        }
    }

    pub async fn resolve_cached(&self, url: &str) -> Result<Resolved, IngestError> {
        let vid = normalize_youtube_id(url)?;
        if let Ok(guard) = self.cache.lock() {
            if let Some((ts, res)) = guard.get(&vid) {
                if ts.elapsed() < Duration::from_secs(CACHE_TTL_SECS) {
                    return Ok(res.clone());
                }
            }
        }
        let mut first_err: Option<IngestError> = None;
        let mut resolved_opt: Option<Resolved> = None;
        for resolver in &self.resolvers {
            match resolver.resolve(&vid).await {
                Ok(r) if has_valid_http_url(&r.audio_url) => {
                    resolved_opt = Some(r);
                    break;
                }
                Ok(_) => {
                    if first_err.is_none() {
                        first_err = Some(IngestError::ExtractorOutdated(
                            "Resolver returned an empty stream URL".into(),
                        ));
                    }
                }
                Err(e) => {
                    if first_err.is_none() {
                        first_err = Some(e);
                    }
                }
            }
        }
        let resolved = match resolved_opt {
            Some(r) => r,
            None => {
                return Err(first_err.unwrap_or_else(|| {
                    IngestError::ExtractorOutdated("No YouTube resolver succeeded".into())
                }))
            }
        };
        if let Ok(mut guard) = self.cache.lock() {
            guard.insert(vid, (Instant::now(), resolved.clone()));
        }
        Ok(resolved)
    }
}

fn ext_for_mime(mime: &str, url: &str) -> &'static str {
    let m = mime.to_lowercase();
    if m.contains("mp4") || m.contains("m4a") || url.contains(".m4a") {
        "m4a"
    } else if m.contains("webm") || url.contains(".webm") {
        "webm"
    } else if m.contains("ogg") || m.contains("opus") {
        "ogg"
    } else if m.contains("wav") || url.contains(".wav") {
        "wav"
    } else {
        "mp3"
    }
}

fn validate_audio_bytes(prefix: &[u8]) -> Result<(), IngestError> {
    if prefix.len() < 12 {
        return Err(IngestError::Decode("Downloaded file is too small to be valid audio".into()));
    }
    let head = String::from_utf8_lossy(&prefix[..prefix.len().min(64)]).to_lowercase();
    if head.contains("<html") || head.contains("<!doctype") {
        return Err(IngestError::Decode("Received HTML page instead of audio stream".into()));
    }
    Ok(())
}

/// Canonicalizes/probes the downloaded file in cache.
fn probe_and_normalize_audio(path: &Path) -> Result<(), IngestError> {
    let mut f = std::fs::File::open(path).map_err(|e| IngestError::Io(e.to_string()))?;
    let mut buf = [0u8; 64];
    let n = std::io::Read::read(&mut f, &mut buf).map_err(|e| IngestError::Io(e.to_string()))?;
    validate_audio_bytes(&buf[..n])
}

async fn check_cancel(cancel: &AtomicBool, part_path: &Path) -> Result<(), IngestError> {
    if cancel.load(Ordering::SeqCst) {
        let _ = fs::remove_file(part_path).await;
        return Err(IngestError::Cancelled);
    }
    Ok(())
}

fn unique_part_name() -> String {
    let nanos = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_nanos())
        .unwrap_or(0);
    format!("{:x}.part", nanos)
}

pub async fn ingest(
    source: IngestSource,
    _song_id: &str,
    _role: &str,
    progress_tx: Option<mpsc::Sender<IngestProgress>>,
    cancel: Arc<AtomicBool>,
    cache_dir: &Path,
    yt_resolver: &CachedYouTubeResolver,
) -> Result<TrackIngestResult, IngestError> {
    let incoming_dir = cache_dir.join("incoming");
    let tracks_dir = cache_dir.join("tracks");
    fs::create_dir_all(&incoming_dir).await.map_err(|e| IngestError::Io(e.to_string()))?;
    fs::create_dir_all(&tracks_dir).await.map_err(|e| IngestError::Io(e.to_string()))?;

    if let Some(ref tx) = progress_tx {
        let _ = tx.try_send(IngestProgress {
            stage: "Resolving".into(),
            bytes_done: 0,
            bytes_total: None,
        });
    }

    let (resolved, source_label) = match &source {
        IngestSource::YouTube(raw_url) => {
            let vid = normalize_youtube_id(raw_url)?;
            let r = yt_resolver.resolve_cached(&vid).await?;
            let label = format!("YouTube ({})", vid);
            (r, label)
        }
        IngestSource::DirectUrl(raw_url) => {
            let parsed = reqwest::Url::parse(raw_url.trim())
                .map_err(|_| IngestError::BadUrl("Invalid direct audio URL".into()))?;
            let title = parsed
                .path_segments()
                .and_then(|s| s.last())
                .filter(|s| !s.is_empty())
                .unwrap_or("Direct Audio")
                .to_string();
            let r = Resolved {
                audio_url: raw_url.trim().to_string(),
                mime: "audio/mpeg".into(),
                title,
                duration_ms: 0,
                size: None,
            };
            (r, "Direct URL".to_string())
        }
    };

    let part_path: PathBuf = incoming_dir.join(unique_part_name());
    check_cancel(&cancel, &part_path).await?;

    let client = build_http_client(60)?;

    if !has_valid_http_url(&resolved.audio_url) {
        let _ = fs::remove_file(&part_path).await;
        return Err(IngestError::ExtractorOutdated(
            "Resolved audio URL was empty or malformed".into(),
        ));
    }

    let existing_len = fs::metadata(&part_path).await.map(|m| m.len()).unwrap_or(0);
    let mut req = client
        .get(resolved.audio_url.trim())
        .header(USER_AGENT, VESPER_USER_AGENT);
    if existing_len > 0 {
        req = req.header(RANGE, format!("bytes={}-", existing_len));
    }

    let mut resp = match req.send().await {
        Ok(r) => r,
        Err(e) => {
            let _ = fs::remove_file(&part_path).await;
            let detail = if e.is_builder() {
                format!("{:?}", e)
            } else {
                e.to_string()
            };
            return Err(IngestError::Network(detail));
        }
    };

    if !resp.status().is_success() {
        let code = resp.status();
        let _ = fs::remove_file(&part_path).await;
        return Err(IngestError::Network(format!("Download returned HTTP {}", code)));
    }

    let total_bytes = resp.content_length().or(resolved.size);
    let mut file = OpenOptions::new()
        .create(true)
        .write(true)
        .truncate(true)
        .open(&part_path)
        .await
        .map_err(|e| IngestError::Io(e.to_string()))?;

    let mut hasher = Sha256::new();
    let mut downloaded: u64 = 0;

    loop {
        if let Err(e) = check_cancel(&cancel, &part_path).await {
            return Err(e);
        }
        match resp.chunk().await {
            Ok(Some(chunk)) => {
                if let Err(e) = file.write_all(&chunk).await {
                    let _ = fs::remove_file(&part_path).await;
                    return Err(IngestError::Io(e.to_string()));
                }
                hasher.update(&chunk);
                downloaded += chunk.len() as u64;
                if let Some(ref tx) = progress_tx {
                    let _ = tx.try_send(IngestProgress {
                        stage: "Downloading".into(),
                        bytes_done: downloaded,
                        bytes_total: total_bytes,
                    });
                }
            }
            Ok(None) => break,
            Err(e) => {
                let _ = fs::remove_file(&part_path).await;
                return Err(IngestError::Network(e.to_string()));
            }
        }
    }

    if let Err(e) = file.sync_all().await {
        let _ = fs::remove_file(&part_path).await;
        return Err(IngestError::Io(e.to_string()));
    }
    drop(file);

    if let Err(e) = probe_and_normalize_audio(&part_path) {
        let _ = fs::remove_file(&part_path).await;
        return Err(e);
    }

    let sha256: String = hasher.finalize().iter().map(|b| format!("{:02x}", b)).collect();
    let ext = ext_for_mime(&resolved.mime, &resolved.audio_url);
    let final_path = tracks_dir.join(format!("{}.{}", sha256, ext));

    let reused_cached = final_path.exists();
    if reused_cached {
        let _ = fs::remove_file(&part_path).await;
    } else if let Err(e) = fs::rename(&part_path, &final_path).await {
        let _ = fs::remove_file(&part_path).await;
        return Err(IngestError::Io(e.to_string()));
    }

    Ok(TrackIngestResult {
        track_id: format!("trk-{}", &sha256[..12]),
        sha256,
        local_path: final_path.to_string_lossy().to_string(),
        title: resolved.title,
        duration_ms: resolved.duration_ms,
        source_label,
        reused_cached,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use tokio::io::AsyncReadExt as _;

    use tokio::net::TcpListener;

    #[test]
    fn test_youtube_url_normalization() {
        assert_eq!(normalize_youtube_id("dQw4w9WgXcQ").unwrap(), "dQw4w9WgXcQ");
        assert_eq!(normalize_youtube_id("https://youtu.be/dQw4w9WgXcQ?t=12").unwrap(), "dQw4w9WgXcQ");
        assert_eq!(normalize_youtube_id("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL1").unwrap(), "dQw4w9WgXcQ");
        assert_eq!(normalize_youtube_id("https://youtube.com/shorts/dQw4w9WgXcQ").unwrap(), "dQw4w9WgXcQ");
        assert!(matches!(normalize_youtube_id(""), Err(IngestError::BadUrl(_))));
        assert!(matches!(normalize_youtube_id("not a url!"), Err(IngestError::BadUrl(_))));
        assert!(matches!(normalize_youtube_id("https://example.com/watch?v=dQw4w9WgXcQ"), Err(IngestError::BadUrl(_))));
    }

    struct FailingResolver;
    #[async_trait]
    impl Resolver for FailingResolver {
        async fn resolve(&self, _url: &str) -> Result<Resolved, IngestError> {
            Err(IngestError::ExtractorOutdated("primary failed".into()))
        }
    }

    async fn spawn_mock_server(audio_bytes: Vec<u8>, delay_ms: u64) -> String {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let base = format!("http://127.0.0.1:{}", addr.port());
        let base_clone = base.clone();

        tokio::spawn(async move {
            for _ in 0..8 {
                let Ok((mut sock, _)) = listener.accept().await else { break };
                let data = audio_bytes.clone();
                let srv = base_clone.clone();
                tokio::spawn(async move {
                    let mut buf = [0u8; 2048];
                    let n = sock.read(&mut buf).await.unwrap_or(0);
                    let req = String::from_utf8_lossy(&buf[..n]);
                    if req.starts_with("POST /cobalt") {
                        let body = serde_json::json!({
                            "status": "tunnel",
                            "url": format!("{}/audio.wav", srv),
                            "filename": "Mock Choir Track.wav"
                        }).to_string();
                        let resp = format!(
                            "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                            body.len(), body
                        );
                        let _ = sock.write_all(resp.as_bytes()).await;
                    } else if req.starts_with("GET /audio.wav") {
                        let header = format!(
                            "HTTP/1.1 200 OK\r\nContent-Type: audio/wav\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                            data.len()
                        );
                        let _ = sock.write_all(header.as_bytes()).await;
                        for chunk in data.chunks(16) {
                            if delay_ms > 0 {
                                tokio::time::sleep(Duration::from_millis(delay_ms)).await;
                            }
                            if sock.write_all(chunk).await.is_err() {
                                break;
                            }
                        }
                    }
                });
            }
        });
        base
    }

    #[tokio::test]
    async fn test_ingest_fallback_cobalt_and_dedup() {
        let mut wav = b"RIFF\x24\x00\x00\x00WAVEfmt ".to_vec();
        wav.extend_from_slice(&[0u8; 64]);
        let base = spawn_mock_server(wav.clone(), 0).await;

        let resolver = CachedYouTubeResolver::new(
            Box::new(FailingResolver),
            Box::new(CobaltResolver::new(format!("{}/cobalt", base))),
        );

        let cache = std::env::temp_dir().join("vesper_ingest_test_1");
        let _ = std::fs::remove_dir_all(&cache);
        let cancel = Arc::new(AtomicBool::new(false));

        let r1 = ingest(
            IngestSource::YouTube("https://youtu.be/dQw4w9WgXcQ".into()),
            "cs-1",
            "Tenor",
            None,
            cancel.clone(),
            &cache,
            &resolver,
        ).await.unwrap();

        assert!(!r1.reused_cached);
        assert!(Path::new(&r1.local_path).exists());
        assert!(r1.local_path.contains(&r1.sha256));

        // Second ingest of same content-addressed audio reuses cached file without duplicating
        let r2 = ingest(
            IngestSource::YouTube("dQw4w9WgXcQ".into()),
            "cs-1",
            "Bass",
            None,
            cancel,
            &cache,
            &resolver,
        ).await.unwrap();

        assert!(r2.reused_cached);
        assert_eq!(r1.sha256, r2.sha256);
        assert_eq!(std::fs::read_dir(cache.join("incoming")).unwrap().count(), 0);
        let _ = std::fs::remove_dir_all(&cache);
    }

    #[tokio::test]
    async fn test_cancel_leaves_no_partial_file() {
        let mut wav = b"RIFF\x24\x00\x00\x00WAVEfmt ".to_vec();
        wav.extend_from_slice(&[0u8; 256]);
        let base = spawn_mock_server(wav, 25).await;

        let resolver = CachedYouTubeResolver::new(
            Box::new(FailingResolver),
            Box::new(CobaltResolver::new(format!("{}/cobalt", base))),
        );

        let cache = std::env::temp_dir().join("vesper_ingest_test_cancel");
        let _ = std::fs::remove_dir_all(&cache);
        let cancel = Arc::new(AtomicBool::new(false));
        let cancel_clone = cancel.clone();

        tokio::spawn(async move {
            tokio::time::sleep(Duration::from_millis(35)).await;
            cancel_clone.store(true, Ordering::SeqCst);
        });

        let res = ingest(
            IngestSource::YouTube("https://www.youtube.com/shorts/dQw4w9WgXcQ".into()),
            "cs-1",
            "Soprano",
            None,
            cancel,
            &cache,
            &resolver,
        ).await;

        assert!(matches!(res, Err(IngestError::Cancelled)));
        assert_eq!(std::fs::read_dir(cache.join("incoming")).unwrap().count(), 0);
        assert_eq!(std::fs::read_dir(cache.join("tracks")).unwrap().count(), 0);
        let _ = std::fs::remove_dir_all(&cache);
    }

    #[tokio::test]
    async fn innertube_resolver_selects_m4a_under_160k() {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move {
            if let Ok((mut sock, _)) = listener.accept().await {
                let mut buf = [0u8; 2048];
                let _ = sock.read(&mut buf).await;
                let body = r#"{"playabilityStatus":{"status":"OK"},"videoDetails":{"title":"Psalm 23","lengthSeconds":"291","isLiveContent":false},"streamingData":{"adaptiveFormats":[{"mimeType":"audio/mp4; codecs=\"mp4a.40.2\"","bitrate":130721,"contentLength":"4702732","url":"https://example.invalid/audio140.m4a"},{"mimeType":"audio/webm; codecs=\"opus\"","bitrate":165850,"url":"https://example.invalid/audio251.webm"},{"mimeType":"audio/mp4","bitrate":128000,"url":""}]}}"#;
                let resp = format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    body.len(),
                    body
                );
                let _ = sock.write_all(resp.as_bytes()).await;
            }
        });
        let r = InnertubeResolver::with_endpoint(format!("http://{}/youtubei/v1/player", addr));
        let res = r.resolve("https://youtu.be/uAaMPxDO2Wc?si=-Z2ZxivPYmwzTxZA").await.unwrap();
        assert_eq!(res.audio_url, "https://example.invalid/audio140.m4a");
        assert_eq!(res.title, "Psalm 23");
        assert_eq!(res.duration_ms, 291_000);
        assert_eq!(res.size, Some(4_702_732));
    }
}
