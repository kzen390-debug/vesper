use crate::choirsync::{constant_time_eq, random_bytes_32};
use crate::engine::VesperEngine;
use std::io::{Read, Write};
use std::net::TcpListener;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::Duration;

static SERVER_RUNNING: AtomicBool = AtomicBool::new(false);

const TOKEN_ALPHABET: &[u8] = b"ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

pub fn generate_lan_token() -> String {
    let bytes = random_bytes_32();
    bytes[..8]
        .iter()
        .map(|b| TOKEN_ALPHABET[(*b as usize) % TOKEN_ALPHABET.len()] as char)
        .collect()
}

pub fn extract_lan_token(req: &str) -> Option<String> {
    let first_line = req.lines().next().unwrap_or("");
    let path = first_line.split_whitespace().nth(1).unwrap_or("/");
    if let Some((_, qs)) = path.split_once('?') {
        for pair in qs.split('&') {
            if let Some((k, v)) = pair.split_once('=') {
                if k == "token" && !v.trim().is_empty() {
                    return Some(v.trim().to_string());
                }
            }
        }
    }
    for line in req.lines().skip(1) {
        let trimmed = line.trim();
        if trimmed.is_empty() {
            break;
        }
        if let Some((name, val)) = trimmed.split_once(':') {
            if name.eq_ignore_ascii_case("X-Vesper-Token") && !val.trim().is_empty() {
                return Some(val.trim().to_string());
            }
        }
    }
    None
}

pub fn verify_lan_token(expected: &str, supplied: Option<&str>) -> bool {
    if expected.trim().is_empty() {
        return false;
    }
    match supplied {
        Some(tok) => constant_time_eq(
            &tok.trim().to_ascii_uppercase(),
            &expected.trim().to_ascii_uppercase(),
        ),
        None => false,
    }
}

