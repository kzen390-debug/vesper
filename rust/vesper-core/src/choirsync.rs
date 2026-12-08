use serde::{Deserialize, Serialize};
use std::net::{Ipv4Addr, SocketAddrV4, UdpSocket};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

pub const CHOIRSYNC_UDP_PORT: u16 = 18764;
pub const CHOIRSYNC_TCP_PORT: u16 = 18765;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ChoirTrack {
    pub id: String,
    pub role: String, // Full Mix, Soprano, Alto, Tenor, Bass, Accompaniment, Click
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
pub struct ChoirSyncSession {
    pub mode: String, // IDLE, HOST, LISTENER
    pub host_name: String,
    pub host_port: u16,
    pub active_song_id: String,
    pub active_role: String,
    pub is_playing: bool,
    pub position_ms: u64,
    pub calibration_offset_ms: i32,
    pub member_count: u32,
    pub discovered_hosts: Vec<DiscoveredHost>,
}

impl Default for ChoirSyncSession {
    fn default() -> Self {
        Self {
            mode: "IDLE".to_string(),
            host_name: "Vesper Choir Host".to_string(),
            host_port: CHOIRSYNC_TCP_PORT,
            active_song_id: String::new(),
            active_role: "Full Mix".to_string(),
            is_playing: false,
            position_ms: 0,
            calibration_offset_ms: 0,
            member_count: 1,
            discovered_hosts: Vec::new(),
        }
    }
}

pub fn default_choir_songs() -> Vec<ChoirSong> {
    vec![
        ChoirSong {
            id: "cs-doxology".to_string(),
            title: "Doxology (SATB Arrangement)".to_string(),
            key_signature: "G Major".to_string(),
            bpm: 84,
            youtube_ref_url: String::new(),
            tracks: vec![],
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

fn now_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}

static HOST_BEACON_RUNNING: AtomicBool = AtomicBool::new(false);

pub fn start_host_beacon(session: Arc<Mutex<ChoirSyncSession>>) -> bool {
    if HOST_BEACON_RUNNING.load(Ordering::SeqCst) {
        return true;
    }
    let bind_addr = SocketAddrV4::new(Ipv4Addr::UNSPECIFIED, CHOIRSYNC_UDP_PORT);
    let socket = match UdpSocket::bind(bind_addr) {
        Ok(s) => s,
        Err(_) => return false,
    };
    let _ = socket.set_nonblocking(true);
    HOST_BEACON_RUNNING.store(true, Ordering::SeqCst);

    thread::spawn(move || {
        let mut buf = [0u8; 512];
        while HOST_BEACON_RUNNING.load(Ordering::SeqCst) {
            match socket.recv_from(&mut buf) {
                Ok((n, peer)) => {
                    let msg = String::from_utf8_lossy(&buf[..n]);
                    if msg.starts_with("VESPER_DISCOVER:") {
                        let nonce = msg.trim_start_matches("VESPER_DISCOVER:").trim();
                        let (name, port, song) = session
                            .lock()
                            .map(|s| (s.host_name.clone(), s.host_port, s.active_song_id.clone()))
                            .unwrap_or_else(|_| ("Vesper Host".into(), CHOIRSYNC_TCP_PORT, String::new()));
                        let reply = format!("VESPER_HOST|{}|{}|{}|{}", nonce, name, port, song);
                        let _ = socket.send_to(reply.as_bytes(), peer);
                    }
                }
                Err(_) => thread::sleep(Duration::from_millis(80)),
            }
        }
    });
    true
}

pub fn stop_host_beacon() {
    HOST_BEACON_RUNNING.store(false, Ordering::SeqCst);
}

pub fn probe_lan_hosts_once() -> Vec<DiscoveredHost> {
    let Ok(socket) = UdpSocket::bind("0.0.0.0:0") else {
        return Vec::new();
    };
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
