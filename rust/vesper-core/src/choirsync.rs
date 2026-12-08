use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::f32::consts::PI;
use std::fs;
use std::io::{Read, Write};
use std::net::{Ipv4Addr, SocketAddrV4, TcpListener, UdpSocket};
use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

pub const CHOIRSYNC_UDP_PORT: u16 = 18764;
pub const CHOIRSYNC_TCP_PORT: u16 = 18765;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ChoirTrack {
    pub id: String,
    pub role: String,
    pub label: String,
    pub local_path: String,
    pub source_url: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ChoirSong {
    pub id: String,
    pub title: String,
    pub key_signature: String,
    pub bpm: u32,
    pub youtube_ref_url: String,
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

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ChoirMember {
    pub id: String,
    pub name: String,
    pub assigned_role: String,
    pub last_seen_ms: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ChoirSyncSession {
    pub mode: String, // IDLE, HOST, LISTENER
    pub host_name: String,
    pub host_port: u16,
    pub active_song_id: String,
    pub active_song_title: String,
    pub active_role: String,
    pub is_playing: bool,
    pub start_at_host_ms: u64,
    pub start_position_ms: u64,
    pub calibration_offset_ms: i32,
    pub members: Vec<ChoirMember>,
    pub discovered_hosts: Vec<DiscoveredHost>,
}

impl Default for ChoirSyncSession {
    fn default() -> Self {
        Self {
            mode: "IDLE".to_string(),
            host_name: "Vesper Choir Host".to_string(),
            host_port: CHOIRSYNC_TCP_PORT,
            active_song_id: "cs-doxology".to_string(),
            active_song_title: "Doxology (Old 100th SATB)".to_string(),
            active_role: "Full Mix".to_string(),
            is_playing: false,
            start_at_host_ms: 0,
            start_position_ms: 0,
            calibration_offset_ms: 0,
            members: Vec::new(),
            discovered_hosts: Vec::new(),
        }
    }
}

pub fn now_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}

/// Synthesizes a clean 16-bit PCM WAV file for an SATB vocal part so ChoirSync works out of the box.
fn write_wav_tones(path: &Path, freqs_per_beat: &[Vec<f32>], beat_secs: f32) -> std::io::Result<()> {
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
                // Warm choral/organ timbre (fundamental + gentle 2nd & 3rd harmonics)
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
    out.extend_from_slice(&1u16.to_le_bytes()); // PCM
    out.extend_from_slice(&1u16.to_le_bytes()); // Mono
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
    let audio_dir = dir.join("choirsync_audio");
    let _ = fs::create_dir_all(&audio_dir);

    // Old 100th (Doxology) opening phrase in G major (8 beats)
    let soprano = vec![vec![392.0], vec![370.0], vec![329.6], vec![293.7], vec![392.0], vec![440.0], vec![493.9], vec![493.9]];
    let alto    = vec![vec![293.7], vec![293.7], vec![246.9], vec![246.9], vec![293.7], vec![293.7], vec![293.7], vec![293.7]];
    let tenor   = vec![vec![246.9], vec![220.0], vec![196.0], vec![196.0], vec![246.9], vec![220.0], vec![196.0], vec![196.0]];
    let bass    = vec![vec![196.0], vec![146.8], vec![164.8], vec![196.0], vec![196.0], vec![146.8], vec![196.0], vec![196.0]];
    let full: Vec<Vec<f32>> = (0..8).map(|i| vec![soprano[i][0], alto[i][0], tenor[i][0], bass[i][0]]).collect();

    let defs = [
        ("trk-demo-full", "Full Mix", "Doxology - Full SATB Mix.wav", full),
        ("trk-demo-soprano", "Soprano", "Doxology - Soprano Part.wav", soprano),
        ("trk-demo-alto", "Alto", "Doxology - Alto Part.wav", alto),
        ("trk-demo-tenor", "Tenor", "Doxology - Tenor Part.wav", tenor),
        ("trk-demo-bass", "Bass", "Doxology - Bass Part.wav", bass),
    ];

    let mut tracks = Vec::new();
    for (id, role, label, notes) in defs {
        let file_path = audio_dir.join(format!("{}.wav", id));
        if !file_path.exists() {
            let _ = write_wav_tones(&file_path, &notes, 0.85);
        }
        tracks.push(ChoirTrack {
            id: id.to_string(),
            role: role.to_string(),
            label: label.to_string(),
            local_path: file_path.to_string_lossy().to_string(),
            source_url: String::new(),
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
            tracks: demo_tracks,
        },
        ChoirSong {
            id: "cs-amazing-grace".to_string(),
            title: "Amazing Grace (Choir SATB)".to_string(),
            key_signature: "F Major".to_string(),
            bpm: 72,
            youtube_ref_url: String::new(),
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

pub fn start_host_services(
    session: Arc<Mutex<ChoirSyncSession>>,
    songs_ref: Arc<Mutex<Vec<ChoirSong>>>,
) -> bool {
    if HOST_RUNNING.load(Ordering::SeqCst) {
        return true;
    }
    let udp_sock = UdpSocket::bind(SocketAddrV4::new(Ipv4Addr::UNSPECIFIED, CHOIRSYNC_UDP_PORT)).ok();
    if let Some(ref s) = udp_sock {
        let _ = s.set_nonblocking(true);
    }
    let tcp_listener = match TcpListener::bind(format!("0.0.0.0:{}", CHOIRSYNC_TCP_PORT)) {
        Ok(l) => l,
        Err(_) => return false,
    };
    let _ = tcp_listener.set_nonblocking(true);
    HOST_RUNNING.store(true, Ordering::SeqCst);

    // 1. UDP discovery beacon thread (18764)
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
                            let (name, port, song) = sess_udp
                                .lock()
                                .map(|s| (s.host_name.clone(), s.host_port, s.active_song_title.clone()))
                                .unwrap_or_else(|_| ("Vesper Host".into(), CHOIRSYNC_TCP_PORT, String::new()));
                            let reply = format!("VESPER_HOST|{}|{}|{}|{}", nonce, name, port, song);
                            let _ = socket.send_to(reply.as_bytes(), peer);
                        }
                    }
                    Err(_) => thread::sleep(Duration::from_millis(70)),
                }
            }
        });
    }

    // 2. TCP Sync & Audio Streaming server thread (18765)
    let sess_tcp = session.clone();
    thread::spawn(move || {
        while HOST_RUNNING.load(Ordering::SeqCst) {
            match tcp_listener.accept() {
                Ok((mut stream, _)) => {
                    let _ = stream.set_read_timeout(Some(Duration::from_millis(800)));
                    let mut buf = [0u8; 2048];
                    let n = stream.read(&mut buf).unwrap_or(0);
                    let req = String::from_utf8_lossy(&buf[..n]);
                    let first_line = req.lines().next().unwrap_or("");
                    let path_only = first_line.split_whitespace().nth(1).unwrap_or("/").split('?').next().unwrap_or("/");

                    if path_only == "/api/time" {
                        let body = format!("{{\"host_now_ms\":{}}}", now_ms());
                        let resp = format!(
                            "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n{}",
                            body.len(), body
                        );
                        let _ = stream.write_all(resp.as_bytes());
                    } else if path_only == "/api/join" {
                        let params = parse_query_params(first_line);
                        let mid = params.get("id").cloned().unwrap_or_else(|| format!("m-{}", now_ms()));
                        let mname = params.get("name").cloned().filter(|s| !s.is_empty()).unwrap_or_else(|| "Singer".into());
                        let pref = params.get("role").cloned().filter(|s| !s.is_empty()).unwrap_or_else(|| "Full Mix".into());

                        let assigned = if let Ok(mut s) = sess_tcp.lock() {
                            let now = now_ms();
                            if let Some(m) = s.members.iter_mut().find(|m| m.id == mid) {
                                m.name = mname;
                                m.last_seen_ms = now;
                                m.assigned_role.clone()
                            } else {
                                s.members.push(ChoirMember {
                                    id: mid.clone(),
                                    name: mname,
                                    assigned_role: pref.clone(),
                                    last_seen_ms: now,
                                });
                                pref
                            }
                        } else {
                            pref
                        };
                        let body = serde_json::json!({
                            "member_id": mid,
                            "assigned_role": assigned,
                            "host_now_ms": now_ms()
                        }).to_string();
                        let resp = format!(
                            "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n{}",
                            body.len(), body
                        );
                        let _ = stream.write_all(resp.as_bytes());
                    } else if let Some(track_id) = path_only.strip_prefix("/api/track/") {
                        let file_path = songs_ref.lock().ok().and_then(|songs| {
                            songs.iter().flat_map(|s| s.tracks.iter()).find(|t| t.id == track_id).map(|t| t.local_path.clone())
                        });
                        if let Some(fp) = file_path {
                            if let Ok(bytes) = fs::read(&fp) {
                                let ct = if fp.ends_with(".wav") { "audio/wav" } else if fp.ends_with(".m4a") { "audio/mp4" } else { "audio/mpeg" };
                                let header = format!(
                                    "HTTP/1.1 200 OK\r\nContent-Type: {}\r\nContent-Length: {}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n",
                                    ct, bytes.len()
                                );
                                let _ = stream.write_all(header.as_bytes());
                                let _ = stream.write_all(&bytes);
                            } else {
                                let _ = stream.write_all(b"HTTP/1.1 404 Not Found\r\nContent-Length: 9\r\nConnection: close\r\n\r\nNot Found");
                            }
                        } else {
                            let _ = stream.write_all(b"HTTP/1.1 404 Not Found\r\nContent-Length: 9\r\nConnection: close\r\n\r\nNot Found");
                        }
                    } else {
                        // /api/session.json
                        let payload = {
                            let s = sess_tcp.lock().ok().map(|g| g.clone()).unwrap_or_default();
                            let active_tracks: Vec<serde_json::Value> = songs_ref
                                .lock()
                                .ok()
                                .and_then(|songs| songs.iter().find(|x| x.id == s.active_song_id).cloned())
                                .map(|song| {
                                    song.tracks.into_iter().map(|t| serde_json::json!({
                                        "id": t.id,
                                        "role": t.role,
                                        "label": t.label
                                    })).collect()
                                })
                                .unwrap_or_default();
                            serde_json::json!({
                                "host_name": s.host_name,
                                "host_now_ms": now_ms(),
                                "active_song_id": s.active_song_id,
                                "active_song_title": s.active_song_title,
                                "is_playing": s.is_playing,
                                "start_at_host_ms": s.start_at_host_ms,
                                "start_position_ms": s.start_position_ms,
                                "members": s.members,
                                "active_tracks": active_tracks
                            }).to_string()
                        };
                        let resp = format!(
                            "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n{}",
                            payload.len(), payload
                        );
                        let _ = stream.write_all(resp.as_bytes());
                    }
                    let _ = stream.flush();
                }
                Err(ref e) if e.kind() == std::io::ErrorKind::WouldBlock => thread::sleep(Duration::from_millis(25)),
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
    let Ok(socket) = UdpSocket::bind("0.0.0.0:0") else { return Vec::new() };
    let _ = socket.set_broadcast(true);
    let _ = socket.set_read_timeout(Some(Duration::from_millis(650)));
    let nonce = format!("{}", now_ms() % 1_000_000);
    let probe = format!("VESPER_DISCOVER:{}", nonce);
    let _ = socket.send_to(probe.as_bytes(), format!("255.255.255.255:{}", CHOIRSYNC_UDP_PORT));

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