const RECEIVER_HTML: &str = r##"<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1"/>
<title>Vesper Audience Receiver</title>
<style>
  html,body{margin:0;height:100%;background:#0B0E11;color:#F5F2EB;font-family:Georgia,serif;overflow:hidden;transition:background .25s}
  .wrap{display:flex;flex-direction:column;justify-content:center;align-items:center;height:100%;width:100%;padding:6vh 7vw;box-sizing:border-box;text-align:center;transition:opacity .2s}
  .blackout{background:#000!important}
  .blackout .wrap{opacity:0}
  .title{font-family:system-ui,sans-serif;color:#D4A359;letter-spacing:.08em;text-transform:uppercase;font-weight:700;margin-bottom:2.4vh;max-width:90vw;width:100%}
  .body{max-width:90vw;width:100%;white-space:pre-line;word-wrap:break-word;overflow-wrap:break-word}
  .title-slide{font-weight:700;letter-spacing:-.01em}
  .gate{position:fixed;inset:0;background:rgba(5,7,11,.94);display:none;align-items:center;justify-content:center;z-index:20;font-family:system-ui,sans-serif}
  .gate-card{background:#121722;border:1px solid rgba(212,163,89,.35);border-radius:18px;padding:28px 24px;max-width:360px;width:90%;text-align:center}
  .gate-card h2{margin:0 0 8px;color:#F5F2EB;font-size:20px}
  .gate-card p{margin:0 0 16px;color:#94A3B8;font-size:13px;line-height:1.5}
  .gate-card input{width:100%;box-sizing:border-box;padding:12px 14px;border-radius:10px;border:1px solid rgba(255,255,255,.18);background:#090C12;color:#F5F2EB;font-size:18px;letter-spacing:.18em;text-align:center;text-transform:uppercase;margin-bottom:12px}
  .gate-card button{width:100%;padding:12px 16px;border:none;border-radius:10px;background:#D4A359;color:#0B0E11;font-weight:700;font-size:15px;cursor:pointer}
  .gate-err{color:#FCA5A5;font-size:12px;margin-top:8px;min-height:16px}
</style>
</head>
<body>
<div class="gate" id="gate">
  <div class="gate-card">
    <h2>Vesper Receiver Access</h2>
    <p>Enter the 8-character receiver code shown in Worship Present &rarr; Display (or scan the QR code).</p>
    <input id="codeInput" type="text" maxlength="16" placeholder="ACCESS CODE" autocomplete="off"/>
    <button id="codeBtn">Connect Display</button>
    <div class="gate-err" id="gateErr"></div>
  </div>
</div>
<div class="wrap" id="wrap">
  <div id="logoWrap" style="display:none;margin-bottom:20px;"><svg width="112" height="112" viewBox="0 0 108 108" xmlns="http://www.w3.org/2000/svg"><defs><clipPath id="vclip"><rect x="2" y="2" width="104" height="104" rx="24"/></clipPath><linearGradient id="vbg" x1="0" y1="0" x2="108" y2="108" gradientUnits="userSpaceOnUse"><stop offset="0%" stop-color="#050F24"/><stop offset="55%" stop-color="#071530"/><stop offset="100%" stop-color="#020A1B"/></linearGradient><linearGradient id="vbeam" x1="98" y1="6" x2="10" y2="102" gradientUnits="userSpaceOnUse"><stop offset="0%" stop-color="#2756B3" stop-opacity="0.94"/><stop offset="45%" stop-color="#133375" stop-opacity="0.72"/><stop offset="100%" stop-color="#0A204C" stop-opacity="0.55"/></linearGradient><linearGradient id="vl" x1="32" y1="33" x2="56" y2="78" gradientUnits="userSpaceOnUse"><stop offset="0%" stop-color="#FFFFFF"/><stop offset="62%" stop-color="#E6EEFC"/><stop offset="100%" stop-color="#B8CCF0"/></linearGradient><linearGradient id="vr1" x1="79" y1="33" x2="67" y2="51" gradientUnits="userSpaceOnUse"><stop offset="0%" stop-color="#3B82F6"/><stop offset="100%" stop-color="#2563EB"/></linearGradient><linearGradient id="vr2" x1="65" y1="51" x2="57" y2="70" gradientUnits="userSpaceOnUse"><stop offset="0%" stop-color="#2B6DE8"/><stop offset="100%" stop-color="#1A4EC7"/></linearGradient></defs><g clip-path="url(#vclip)"><rect x="0" y="0" width="108" height="108" fill="url(#vbg)"/><path d="M78,0 L108,0 L108,42 L30,108 L0,108 L0,66 Z" fill="url(#vbeam)"/><path d="M24.2,33.1 L36.1,33.1 L60.1,69.6 L54.2,78.4 Z" fill="url(#vl)"/><path d="M61.4,33.1 L73.3,33.1 L67.3,41.9 L55.6,41.9 Z" fill="#FFFFFF"/><path d="M55.6,41.9 L61.4,50.7 L56.9,57.3 L51.1,48.5 Z" fill="#F2F6FF"/><path d="M73.3,33.1 L85.0,33.1 L73.3,50.7 L61.4,50.7 Z" fill="url(#vr1)"/><path d="M61.4,50.7 L67.3,59.8 L60.1,69.6 L54.2,61.0 Z" fill="url(#vr2)"/></g><rect x="2" y="2" width="104" height="104" rx="24" fill="none" stroke="#3B6AC9" stroke-opacity="0.32" stroke-width="1.5"/></svg></div>
  <div id="title" class="title">VESPER</div>
  <div id="body" class="body" style="font-size:38px">Word and worship, in sync.</div>
</div>

<script>
const themes = {
  obsidian: ['#0B0E11','#F5F2EB','#D4A359'],
  cobalt: ['#0C192C','#F2F6FC','#60A5FA'],
  amber: ['#1C140B','#FAF3E6','#E0A84B'],
  forest: ['#0D1F18','#F4F1E8','#C89B3C'],
  parchment: ['#F6F1E7','#16191D','#9E6F24']
};
const fonts = {
  serif: 'Georgia, "Times New Roman", serif',
  sans: 'system-ui, -apple-system, "Segoe UI", Roboto, sans-serif',
  mono: 'ui-monospace, SFMono-Regular, Menlo, monospace'
};
const weights = { normal: '400', medium: '600', bold: '700' };

const urlParams = new URLSearchParams(window.location.search);
let accessToken = (urlParams.get('token') || sessionStorage.getItem('vesper_lan_token') || '').trim().toUpperCase();
if (accessToken) {
  sessionStorage.setItem('vesper_lan_token', accessToken);
}

const gateEl = document.getElementById('gate');
const codeInput = document.getElementById('codeInput');
const codeBtn = document.getElementById('codeBtn');
const gateErr = document.getElementById('gateErr');

function showGate(msg) {
  gateEl.style.display = 'flex';
  gateErr.textContent = msg || '';
}
function hideGate() {
  gateEl.style.display = 'none';
  gateErr.textContent = '';
}

codeBtn.addEventListener('click', () => {
  const val = (codeInput.value || '').trim().toUpperCase();
  if (!val) { gateErr.textContent = 'Please enter the access code.'; return; }
  accessToken = val;
  sessionStorage.setItem('vesper_lan_token', accessToken);
  poll();
});
codeInput.addEventListener('keydown', (e) => { if (e.key === 'Enter') codeBtn.click(); });

let lastSnap = null;
function fitWrap(titleEl, bodyEl, titlePx, bodyPx) {
  const maxH = window.innerHeight * 0.88;
  const maxW = window.innerWidth * 0.90;
  const fits = (mult) => {
    const tPx = Math.max(12, titlePx * mult);
    const bPx = Math.max(14, bodyPx * mult);
    titleEl.style.fontSize = tPx.toFixed(1) + 'px';
    bodyEl.style.fontSize = bPx.toFixed(1) + 'px';
    const totalH = (titleEl.style.display === 'none' ? 0 : titleEl.offsetHeight + 18) + bodyEl.scrollHeight;
    const tooWide = bodyEl.scrollWidth > maxW + 2;
    return totalH <= maxH && !tooWide;
  };
  if (fits(1.0)) return;
  let lo = 0.25, hi = 1.0, best = 0.25;
  for (let i = 0; i < 12; i++) {
    const mid = (lo + hi) * 0.5;
    if (fits(mid)) { best = mid; lo = mid; } else { hi = mid; }
  }
  fits(best);
}

function renderSnapshot(d) {
  const b = document.body;
  const w = document.getElementById('wrap');
  const t = document.getElementById('title');
  const c = document.getElementById('body');
  const logoWrap = document.getElementById('logoWrap');
  const [bg, fg, acc] = themes[d.theme_id] || themes.obsidian;
  const bgUrl = `/api/bg?token=${encodeURIComponent(accessToken)}&t=${d.updated_at_ms || 0}`;
  const vh = Math.max(320, window.innerHeight || 720);
  const scale = Math.min(1.6, Math.max(0.7, (d.scale_percent || 100) / 100));

  if(d.status === 'BLACKOUT'){
    b.classList.add('blackout');
    logoWrap.style.display = 'none';
  } else if(d.status === 'LOGO'){
    b.classList.remove('blackout');
    const hasBg = d.custom_bg_path && d.custom_bg_path.length > 0;
    b.style.background = hasBg
      ? `linear-gradient(rgba(6,9,14,0.52),rgba(6,9,14,0.62)), url('${bgUrl}') center/cover no-repeat`
      : bg;
    b.style.color = fg; t.style.color = acc;
    logoWrap.style.display = 'block';
    w.style.textAlign = 'center';
    t.style.textAlign = 'center';
    t.style.display = 'block';
    t.style.fontSize = Math.round(vh * 0.055) + 'px';
    t.textContent = 'VESPER';
    c.className = 'body';
    c.style.textAlign = 'center';
    c.style.fontFamily = fonts.sans;
    c.style.fontWeight = '400';
    c.style.lineHeight = '1.35';
    c.style.fontSize = Math.round(vh * 0.032) + 'px';
    c.textContent = 'WORSHIP  •  REHEARSE  •  PRESENT';
  } else if(d.status === 'LIVE' && d.slide){
    b.classList.remove('blackout');
    const hasBg = d.custom_bg_path && d.custom_bg_path.length > 0;
    b.style.background = hasBg
      ? `linear-gradient(rgba(6,9,14,0.52),rgba(6,9,14,0.62)), url('${bgUrl}') center/cover no-repeat`
      : bg;
    b.style.color = fg; t.style.color = acc;
    const align = d.text_align || 'center';
    w.style.textAlign = align;
    t.style.textAlign = align;
    c.style.textAlign = align;
    c.style.fontFamily = fonts[d.font_family] || fonts.serif;
    c.style.fontWeight = weights[d.font_weight] || '400';
    c.style.lineHeight = ((d.line_spacing_pct || 135) / 100).toFixed(2);

    const page = (d.slide.pages && d.slide.pages[d.slide.current_page]) || '';
    logoWrap.style.display = 'none';
    const sk = (d.slide.source_kind || '').toUpperCase();
    const isHymn = sk === 'HYMN' || sk === 'SERMON';
    const isSermonSlide = sk === 'SERMON_SLIDE';
    const isTitleSlide = (isHymn && d.slide.current_page === 0) || (isSermonSlide && !page.trim() && (d.slide.title || '').trim());

    if (isTitleSlide) {
      t.style.display = 'none';
      c.className = 'body title-slide';
      c.style.color = acc;
      c.style.fontWeight = '700';
      c.textContent = page.trim() ? page : (d.slide.title || '');
      fitWrap(t, c, Math.round(vh * 0.044 * scale), Math.round(vh * 0.080 * scale));
    } else if (isSermonSlide) {
      const heading = (d.slide.title || '').trim();
      if (heading) {
        t.style.display = 'block';
        t.textContent = heading;
      } else {
        t.style.display = 'none';
      }
      c.className = 'body';
      c.style.color = fg;
      c.textContent = page;
      fitWrap(t, c, Math.round(vh * 0.044 * scale), Math.round(vh * 0.072 * scale));
    } else if (isHymn) {
      t.style.display = 'none';
      c.className = 'body';
      c.style.color = fg;
      c.textContent = page;
      fitWrap(t, c, Math.round(vh * 0.042 * scale), Math.round(vh * 0.076 * scale));
    } else {
      t.style.display = 'block';
      t.textContent = d.slide.title + (d.slide.subtitle ? '  •  ' + d.slide.subtitle : '');
      c.className = 'body';
      c.style.color = fg;
      c.textContent = page;
      fitWrap(t, c, Math.round(vh * 0.042 * scale), Math.round(vh * 0.070 * scale));
    }
  } else {
    b.classList.remove('blackout');
    const hasBg = d.custom_bg_path && d.custom_bg_path.length > 0;
    b.style.background = hasBg
      ? `linear-gradient(rgba(6,9,14,0.52),rgba(6,9,14,0.62)), url('${bgUrl}') center/cover no-repeat`
      : bg;
    b.style.color = fg; t.style.color = acc;
    t.style.display = 'block';
    t.style.fontSize = Math.round(vh * 0.05) + 'px';
    t.textContent = 'VESPER';
    c.className = 'body';
    c.style.color = fg;
    c.style.fontSize = Math.round(vh * 0.04) + 'px';
    c.textContent = 'Standby — Ready for projection';
    logoWrap.style.display = 'none';
  }
}

window.addEventListener('resize', () => { if (lastSnap) renderSnapshot(lastSnap); });

async function poll(){
  if (!accessToken) {
    showGate('');
    return;
  }
  try{
    const r = await fetch('/api/live.json?token=' + encodeURIComponent(accessToken), {cache:'no-store'});
    if (r.status === 401 || r.status === 403) {
      showGate('Invalid or expired access code.');
      return;
    }
    if (!r.ok) return;
    hideGate();
    const d = await r.json();
    lastSnap = d;
    renderSnapshot(d);
  }catch(e){}
}
setInterval(poll, 300);
poll();
</script>
</body>
</html>"##;

pub fn rotate_lan_token(engine: Arc<Mutex<VesperEngine>>) -> String {
    let tok = generate_lan_token();
    if let Ok(mut g) = engine.lock() {
        g.lan_token = tok.clone();
    }
    tok
}

pub fn start_server(engine: Arc<Mutex<VesperEngine>>, port: u16) -> bool {
    if let Ok(mut g) = engine.lock() {
        if g.lan_token.is_empty() {
            g.lan_token = generate_lan_token();
        }
    }
    if SERVER_RUNNING.load(Ordering::SeqCst) {
        return true;
    }
    let Ok(listener) = TcpListener::bind(format!("0.0.0.0:{}", port)) else {
        return false;
    };
    let _ = listener.set_nonblocking(true);
    SERVER_RUNNING.store(true, Ordering::SeqCst);
    if let Ok(mut g) = engine.lock() {
        g.lan_running = true;
        g.lan_port = port;
    }
    thread::spawn(move || {
        let mut bg_cache: Option<(String, Vec<u8>)> = None;
        while SERVER_RUNNING.load(Ordering::SeqCst) {
            match listener.accept() {
                Ok((mut stream, _)) => {
                    let _ = stream.set_read_timeout(Some(Duration::from_millis(600)));
                    let _ = stream.set_write_timeout(Some(Duration::from_secs(3)));
                    let _ = stream.set_nodelay(true);
                    let mut buf = [0u8; 2048];
                    let n = stream.read(&mut buf).unwrap_or(0);
                    let req = String::from_utf8_lossy(&buf[..n]);
                    let first_line = req.lines().next().unwrap_or("");
                    let method = first_line.split_whitespace().next().unwrap_or("");
                    if method != "GET" {
                        let _ = stream.write_all(
                            b"HTTP/1.1 405 Method Not Allowed\r\nContent-Length: 0\r\nConnection: close\r\n\r\n",
                        );
                        continue;
                    }
                    let path_only = first_line
                        .split_whitespace()
                        .nth(1)
                        .unwrap_or("/")
                        .split('?')
                        .next()
                        .unwrap_or("/");
                    let supplied_tok = extract_lan_token(&req);

                    if path_only == "/api/bg" {
                        let auth_and_bg = engine.lock().ok().map(|g| {
                            (
                                verify_lan_token(&g.lan_token, supplied_tok.as_deref()),
                                g.custom_bg_path(),
                            )
                        });
                        match auth_and_bg {
                            Some((true, bg_path)) if !bg_path.is_empty() => {
                                let cache_hit = bg_cache
                                    .as_ref()
                                    .map(|(cached_path, _)| cached_path == &bg_path)
                                    .unwrap_or(false);
                                if !cache_hit {
                                    bg_cache = std::fs::read(&bg_path)
                                        .ok()
                                        .map(|bytes| (bg_path.clone(), bytes));
                                }
                                if let Some((_, ref bytes)) = bg_cache {
                                    let mime = if bg_path.to_lowercase().ends_with(".png") {
                                        "image/png"
                                    } else {
                                        "image/jpeg"
                                    };
                                    let hdr = format!(
                                        "HTTP/1.1 200 OK\r\nContent-Type: {}\r\nCache-Control: no-store\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                                        mime,
                                        bytes.len()
                                    );
                                    let _ = stream.write_all(hdr.as_bytes());
                                    let _ = stream.write_all(bytes);
                                    continue;
                                }
                                let _ = stream.write_all(
                                    b"HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n",
                                );
                            }
                            Some((false, _)) => {
                                let _ = stream.write_all(
                                    b"HTTP/1.1 401 Unauthorized\r\nContent-Length: 0\r\nConnection: close\r\n\r\n",
                                );
                            }
                            _ => {
                                bg_cache = None;
                                let _ = stream.write_all(
                                    b"HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n",
                                );
                            }
                        }
                        continue;
                    }

                    if path_only == "/api/live.json" {
                        let auth_and_json = engine.lock().ok().map(|g| {
                            let ok = verify_lan_token(&g.lan_token, supplied_tok.as_deref());
                            let json = if ok {
                                serde_json::to_string(&g.live_snapshot())
                                    .unwrap_or_else(|_| "{}".into())
                            } else {
                                "{\"error\":\"Unauthorized\"}".into()
                            };
                            (ok, json)
                        });
                        match auth_and_json {
                            Some((true, json)) => {
                                let resp = format!(
                                    "HTTP/1.1 200 OK\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: {}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n{}",
                                    json.len(),
                                    json
                                );
                                let _ = stream.write_all(resp.as_bytes());
                            }
                            _ => {
                                let body = "{\"error\":\"Unauthorized\"}";
                                let resp = format!(
                                    "HTTP/1.1 401 Unauthorized\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: {}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n{}",
                                    body.len(),
                                    body
                                );
                                let _ = stream.write_all(resp.as_bytes());
                            }
                        }
                        let _ = stream.flush();
                        continue;
                    }

                    if path_only == "/" {
                        let resp = format!(
                            "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: {}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n{}",
                            RECEIVER_HTML.len(),
                            RECEIVER_HTML
                        );
                        let _ = stream.write_all(resp.as_bytes());
                    } else {
                        let _ = stream.write_all(
                            b"HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n",
                        );
                    }
                    let _ = stream.flush();
                }
                Err(ref e) if e.kind() == std::io::ErrorKind::WouldBlock => {
                    thread::sleep(Duration::from_millis(60))
                }
                Err(_) => thread::sleep(Duration::from_millis(120)),
            }
        }
        if !SERVER_RUNNING.load(Ordering::SeqCst) {
            if let Ok(mut g) = engine.lock() {
                g.lan_running = false;
            }
        }
    });
    true
}

pub fn stop_server(engine: Arc<Mutex<VesperEngine>>) -> bool {
    SERVER_RUNNING.store(false, Ordering::SeqCst);
    if let Ok(mut g) = engine.lock() {
        g.lan_running = false;
    }
    true
}
