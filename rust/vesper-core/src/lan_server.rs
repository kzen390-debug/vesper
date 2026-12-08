use crate::engine::VesperEngine;
use std::io::{Read, Write};
use std::net::TcpListener;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::Duration;

static SERVER_RUNNING: AtomicBool = AtomicBool::new(false);

const RECEIVER_HTML: &str = r#"<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1"/>
<title>Vesper Audience Receiver</title>
<style>
  html,body{margin:0;height:100%;background:#0B0E11;color:#F5F2EB;font-family:Georgia,serif;overflow:hidden;transition:background .25s}
  .wrap{display:flex;flex-direction:column;justify-content:center;align-items:center;height:100%;padding:6vh 8vw;box-sizing:border-box;text-align:center;transition:opacity .2s}
  .blackout{background:#000!important}
  .blackout .wrap{opacity:0}
  .title{font-family:system-ui,sans-serif;color:#D4A359;letter-spacing:.12em;text-transform:uppercase;font-size:clamp(15px,2vw,26px);margin-bottom:24px}
  .body{line-height:1.4;max-width:90vw;white-space:pre-line}
  .badge{position:fixed;bottom:14px;right:18px;font-family:monospace;font-size:11px;color:#8D99A8;opacity:.6}
</style>
</head>
<body>
<div class="wrap">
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
async function poll(){
  try{
    const r = await fetch('/api/live.json',{cache:'no-store'});
    const d = await r.json();
    const b = document.body;
    const t = document.getElementById('title');
    const c = document.getElementById('body');
    const badge = document.getElementById('badge');
    const [bg, fg, acc] = themes[d.theme_id] || themes.obsidian;
    if(d.status === 'BLACKOUT'){
      b.classList.add('blackout');
      badge.textContent = 'BLACKOUT';
    } else if(d.status === 'LOGO'){
      b.classList.remove('blackout');
      b.style.background = bg; b.style.color = fg; t.style.color = acc;
      t.textContent = 'VESPER';
      c.style.fontSize = '26px';
      c.textContent = 'WORSHIP  •  REHEARSE  •  PRESENT';
      badge.textContent = 'LOGO';
    } else if(d.status === 'LIVE' && d.slide){
      b.classList.remove('blackout');
      b.style.background = bg; b.style.color = fg; t.style.color = acc;
      const px = Math.round(44 * (d.scale_percent || 100) / 100);
      c.style.fontSize = px + 'px';
      const page = (d.slide.pages && d.slide.pages[d.slide.current_page]) || '';
      t.textContent = d.slide.title + (d.slide.subtitle ? '  •  ' + d.slide.subtitle : '');
      c.textContent = page;
      const total = d.slide.pages ? d.slide.pages.length : 1;
      badge.textContent = 'LIVE ' + (d.slide.current_page + 1) + '/' + total;
    } else {
      b.classList.remove('blackout');
      b.style.background = bg; b.style.color = fg; t.style.color = acc;
      t.textContent = 'VESPER';
      c.style.fontSize = '30px';
      c.textContent = 'Standby — Ready for projection';
      badge.textContent = 'STANDBY';
    }
  }catch(e){}
}
setInterval(poll, 350);
poll();
</script>
</body>
</html>"#;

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
