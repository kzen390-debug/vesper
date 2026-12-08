use crate::engine::VesperEngine;
use std::io::{Read, Write};
use std::net::TcpListener;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::Duration;

static SERVER_RUNNING: AtomicBool = AtomicBool::new(false);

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
  .title{font-family:system-ui,sans-serif;color:#D4A359;letter-spacing:.12em;text-transform:uppercase;font-size:clamp(14px,2.1vw,26px);margin-bottom:20px}
  .body{max-width:88vw;width:100%;white-space:pre-line;word-wrap:break-word;overflow-wrap:break-word}
  .title-slide{font-size:clamp(30px,5.2vw,72px);font-weight:700;letter-spacing:-.01em}
  .badge{position:fixed;bottom:14px;right:18px;font-family:monospace;font-size:11px;color:#8D99A8;opacity:.55}
</style>
</head>
<body>
<div class="wrap" id="wrap">
  <div id="logoWrap" style="display:none;margin-bottom:20px;"><svg width="112" height="112" viewBox="0 0 112 112" xmlns="http://www.w3.org/2000/svg"><defs><linearGradient id="vg" x1="0" y1="0" x2="1" y2="1"><stop offset="0%" stop-color="#1A2639"/><stop offset="100%" stop-color="#0A101B"/></linearGradient></defs><rect x="4" y="4" width="104" height="104" rx="26" fill="url(#vg)" stroke="#D4A359" stroke-width="2.5"/><path d="M30 32 L56 82 L82 32" fill="none" stroke="#F5F2EB" stroke-width="9" stroke-linecap="round" stroke-linejoin="round"/><circle cx="56" cy="34" r="5" fill="#D4A359"/></svg></div>
  <div id="title" class="title">VESPER</div>
  <div id="body" class="body" style="font-size:38px">Word and worship, in sync.</div>
</div>
<div id="badge" class="badge">STANDBY</div>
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

function fitBody(el, basePx) {
  let px = basePx;
  el.style.fontSize = px + 'px';
  const maxH = window.innerHeight * 0.78;
  while (el.scrollHeight > maxH && px > 16) {
    px = Math.max(16, Math.floor(px * 0.92));
    el.style.fontSize = px + 'px';
  }
}

async function poll(){
  try{
    const r = await fetch('/api/live.json',{cache:'no-store'});
    const d = await r.json();
    const b = document.body;
    const w = document.getElementById('wrap');
    const t = document.getElementById('title');
    const c = document.getElementById('body');
    const badge = document.getElementById('badge');
    const logoWrap = document.getElementById('logoWrap');
    const [bg, fg, acc] = themes[d.theme_id] || themes.obsidian;
    if(d.status === 'BLACKOUT'){
      b.classList.add('blackout');
      logoWrap.style.display = 'none';
      badge.textContent = 'BLACKOUT';
    } else if(d.status === 'LOGO'){
      b.classList.remove('blackout');
      const hasBg = d.custom_bg_path && d.custom_bg_path.length > 0;
      if (hasBg && d.status !== 'BLACKOUT') {
        b.style.background = `linear-gradient(rgba(6,9,14,0.52),rgba(6,9,14,0.62)), url('/api/bg?t=${d.updated_at_ms || 0}') center/cover no-repeat`;
      } else {
        b.style.background = bg;
      }
      b.style.color = fg; t.style.color = acc;
      logoWrap.style.display = 'block';
      w.style.textAlign = 'center';
      t.style.display = 'block';
      t.textContent = 'VESPER';
      c.className = 'body';
      c.style.textAlign = 'center';
      c.style.fontFamily = fonts.sans;
      c.style.fontWeight = '400';
      c.style.lineHeight = '1.35';
      c.style.fontSize = '26px';
      c.textContent = 'WORSHIP  •  REHEARSE  •  PRESENT';
      badge.textContent = 'LOGO';
    } else if(d.status === 'LIVE' && d.slide){
      b.classList.remove('blackout');
      const hasBg = d.custom_bg_path && d.custom_bg_path.length > 0;
      if (hasBg && d.status !== 'BLACKOUT') {
        b.style.background = `linear-gradient(rgba(6,9,14,0.52),rgba(6,9,14,0.62)), url('/api/bg?t=${d.updated_at_ms || 0}') center/cover no-repeat`;
      } else {
        b.style.background = bg;
      }
      b.style.color = fg; t.style.color = acc;
      const align = d.text_align || 'center';
      w.style.textAlign = align;
      c.style.textAlign = align;
      c.style.fontFamily = fonts[d.font_family] || fonts.serif;
      c.style.fontWeight = weights[d.font_weight] || '400';
      c.style.lineHeight = ((d.line_spacing_pct || 135) / 100).toFixed(2);

      const page = (d.slide.pages && d.slide.pages[d.slide.current_page]) || '';
      logoWrap.style.display = 'none';
      const sk = (d.slide.source_kind || '').toUpperCase();
      const isHymn = sk === 'HYMN' || sk === 'SERMON';
      const isTitleSlide = isHymn && d.slide.current_page === 0;

      if (isTitleSlide) {
        t.style.display = 'none';
        c.className = 'body title-slide';
        c.style.color = acc;
        c.textContent = page;
        fitBody(c, Math.round(56 * (d.scale_percent || 100) / 100));
      } else if (isHymn) {
        // Lyrics-only slide: no repeated title header!
        t.style.display = 'none';
        c.className = 'body';
        c.style.color = fg;
        c.textContent = page;
        fitBody(c, Math.round(46 * (d.scale_percent || 100) / 100));
      } else {
        // Scripture slide
        t.style.display = 'block';
        t.textContent = d.slide.title + (d.slide.subtitle ? '  •  ' + d.slide.subtitle : '');
        c.className = 'body';
        c.style.color = fg;
        c.textContent = page;
        fitBody(c, Math.round(42 * (d.scale_percent || 100) / 100));
      }
      const total = d.slide.pages ? d.slide.pages.length : 1;
      badge.textContent = 'LIVE ' + (d.slide.current_page + 1) + '/' + total;
    } else {
      b.classList.remove('blackout');
      const hasBg = d.custom_bg_path && d.custom_bg_path.length > 0;
      if (hasBg && d.status !== 'BLACKOUT') {
        b.style.background = `linear-gradient(rgba(6,9,14,0.52),rgba(6,9,14,0.62)), url('/api/bg?t=${d.updated_at_ms || 0}') center/cover no-repeat`;
      } else {
        b.style.background = bg;
      }
      b.style.color = fg; t.style.color = acc;
      t.style.display = 'block';
      t.textContent = 'VESPER';
      c.className = 'body';
      c.style.color = fg;
      c.style.fontSize = '30px';
      c.textContent = 'Standby — Ready for projection';
      logoWrap.style.display = 'none';
      badge.textContent = 'STANDBY';
    }
  }catch(e){}
}
setInterval(poll, 300);
poll();
</script>
</body>
</html>"##;

pub fn start_server(engine: Arc<Mutex<VesperEngine>>, port: u16) -> bool {
    if SERVER_RUNNING.load(Ordering::SeqCst) { return true; }
    let Ok(listener) = TcpListener::bind(format!("0.0.0.0:{}", port)) else { return false };
    let _ = listener.set_nonblocking(true);
    SERVER_RUNNING.store(true, Ordering::SeqCst);
    if let Ok(mut g) = engine.lock() {
        g.lan_running = true;
        g.lan_port = port;
    }
    thread::spawn(move || {
        while SERVER_RUNNING.load(Ordering::SeqCst) {
            match listener.accept() {
                Ok((mut stream, _)) => {
                    let _ = stream.set_read_timeout(Some(Duration::from_millis(500)));
                    let mut buf = [0u8; 1024];
                    let n = stream.read(&mut buf).unwrap_or(0);
                    let req = String::from_utf8_lossy(&buf[..n]);
                    if req.starts_with("GET /api/bg") {
                        let bg_path = engine.lock().map(|g| g.custom_bg_path()).unwrap_or_default();
                        if !bg_path.is_empty() {
                            if let Ok(bytes) = std::fs::read(&bg_path) {
                                let mime = if bg_path.to_lowercase().ends_with(".png") { "image/png" } else { "image/jpeg" };
                                let hdr = format!("HTTP/1.1 200 OK\r\nContent-Type: {}\r\nCache-Control: no-store\r\nContent-Length: {}\r\nConnection: close\r\n\r\n", mime, bytes.len());
                                let _ = stream.write_all(hdr.as_bytes());
                                let _ = stream.write_all(&bytes);
                                continue;
                            }
                        }
                        let _ = stream.write_all(b"HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
                        continue;
                    }
                    let (ct, body) = if req.starts_with("GET /api/live.json") {
                        let json = engine.lock().ok().and_then(|g| serde_json::to_string(&g.live_snapshot()).ok()).unwrap_or_else(|| "{}".into());
                        ("application/json; charset=utf-8", json)
                    } else {
                        ("text/html; charset=utf-8", RECEIVER_HTML.to_string())
                    };
                    let resp = format!("HTTP/1.1 200 OK\r\nContent-Type: {}\r\nContent-Length: {}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n{}", ct, body.len(), body);
                    let _ = stream.write_all(resp.as_bytes());
                    let _ = stream.flush();
                }
                Err(ref e) if e.kind() == std::io::ErrorKind::WouldBlock => thread::sleep(Duration::from_millis(60)),
                Err(_) => thread::sleep(Duration::from_millis(120)),
            }
        }
        if let Ok(mut g) = engine.lock() { g.lan_running = false; }
    });
    true
}

pub fn stop_server(engine: Arc<Mutex<VesperEngine>>) -> bool {
    SERVER_RUNNING.store(false, Ordering::SeqCst);
    if let Ok(mut g) = engine.lock() { g.lan_running = false; }
    true
}
