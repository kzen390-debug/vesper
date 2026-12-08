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
<title>Vesper LAN Receiver</title>
<style>
  html,body{margin:0;height:100%;background:#0B1A15;color:#F6F1E7;font-family:Georgia,serif;overflow:hidden}
  .wrap{display:flex;flex-direction:column;justify-content:center;align-items:center;height:100%;padding:6vh 8vw;box-sizing:border-box;text-align:center;transition:opacity .2s}
  .blackout{background:#000!important}
  .blackout .wrap{opacity:0}
  .title{font-family:system-ui,sans-serif;color:#C89B3C;letter-spacing:.08em;text-transform:uppercase;font-size:clamp(16px,2.2vw,28px);margin-bottom:24px}
  .body{line-height:1.38;max-width:92vw;white-space:pre-line}
  .badge{position:fixed;bottom:14px;right:18px;font-family:monospace;font-size:12px;color:#8BA89E;opacity:.65}
</style>
</head>
<body>
<div class="wrap">
  <div id="title" class="title">VESPER</div>
  <div id="body" class="body" style="font-size:44px">Standby — Ready for projection</div>
</div>
<div id="badge" class="badge">VESPER LAN RECEIVER</div>
<script>
async function poll(){
  try{
    const r = await fetch('/api/live.json',{cache:'no-store'});
    const d = await r.json();
    const b = document.body;
    const t = document.getElementById('title');
    const c = document.getElementById('body');
    const badge = document.getElementById('badge');
    if(d.status === 'BLACKOUT'){
      b.classList.add('blackout');
      badge.textContent = 'BLACKOUT';
    } else if(d.status === 'LIVE' && d.slide){
      b.classList.remove('blackout');
      const px = Math.round(44 * (d.scale_percent || 100) / 100);
      c.style.fontSize = px + 'px';
      const page = (d.slide.pages && d.slide.pages[d.slide.current_page]) || '';
      t.textContent = d.slide.title + (d.slide.subtitle ? '  •  ' + d.slide.subtitle : '');
      c.textContent = page;
      const total = d.slide.pages ? d.slide.pages.length : 1;
      badge.textContent = 'LIVE  ' + (d.slide.current_page + 1) + '/' + total;
    } else {
      b.classList.remove('blackout');
      t.textContent = 'VESPER';
      c.style.fontSize = '34px';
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
    if SERVER_RUNNING.load(Ordering::SeqCst) {
        return true;
    }
    let addr = format!("0.0.0.0:{}", port);
    let listener = match TcpListener::bind(&addr) {
        Ok(l) => l,
        Err(_) => return false,
    };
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
                    let (content_type, body) = if req.starts_with("GET /api/live.json") {
                        let json = engine
                            .lock()
                            .ok()
                            .and_then(|g| serde_json::to_string(&g.live_snapshot()).ok())
                            .unwrap_or_else(|| "{}".to_string());
                        ("application/json; charset=utf-8", json)
                    } else {
                        ("text/html; charset=utf-8", RECEIVER_HTML.to_string())
                    };
                    let resp = format!(
                        "HTTP/1.1 200 OK
Content-Type: {}
Content-Length: {}
Cache-Control: no-store
Connection: close

{}",
                        content_type,
                        body.len(),
                        body
                    );
                    let _ = stream.write_all(resp.as_bytes());
                    let _ = stream.flush();
                }
                Err(ref e) if e.kind() == std::io::ErrorKind::WouldBlock => {
                    thread::sleep(Duration::from_millis(60));
                }
                Err(_) => {
                    thread::sleep(Duration::from_millis(120));
                }
            }
        }
        if let Ok(mut g) = engine.lock() {
            g.lan_running = false;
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
