use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::collections::HashMap;
use std::f32::consts::PI;
use std::fs;
use std::io::{Read, Write};
use std::net::{Ipv4Addr, SocketAddrV4, TcpListener, UdpSocket};
use std::path::Path;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

pub const CHOIRSYNC_UDP_PORT: u16 = 18764;
pub const CHOIRSYNC_TCP_PORT: u16 = 18765;
pub const PAIRING_CODE_TTL_MS: u64 = 15 * 60 * 1000;
pub const MEMBER_TOKEN_TTL_MS: u64 = 8 * 60 * 60 * 1000;

static ENTROPY_COUNTER: AtomicU64 = AtomicU64::new(1);

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ChoirTrack {
    pub id: String,
    pub role: String,
    pub label: String,
    pub local_path: String,
    pub source_url: String,
    #[serde(default)]
    pub sha256: String,
    #[serde(default)]
    pub duration_ms: u64,
    #[serde(default = "default_source_label")]
    pub source_label: String,
}

fn default_source_label() -> String {
    "Local File".to_string()
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ChoirSong {
    pub id: String,
    pub title: String,
    pub key_signature: String,
    pub bpm: u32,
    pub youtube_ref_url: String,
    #[serde(default)]
    pub lyrics: String,
    pub tracks: Vec<ChoirTrack>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DiscoveredHost {
    pub name: String,
    pub host_ip: String,
    pub port: u16,
    pub active_song: String,
    pub last_seen_ms: u64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
pub enum MemberReadiness {
    #[default]
    Assigned,
    Fetching,
    Ready,
    Playing,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
pub enum MemberApproval {
    #[default]
    Pending,
    Approved,
    Denied,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ChoirMember {
    pub id: String,
    pub name: String,
    pub assigned_role: String,
    #[serde(default)]
    pub readiness: MemberReadiness,
    #[serde(default)]
    pub approval: MemberApproval,
    #[serde(skip_serializing, default)]
    pub token_hash: String,
    #[serde(default)]
    pub token_expires_ms: u64,
    pub last_seen_ms: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ChoirSyncSession {
    pub mode: String, // IDLE, HOST, LISTENER
    pub host_name: String,
    pub host_port: u16,
    pub manifest_rev: u64,
    pub fresh_track_distributed: bool,
    pub active_song_id: String,
    pub active_song_title: String,
    pub active_role: String,
    pub is_playing: bool,
    pub start_at_host_ms: u64,
    pub start_position_ms: u64,
    pub calibration_offset_ms: i32,
    #[serde(default)]
    pub pairing_code: String,
    #[serde(default)]
    pub pairing_code_expires_ms: u64,
    pub members: Vec<ChoirMember>,
    pub discovered_hosts: Vec<DiscoveredHost>,
}

impl Default for ChoirSyncSession {
    fn default() -> Self {
        Self {
            mode: "IDLE".to_string(),
            host_name: "Vesper Choir Host".to_string(),
            host_port: CHOIRSYNC_TCP_PORT,
            manifest_rev: 1,
            fresh_track_distributed: false,
            active_song_id: "cs-doxology".to_string(),
            active_song_title: "Doxology (Old 100th SATB)".to_string(),
            active_role: "Full Mix".to_string(),
            is_playing: false,
            start_at_host_ms: 0,
            start_position_ms: 0,
            calibration_offset_ms: 0,
            pairing_code: String::new(),
            pairing_code_expires_ms: 0,
            members: Vec::new(),
            discovered_hosts: Vec::new(),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum AuthError {
    Unauthorized,
    PendingApproval,
    Denied,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct JoinOutcome {
    pub member_id: String,
    pub assigned_role: String,
    pub approval: MemberApproval,
    pub token: String,
    pub token_expires_ms: u64,
}

pub fn now_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}

pub fn random_bytes_32() -> [u8; 32] {
    let mut seed = [0u8; 32];
    let mut got_os = false;
    if let Ok(mut f) = fs::File::open("/dev/urandom") {
        if f.read_exact(&mut seed).is_ok() {
            got_os = true;
        }
    }
    let mut hasher = Sha256::new();
    if got_os {
        hasher.update(seed);
    }
    let nanos = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_nanos())
        .unwrap_or(0);
    let seq = ENTROPY_COUNTER.fetch_add(1, Ordering::SeqCst);
    hasher.update(nanos.to_le_bytes());
    hasher.update(seq.to_le_bytes());
    hasher.update(std::process::id().to_le_bytes());
    let digest = hasher.finalize();
    let mut out = [0u8; 32];
    out.copy_from_slice(&digest[..32]);
    out
}

pub fn generate_pairing_code() -> String {
    let bytes = random_bytes_32();
    let val = u32::from_le_bytes([bytes[0], bytes[1], bytes[2], bytes[3]]) % 1_000_000;
    format!("{:06}", val)
}

pub fn generate_session_token() -> String {
    let bytes = random_bytes_32();
    bytes[..16].iter().map(|b| format!("{:02x}", b)).collect()
}

pub fn hash_token(token: &str) -> String {
    let mut h = Sha256::new();
    h.update(token.as_bytes());
    h.finalize().iter().map(|b| format!("{:02x}", b)).collect()
}

pub fn constant_time_eq(a: &str, b: &str) -> bool {
    let ab = a.as_bytes();
    let bb = b.as_bytes();
    if ab.len() != bb.len() || ab.is_empty() {
        return false;
    }
    let mut diff: u8 = 0;
    for (x, y) in ab.iter().zip(bb.iter()) {
        diff |= x ^ y;
    }
    diff == 0
}

pub fn rotate_pairing_code(session: &mut ChoirSyncSession, now: u64) -> String {
    let code = generate_pairing_code();
    session.pairing_code = code.clone();
    session.pairing_code_expires_ms = now.saturating_add(PAIRING_CODE_TTL_MS);
    code
}

pub fn ensure_pairing_code(session: &mut ChoirSyncSession, now: u64) {
    if session.pairing_code.len() != 6 || now >= session.pairing_code_expires_ms {
        rotate_pairing_code(session, now);
    }
}

pub fn approve_member(session: &mut ChoirSyncSession, member_id: &str) -> bool {
    if let Some(m) = session.members.iter_mut().find(|m| m.id == member_id) {
        m.approval = MemberApproval::Approved;
        session.manifest_rev += 1;
        return true;
    }
    false
}

pub fn remove_member(session: &mut ChoirSyncSession, member_id: &str) -> bool {
    let before = session.members.len();
    session.members.retain(|m| m.id != member_id);
    if session.members.len() != before {
        session.manifest_rev += 1;
        return true;
    }
    false
}

pub fn authorize_member<'a>(
    session: &'a ChoirSyncSession,
    token: &str,
    now: u64,
) -> Result<&'a ChoirMember, AuthError> {
    if token.trim().is_empty() {
        return Err(AuthError::Unauthorized);
    }
    let candidate_hash = hash_token(token.trim());
    let member = session
        .members
        .iter()
        .find(|m| constant_time_eq(&m.token_hash, &candidate_hash))
        .ok_or(AuthError::Unauthorized)?;
    if now >= member.token_expires_ms {
        return Err(AuthError::Unauthorized);
    }
    match member.approval {
        MemberApproval::Approved => Ok(member),
        MemberApproval::Pending => Err(AuthError::PendingApproval),
        MemberApproval::Denied => Err(AuthError::Denied),
    }
}

pub fn handle_join_request(
    session: &mut ChoirSyncSession,
    mid: String,
    mname: String,
    pref: String,
    code: &str,
    existing_token: Option<&str>,
    now: u64,
) -> Result<JoinOutcome, &'static str> {
    if let Some(tok) = existing_token {
        if !tok.trim().is_empty() {
            let tok_hash = hash_token(tok.trim());
            if let Some(m) = session.members.iter_mut().find(|m| {
                m.id == mid
                    && constant_time_eq(&m.token_hash, &tok_hash)
                    && now < m.token_expires_ms
                    && m.approval == MemberApproval::Approved
            }) {
                let new_token = generate_session_token();
                m.name = mname;
                m.last_seen_ms = now;
                m.token_hash = hash_token(&new_token);
                m.token_expires_ms = now.saturating_add(MEMBER_TOKEN_TTL_MS);
                return Ok(JoinOutcome {
                    member_id: m.id.clone(),
                    assigned_role: m.assigned_role.clone(),
                    approval: m.approval.clone(),
                    token: new_token,
                    token_expires_ms: m.token_expires_ms,
                });
            }
        }
    }

    if session.pairing_code.is_empty()
        || now >= session.pairing_code_expires_ms
        || !constant_time_eq(code.trim(), &session.pairing_code)
    {
        return Err("Invalid or expired pairing code");
    }

    let token = generate_session_token();
    let token_hash = hash_token(&token);
    let expires_ms = now.saturating_add(MEMBER_TOKEN_TTL_MS);

    if let Some(m) = session.members.iter_mut().find(|m| m.id == mid) {
        m.name = mname;
        m.last_seen_ms = now;
        m.token_hash = token_hash;
        m.token_expires_ms = expires_ms;
        if m.approval == MemberApproval::Denied {
            m.approval = MemberApproval::Pending;
        }
        return Ok(JoinOutcome {
            member_id: m.id.clone(),
            assigned_role: m.assigned_role.clone(),
            approval: m.approval.clone(),
            token,
            token_expires_ms: expires_ms,
        });
    }

    session.members.push(ChoirMember {
        id: mid.clone(),
        name: mname,
        assigned_role: pref.clone(),
        readiness: MemberReadiness::Assigned,
        approval: MemberApproval::Pending,
        token_hash,
        token_expires_ms: expires_ms,
        last_seen_ms: now,
    });
    session.manifest_rev += 1;

    Ok(JoinOutcome {
        member_id: mid,
        assigned_role: pref,
        approval: MemberApproval::Pending,
        token,
        token_expires_ms: expires_ms,
    })
}

pub fn sha256_file_hex(path: &Path) -> String {
    let Ok(bytes) = fs::read(path) else {
        return String::new();
    };
    let mut h = Sha256::new();
    h.update(&bytes);
    h.finalize().iter().map(|b| format!("{:02x}", b)).collect()
}

fn write_wav_tones(
    path: &Path,
    freqs_per_beat: &[Vec<f32>],
    beat_secs: f32,
) -> std::io::Result<()> {
    let sample_rate: u32 = 22050;
    let samples_per_beat = (sample_rate as f32 * beat_secs) as usize;
    let total_samples = samples_per_beat * freqs_per_beat.len();
    let mut pcm: Vec<i16> = Vec::with_capacity(total_samples);

    for freqs in freqs_per_beat {
        let count = freqs.len().max(1) as f32;
        for i in 0..samples_per_beat {
            let t = i as f32 / sample_rate as f32;
            let env = if i < 600 {
                i as f32 / 600.0
            } else if i > samples_per_beat.saturating_sub(1200) {
                (samples_per_beat - i) as f32 / 1200.0
            } else {
                1.0
            };
            let mut sum = 0.0f32;
            for &f in freqs {
                sum += (2.0 * PI * f * t).sin() * 0.72
                    + (4.0 * PI * f * t).sin() * 0.20
                    + (6.0 * PI * f * t).sin() * 0.08;
            }
            let val = ((sum / count) * env * 0.55).clamp(-0.98, 0.98);
            pcm.push((val * i16::MAX as f32) as i16);
        }
    }

    let data_bytes = (pcm.len() * 2) as u32;
    let mut out = Vec::with_capacity(44 + data_bytes as usize);
    out.extend_from_slice(b"RIFF");
    out.extend_from_slice(&(36 + data_bytes).to_le_bytes());
    out.extend_from_slice(b"WAVE");
    out.extend_from_slice(b"fmt ");
    out.extend_from_slice(&16u32.to_le_bytes());
    out.extend_from_slice(&1u16.to_le_bytes());
    out.extend_from_slice(&1u16.to_le_bytes());
    out.extend_from_slice(&sample_rate.to_le_bytes());
    out.extend_from_slice(&(sample_rate * 2).to_le_bytes());
    out.extend_from_slice(&2u16.to_le_bytes());
    out.extend_from_slice(&16u16.to_le_bytes());
    out.extend_from_slice(b"data");
    out.extend_from_slice(&data_bytes.to_le_bytes());
    for s in pcm {
        out.extend_from_slice(&s.to_le_bytes());
    }
    fs::write(path, out)
}

pub fn ensure_demo_tracks(data_dir: Option<&Path>) -> Vec<ChoirTrack> {
    let Some(dir) = data_dir else {
        return Vec::new();
    };
    let audio_dir = dir.join("tracks");
    let _ = fs::create_dir_all(&audio_dir);

    let soprano = vec![
        vec![392.0],
        vec![370.0],
        vec![329.6],
        vec![293.7],
        vec![392.0],
        vec![440.0],
        vec![493.9],
        vec![493.9],
    ];
    let alto = vec![
        vec![293.7],
        vec![293.7],
        vec![246.9],
        vec![246.9],
        vec![293.7],
        vec![293.7],
        vec![293.7],
        vec![293.7],
    ];
    let tenor = vec![
        vec![246.9],
        vec![220.0],
        vec![196.0],
        vec![196.0],
        vec![246.9],
        vec![220.0],
        vec![196.0],
        vec![196.0],
    ];
    let bass = vec![
        vec![196.0],
        vec![146.8],
        vec![164.8],
        vec![196.0],
        vec![196.0],
        vec![146.8],
        vec![196.0],
        vec![196.0],
    ];
    let full: Vec<Vec<f32>> = (0..8)
        .map(|i| vec![soprano[i][0], alto[i][0], tenor[i][0], bass[i][0]])
        .collect();

    let defs = [
        (
            "trk-demo-full",
            "Full Mix",
            "Doxology - Full SATB Mix.wav",
            full,
        ),
        (
            "trk-demo-soprano",
            "Soprano",
            "Doxology - Soprano Part.wav",
            soprano,
        ),
        ("trk-demo-alto", "Alto", "Doxology - Alto Part.wav", alto),
        (
            "trk-demo-tenor",
            "Tenor",
            "Doxology - Tenor Part.wav",
            tenor,
        ),
        ("trk-demo-bass", "Bass", "Doxology - Bass Part.wav", bass),
    ];

    let mut tracks = Vec::new();
    for (id, role, label, notes) in defs {
        let file_path = audio_dir.join(format!("{}.wav", id));
        if !file_path.exists() {
            let _ = write_wav_tones(&file_path, &notes, 0.85);
        }
        let sha = sha256_file_hex(&file_path);
        tracks.push(ChoirTrack {
            id: id.to_string(),
            role: role.to_string(),
            label: label.to_string(),
            local_path: file_path.to_string_lossy().to_string(),
            source_url: String::new(),
            sha256: sha,
            duration_ms: 6800,
            source_label: "Built-in SATB".to_string(),
        });
    }
    tracks
}

pub fn default_choir_songs(data_dir: Option<&Path>) -> Vec<ChoirSong> {
    let demo_tracks = ensure_demo_tracks(data_dir);
    vec![
        ChoirSong {
            id: "cs-doxology".to_string(),
            title: "Doxology (Old 100th SATB)".to_string(),
            key_signature: "G Major".to_string(),
            bpm: 72,
            youtube_ref_url: String::new(),
            lyrics: String::new(),
            tracks: demo_tracks,
        },
        ChoirSong {
            id: "cs-amazing-grace".to_string(),
            title: "Amazing Grace (Choir SATB)".to_string(),
            key_signature: "F Major".to_string(),
            bpm: 72,
            youtube_ref_url: String::new(),
            lyrics: String::new(),
            tracks: vec![],
        },
    ]
}

static HOST_RUNNING: AtomicBool = AtomicBool::new(false);

fn parse_query_params(req_line: &str) -> HashMap<String, String> {
    let mut map = HashMap::new();
    let path = req_line.split_whitespace().nth(1).unwrap_or("/");
    if let Some((_, qs)) = path.split_once('?') {
        for pair in qs.split('&') {
            if let Some((k, v)) = pair.split_once('=') {
                map.insert(k.to_string(), url_decode(v));
            }
        }
    }
    map
}

fn extract_auth_token(req: &str, params: &HashMap<String, String>) -> Option<String> {
    for line in req.lines().skip(1) {
        let trimmed = line.trim();
        if trimmed.is_empty() {
            break;
        }
        if let Some((name, value)) = trimmed.split_once(':') {
            if name.eq_ignore_ascii_case("Authorization") {
                let v = value.trim();
                if let Some(tok) = v
                    .strip_prefix("Bearer ")
                    .or_else(|| v.strip_prefix("bearer "))
                {
                    if !tok.trim().is_empty() {
                        return Some(tok.trim().to_string());
                    }
                }
            }
        }
    }
    params
        .get("token")
        .filter(|t| !t.trim().is_empty())
        .cloned()
}

fn url_decode(s: &str) -> String {
    let replaced = s.replace('+', " ");
    let bytes = replaced.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' && i + 2 < bytes.len() {
            if let Ok(hex) = std::str::from_utf8(&bytes[i + 1..i + 3]) {
                if let Ok(val) = u8::from_str_radix(hex, 16) {
                    out.push(val);
                    i += 3;
                    continue;
                }
            }
        }
        out.push(bytes[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).to_string()
}

fn write_json_response(stream: &mut impl Write, status: &str, body: &str) {
    let resp = format!(
        "HTTP/1.1 {}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n{}",
        status,
        body.len(),
        body
    );
    let _ = stream.write_all(resp.as_bytes());
}

pub fn start_host_services(
    session: Arc<Mutex<ChoirSyncSession>>,
    songs_ref: Arc<Mutex<Vec<ChoirSong>>>,
) -> bool {
    if let Ok(mut s) = session.lock() {
        ensure_pairing_code(&mut s, now_ms());
    }
    if HOST_RUNNING.load(Ordering::SeqCst) {
        return true;
    }
    let udp_sock =
        UdpSocket::bind(SocketAddrV4::new(Ipv4Addr::UNSPECIFIED, CHOIRSYNC_UDP_PORT)).ok();
    if let Some(ref s) = udp_sock {
        let _ = s.set_nonblocking(true);
    }
    let tcp_listener = match TcpListener::bind(format!("0.0.0.0:{}", CHOIRSYNC_TCP_PORT)) {
        Ok(l) => l,
        Err(_) => return false,
    };
    let _ = tcp_listener.set_nonblocking(true);
    HOST_RUNNING.store(true, Ordering::SeqCst);

    if let Some(socket) = udp_sock {
        let sess_udp = session.clone();
        thread::spawn(move || {
            let mut buf = [0u8; 512];
            while HOST_RUNNING.load(Ordering::SeqCst) {
                match socket.recv_from(&mut buf) {
                    Ok((n, peer)) => {
                        let msg = String::from_utf8_lossy(&buf[..n]);
                        if msg.starts_with("VESPER_DISCOVER:") {
                            let nonce = msg.trim_start_matches("VESPER_DISCOVER:").trim();
                            let (name, port) = sess_udp
                                .lock()
                                .map(|s| (s.host_name.clone(), s.host_port))
                                .unwrap_or_else(|_| ("Vesper Host".into(), CHOIRSYNC_TCP_PORT));
                            // Do not expose active song, members, or pairing credentials in broadcast discovery.
                            let reply =
                                format!("VESPER_HOST|{}|{}|{}|Pairing Required", nonce, name, port);
                            let _ = socket.send_to(reply.as_bytes(), peer);
                        }
                    }
                    Err(_) => thread::sleep(Duration::from_millis(70)),
                }
            }
        });
    }

    let sess_tcp = session.clone();
    thread::spawn(move || {
        while HOST_RUNNING.load(Ordering::SeqCst) {
            match tcp_listener.accept() {
                Ok((mut stream, _)) => {
                    let _ = stream.set_read_timeout(Some(Duration::from_millis(1200)));
                    let mut buf = [0u8; 4096];
                    let n = stream.read(&mut buf).unwrap_or(0);
                    let req = String::from_utf8_lossy(&buf[..n]);
                    let first_line = req.lines().next().unwrap_or("");
                    let method = first_line.split_whitespace().next().unwrap_or("");
                    if method != "GET" {
                        write_json_response(
                            &mut stream,
                            "405 Method Not Allowed",
                            "{\"error\":\"Method not allowed\"}",
                        );
                        let _ = stream.flush();
                        continue;
                    }
                    let path_only = first_line
                        .split_whitespace()
                        .nth(1)
                        .unwrap_or("/")
                        .split('?')
                        .next()
                        .unwrap_or("/");
                    let params = parse_query_params(first_line);
                    let token = extract_auth_token(&req, &params);
                    let now = now_ms();

                    if path_only == "/api/discover" {
                        let (name, port) = sess_tcp
                            .lock()
                            .map(|s| (s.host_name.clone(), s.host_port))
                            .unwrap_or_else(|_| ("Vesper Choir Host".into(), CHOIRSYNC_TCP_PORT));
                        let body = serde_json::json!({
                            "host_name": name,
                            "port": port,
                            "pairing_required": true
                        })
                        .to_string();
                        write_json_response(&mut stream, "200 OK", &body);
                    } else if path_only == "/api/time" {
                        let body = format!("{{\"host_now_ms\":{}}}", now);
                        write_json_response(&mut stream, "200 OK", &body);
                    } else if path_only == "/api/join" {
                        let mid = params
                            .get("id")
                            .cloned()
                            .filter(|s| !s.trim().is_empty())
                            .unwrap_or_else(|| format!("m-{}", now));
                        let mname = params
                            .get("name")
                            .cloned()
                            .filter(|s| !s.trim().is_empty())
                            .unwrap_or_else(|| "Singer".into());
                        let pref = params
                            .get("role")
                            .cloned()
                            .filter(|s| !s.trim().is_empty())
                            .unwrap_or_else(|| "Full Mix".into());
                        let code = params.get("code").map(|s| s.as_str()).unwrap_or("");

                        let join_res =
                            sess_tcp
                                .lock()
                                .map_err(|_| "Session lock error")
                                .and_then(|mut s| {
                                    handle_join_request(
                                        &mut s,
                                        mid,
                                        mname,
                                        pref,
                                        code,
                                        token.as_deref(),
                                        now,
                                    )
                                });
                        match join_res {
                            Ok(outcome) => {
                                let approval_str = match outcome.approval {
                                    MemberApproval::Approved => "Approved",
                                    MemberApproval::Pending => "Pending",
                                    MemberApproval::Denied => "Denied",
                                };
                                let body = serde_json::json!({
                                    "member_id": outcome.member_id,
                                    "assigned_role": outcome.assigned_role,
                                    "approval": approval_str,
                                    "token": outcome.token,
                                    "token_expires_ms": outcome.token_expires_ms,
                                    "host_now_ms": now_ms()
                                })
                                .to_string();
                                write_json_response(&mut stream, "200 OK", &body);
                            }
                            Err(msg) => {
                                let body = serde_json::json!({ "error": msg }).to_string();
                                write_json_response(&mut stream, "403 Forbidden", &body);
                            }
                        }
                    } else if path_only == "/api/member_status" {
                        let requested_id = params.get("id").cloned().unwrap_or_default();
                        let st = params.get("state").cloned().unwrap_or_default();
                        let readiness = match st.as_str() {
                            "Fetching" => MemberReadiness::Fetching,
                            "Ready" => MemberReadiness::Ready,
                            "Playing" => MemberReadiness::Playing,
                            _ => MemberReadiness::Assigned,
                        };
                        let auth_outcome = sess_tcp.lock().ok().map(|mut s| {
                            let tok_str = token.as_deref().unwrap_or("");
                            let authorized_id =
                                authorize_member(&s, tok_str, now).map(|m| m.id.clone());
                            match authorized_id {
                                Ok(auth_id) => {
                                    if !requested_id.is_empty() && auth_id != requested_id {
                                        return Err(AuthError::Denied);
                                    }
                                    if let Some(m) = s.members.iter_mut().find(|m| m.id == auth_id)
                                    {
                                        m.readiness = readiness;
                                        m.last_seen_ms = now;
                                    }
                                    Ok(())
                                }
                                Err(e) => Err(e),
                            }
                        });
                        match auth_outcome {
                            Some(Ok(())) => {
                                write_json_response(&mut stream, "200 OK", "{\"ok\":true}");
                            }
                            Some(Err(AuthError::PendingApproval)) => {
                                write_json_response(
                                    &mut stream,
                                    "403 Forbidden",
                                    "{\"status\":\"Pending\",\"error\":\"Waiting for host approval\"}",
                                );
                            }
                            Some(Err(AuthError::Denied)) => {
                                write_json_response(
                                    &mut stream,
                                    "403 Forbidden",
                                    "{\"status\":\"Denied\",\"error\":\"Forbidden\"}",
                                );
                            }
                            _ => {
                                write_json_response(
                                    &mut stream,
                                    "401 Unauthorized",
                                    "{\"error\":\"Unauthorized\"}",
                                );
                            }
                        }
                    } else if let Some(track_id) = path_only.strip_prefix("/api/track/") {
                        let auth_ok = sess_tcp
                            .lock()
                            .ok()
                            .map(|s| {
                                authorize_member(&s, token.as_deref().unwrap_or(""), now).is_ok()
                            })
                            .unwrap_or(false);
                        if !auth_ok {
                            write_json_response(
                                &mut stream,
                                "401 Unauthorized",
                                "{\"error\":\"Unauthorized track access\"}",
                            );
                            let _ = stream.flush();
                            continue;
                        }
                        let file_path = songs_ref.lock().ok().and_then(|songs| {
                            songs
                                .iter()
                                .flat_map(|s| s.tracks.iter())
                                .find(|t| t.id == track_id)
                                .map(|t| t.local_path.clone())
                        });
                        if let Some(fp) = file_path {
                            if let Ok(bytes) = fs::read(&fp) {
                                let ct = if fp.ends_with(".wav") {
                                    "audio/wav"
                                } else if fp.ends_with(".m4a") {
                                    "audio/mp4"
                                } else {
                                    "audio/mpeg"
                                };
                                let header = format!(
                                    "HTTP/1.1 200 OK\r\nContent-Type: {}\r\nContent-Length: {}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n",
                                    ct,
                                    bytes.len()
                                );
                                let _ = stream.write_all(header.as_bytes());
                                let _ = stream.write_all(&bytes);
                            } else {
                                write_json_response(
                                    &mut stream,
                                    "404 Not Found",
                                    "{\"error\":\"Track file not found\"}",
                                );
                            }
                        } else {
                            write_json_response(
                                &mut stream,
                                "404 Not Found",
                                "{\"error\":\"Track not found\"}",
                            );
                        }
                    } else if path_only == "/api/session.json" {
                        let auth_check = sess_tcp.lock().ok().map(|s| {
                            let res = authorize_member(&s, token.as_deref().unwrap_or(""), now);
                            match res {
                                Ok(member) => {
                                    Ok((s.clone(), member.id.clone(), member.assigned_role.clone()))
                                }
                                Err(e) => Err(e),
                            }
                        });
                        match auth_check {
                            Some(Ok((s, auth_member_id, assigned_role))) => {
                                let active_song_opt = songs_ref.lock().ok().and_then(|songs| {
                                    songs.iter().find(|x| x.id == s.active_song_id).cloned()
                                });
                                let active_song_lyrics = active_song_opt
                                    .as_ref()
                                    .map(|x| x.lyrics.clone())
                                    .unwrap_or_default();
                                let active_tracks: Vec<serde_json::Value> = active_song_opt
                                    .map(|song| {
                                        song.tracks
                                            .into_iter()
                                            .map(|t| {
                                                serde_json::json!({
                                                    "id": t.id,
                                                    "role": t.role,
                                                    "label": t.label,
                                                    "sha256": t.sha256,
                                                    "duration_ms": t.duration_ms,
                                                    "source_label": t.source_label
                                                })
                                            })
                                            .collect()
                                    })
                                    .unwrap_or_default();
                                let approved_members: Vec<serde_json::Value> = s
                                    .members
                                    .iter()
                                    .filter(|m| m.approval == MemberApproval::Approved)
                                    .map(|m| {
                                        serde_json::json!({
                                            "id": m.id,
                                            "name": m.name,
                                            "assigned_role": m.assigned_role,
                                            "readiness": m.readiness
                                        })
                                    })
                                    .collect();
                                let payload = serde_json::json!({
                                    "host_name": s.host_name,
                                    "host_now_ms": now_ms(),
                                    "manifest_rev": s.manifest_rev,
                                    "fresh_track_distributed": s.fresh_track_distributed,
                                    "active_song_id": s.active_song_id,
                                    "active_song_title": s.active_song_title,
                                    "active_song_lyrics": active_song_lyrics,
                                    "is_playing": s.is_playing,
                                    "start_at_host_ms": s.start_at_host_ms,
                                    "start_position_ms": s.start_position_ms,
                                    "member_id": auth_member_id,
                                    "assigned_role": assigned_role,
                                    "members": approved_members,
                                    "active_tracks": active_tracks
                                })
                                .to_string();
                                write_json_response(&mut stream, "200 OK", &payload);
                            }
                            Some(Err(AuthError::PendingApproval)) => {
                                write_json_response(
                                    &mut stream,
                                    "403 Forbidden",
                                    "{\"status\":\"Pending\",\"error\":\"Waiting for host approval\"}",
                                );
                            }
                            Some(Err(AuthError::Denied)) => {
                                write_json_response(
                                    &mut stream,
                                    "403 Forbidden",
                                    "{\"status\":\"Denied\",\"error\":\"Access denied by host\"}",
                                );
                            }
                            _ => {
                                write_json_response(
                                    &mut stream,
                                    "401 Unauthorized",
                                    "{\"error\":\"Unauthorized\"}",
                                );
                            }
                        }
                    } else {
                        write_json_response(
                            &mut stream,
                            "404 Not Found",
                            "{\"error\":\"Not found\"}",
                        );
                    }
                    let _ = stream.flush();
                }
                Err(ref e) if e.kind() == std::io::ErrorKind::WouldBlock => {
                    thread::sleep(Duration::from_millis(25))
                }
                Err(_) => thread::sleep(Duration::from_millis(80)),
            }
        }
    });
    true
}

pub fn stop_host_services() {
    HOST_RUNNING.store(false, Ordering::SeqCst);
}

pub fn probe_lan_hosts_once() -> Vec<DiscoveredHost> {
    let Ok(socket) = UdpSocket::bind("0.0.0.0:0") else {
        return Vec::new();
    };
    let _ = socket.set_broadcast(true);
    let _ = socket.set_read_timeout(Some(Duration::from_millis(650)));
    let nonce = format!("{}", now_ms() % 1_000_000);
    let probe = format!("VESPER_DISCOVER:{}", nonce);
    let _ = socket.send_to(
        probe.as_bytes(),
        format!("255.255.255.255:{}", CHOIRSYNC_UDP_PORT),
    );

    let mut found = Vec::new();
    let mut buf = [0u8; 512];
    for _ in 0..8 {
        match socket.recv_from(&mut buf) {
            Ok((n, peer)) => {
                let text = String::from_utf8_lossy(&buf[..n]);
                let parts: Vec<&str> = text.split('|').collect();
                if parts.len() >= 5 && parts[0] == "VESPER_HOST" && parts[1] == nonce {
                    let ip = peer.ip().to_string();
                    if !found.iter().any(|h: &DiscoveredHost| h.host_ip == ip) {
                        found.push(DiscoveredHost {
                            name: parts[2].to_string(),
                            host_ip: ip,
                            port: parts[3].parse().unwrap_or(CHOIRSYNC_TCP_PORT),
                            active_song: parts[4].to_string(),
                            last_seen_ms: now_ms(),
                        });
                    }
                }
            }
            Err(_) => break,
        }
    }
    found
}
