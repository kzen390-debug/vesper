use crate::choirsync::{self, ChoirSong, ChoirSyncSession, MemberReadiness};
use crate::engine::VesperEngine;
use crate::ingest::{self, CachedYouTubeResolver, IngestSource};
use crate::lan_server;
use crate::updater;
use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jint, jlong, jstring};
use jni::JNIEnv;
use std::path::PathBuf;
use std::sync::{Arc, Mutex, OnceLock};

static ENGINE: OnceLock<Arc<Mutex<VesperEngine>>> = OnceLock::new();
static CHOIR_SESSION: OnceLock<Arc<Mutex<ChoirSyncSession>>> = OnceLock::new();
static CHOIR_SONGS_MIRROR: OnceLock<Arc<Mutex<Vec<ChoirSong>>>> = OnceLock::new();
static TOKIO_RT: OnceLock<tokio::runtime::Runtime> = OnceLock::new();
static YT_RESOLVER: OnceLock<Arc<CachedYouTubeResolver>> = OnceLock::new();

#[derive(Default, Clone, serde::Serialize)]
struct IngestJobStatus {
    running: bool,
    stage: String,
    bytes_done: u64,
    bytes_total: u64,
    error: String,
    completed_title: String,
}
static INGEST_STATUS: OnceLock<Arc<Mutex<IngestJobStatus>>> = OnceLock::new();
static INGEST_CANCEL: OnceLock<Arc<std::sync::atomic::AtomicBool>> = OnceLock::new();

fn get_rt() -> &'static tokio::runtime::Runtime {
    TOKIO_RT.get_or_init(|| tokio::runtime::Runtime::new().expect("tokio runtime"))
}
fn get_resolver() -> Arc<CachedYouTubeResolver> {
    YT_RESOLVER
        .get_or_init(|| {
            Arc::new(CachedYouTubeResolver::with_cobalt_instance(
                "https://api.cobalt.tools/".into(),
            ))
        })
        .clone()
}
fn get_ingest_status() -> Arc<Mutex<IngestJobStatus>> {
    INGEST_STATUS
        .get_or_init(|| Arc::new(Mutex::new(IngestJobStatus::default())))
        .clone()
}
fn get_ingest_cancel() -> Arc<std::sync::atomic::AtomicBool> {
    INGEST_CANCEL
        .get_or_init(|| Arc::new(std::sync::atomic::AtomicBool::new(false)))
        .clone()
}

fn get_engine() -> Arc<Mutex<VesperEngine>> {
    ENGINE
        .get_or_init(|| Arc::new(Mutex::new(VesperEngine::new(None))))
        .clone()
}

fn get_choir_session() -> Arc<Mutex<ChoirSyncSession>> {
    CHOIR_SESSION
        .get_or_init(|| Arc::new(Mutex::new(ChoirSyncSession::default())))
        .clone()
}

fn get_songs_mirror() -> Arc<Mutex<Vec<ChoirSong>>> {
    CHOIR_SONGS_MIRROR
        .get_or_init(|| Arc::new(Mutex::new(Vec::new())))
        .clone()
}

fn sync_songs_mirror(engine: &Arc<Mutex<VesperEngine>>) {
    if let (Ok(eng), Ok(mut mirror)) = (engine.lock(), get_songs_mirror().lock()) {
        *mirror = eng.choir_songs_clone();
    }
}

fn jstr(env: &mut JNIEnv, s: JString) -> String {
    env.get_string(&s).map(|v| v.into()).unwrap_or_default()
}

fn ret_str(env: &mut JNIEnv, val: &str) -> jstring {
    env.new_string(val)
        .expect("Failed to allocate Java string")
        .into_raw()
}

fn state_json(engine: &Arc<Mutex<VesperEngine>>) -> String {
    sync_songs_mirror(engine);
    if let (Ok(mut eng), Ok(mut sess)) = (engine.lock(), get_choir_session().lock()) {
        choirsync::maintain_host_session(&mut sess, choirsync::now_ms());
        sess.manifest_rev = sess.manifest_rev.max(eng.manifest_rev);
        eng.manifest_rev = sess.manifest_rev;
        eng.choir_session = sess.clone();
        serde_json::to_string(&eng.ui_state()).unwrap_or_else(|_| "{}".to_string())
    } else {
        "{}".to_string()
    }
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_initEngine(
    mut env: JNIEnv,
    _c: JClass,
    data_dir: JString,
) -> jstring {
    let dir = jstr(&mut env, data_dir);
    let path = if dir.trim().is_empty() {
        None
    } else {
        Some(PathBuf::from(dir))
    };
    let eng = ENGINE.get_or_init(|| Arc::new(Mutex::new(VesperEngine::new(path.clone()))));
    let json = state_json(eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_getStateJson(
    mut env: JNIEnv,
    _c: JClass,
) -> jstring {
    let json = state_json(&get_engine());
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_searchScripture(
    mut env: JNIEnv,
    _c: JClass,
    query: JString,
    translation: JString,
) -> jstring {
    let (q, tr) = (jstr(&mut env, query), jstr(&mut env, translation));
    let eng = get_engine();
    let json = eng
        .lock()
        .ok()
        .and_then(|g| serde_json::to_string(&g.search_scripture(&q, &tr)).ok())
        .unwrap_or_else(|| "[]".into());
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_setPreview(
    mut env: JNIEnv,
    _c: JClass,
    title: JString,
    subtitle: JString,
    body: JString,
    source_kind: JString,
) -> jstring {
    let (t, st, b, sk) = (
        jstr(&mut env, title),
        jstr(&mut env, subtitle),
        jstr(&mut env, body),
        jstr(&mut env, source_kind),
    );
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.set_preview(t, st, b, sk);
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_publishPreview(
    mut env: JNIEnv,
    _c: JClass,
) -> jstring {
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.publish_preview();
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_publishDirect(
    mut env: JNIEnv,
    _c: JClass,
    title: JString,
    subtitle: JString,
    body: JString,
    source_kind: JString,
) -> jstring {
    let (t, st, b, sk) = (
        jstr(&mut env, title),
        jstr(&mut env, subtitle),
        jstr(&mut env, body),
        jstr(&mut env, source_kind),
    );
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.publish_direct(t, st, b, sk);
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_setOutputMode(
    mut env: JNIEnv,
    _c: JClass,
    mode: JString,
) -> jstring {
    let m = jstr(&mut env, mode);
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.set_output_mode(&m);
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_setTheme(
    mut env: JNIEnv,
    _c: JClass,
    theme_id: JString,
) -> jstring {
    let tid = jstr(&mut env, theme_id);
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.set_theme(tid);
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_setScalePercent(
    mut env: JNIEnv,
    _c: JClass,
    scale: jint,
) -> jstring {
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.set_scale_percent(scale.max(70) as u32);
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_stepLivePage(
    mut env: JNIEnv,
    _c: JClass,
    delta: jint,
) -> jstring {
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.step_live_page(delta);
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_clearLive(
    mut env: JNIEnv,
    _c: JClass,
) -> jstring {
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.clear_live();
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_addServiceItem(
    mut env: JNIEnv,
    _c: JClass,
    kind: JString,
    title: JString,
    subtitle: JString,
    body: JString,
) -> jstring {
    let (k, t, st, b) = (
        jstr(&mut env, kind),
        jstr(&mut env, title),
        jstr(&mut env, subtitle),
        jstr(&mut env, body),
    );
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.add_service_item(k, t, st, b);
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_removeServiceItem(
    mut env: JNIEnv,
    _c: JClass,
    id: JString,
) -> jstring {
    let id_s = jstr(&mut env, id);
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.remove_service_item(&id_s);
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_moveServiceItem(
    mut env: JNIEnv,
    _c: JClass,
    id: JString,
    direction: jint,
) -> jstring {
    let id_s = jstr(&mut env, id);
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.move_service_item(&id_s, direction);
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_upsertHymn(
    mut env: JNIEnv,
    _c: JClass,
    id: JString,
    title: JString,
    author: JString,
    body: JString,
) -> jstring {
    let (i, t, a, b) = (
        jstr(&mut env, id),
        jstr(&mut env, title),
        jstr(&mut env, author),
        jstr(&mut env, body),
    );
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.upsert_hymn(i, t, a, b);
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_removeHymn(
    mut env: JNIEnv,
    _c: JClass,
    id: JString,
) -> jstring {
    let id_s = jstr(&mut env, id);
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.remove_hymn(&id_s);
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_undoRemoveHymn(
    mut env: JNIEnv,
    _c: JClass,
) -> jstring {
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.undo_remove_hymn();
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_saveSermonNote(
    mut env: JNIEnv,
    _c: JClass,
    title: JString,
    body: JString,
) -> jstring {
    let (t, b) = (jstr(&mut env, title), jstr(&mut env, body));
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.save_sermon_note(t, b);
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_upsertChoirSong(
    mut env: JNIEnv,
    _c: JClass,
    id: JString,
    title: JString,
    key_sig: JString,
    bpm: jint,
    yt_url: JString,
) -> jstring {
    let (i, t, k, yt) = (
        jstr(&mut env, id),
        jstr(&mut env, title),
        jstr(&mut env, key_sig),
        jstr(&mut env, yt_url),
    );
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.upsert_choir_song(i, t, k, bpm.max(40) as u32, yt);
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_addChoirTrack(
    mut env: JNIEnv,
    _c: JClass,
    song_id: JString,
    role: JString,
    label: JString,
    local_path: JString,
    source_url: JString,
) -> jstring {
    let (sid, r, l, lp, su) = (
        jstr(&mut env, song_id),
        jstr(&mut env, role),
        jstr(&mut env, label),
        jstr(&mut env, local_path),
        jstr(&mut env, source_url),
    );
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.add_choir_track(&sid, r, l, lp, su);
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_removeChoirTrack(
    mut env: JNIEnv,
    _c: JClass,
    song_id: JString,
    track_id: JString,
) -> jstring {
    let (sid, tid) = (jstr(&mut env, song_id), jstr(&mut env, track_id));
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.remove_choir_track(&sid, &tid);
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_removeChoirSong(
    mut env: JNIEnv,
    _c: JClass,
    song_id: JString,
) -> jstring {
    let sid = jstr(&mut env, song_id);
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.remove_choir_song(&sid);
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_setChoirSessionMode(
    mut env: JNIEnv,
    _c: JClass,
    mode: JString,
    host_name: JString,
) -> jstring {
    let (m, hn) = (jstr(&mut env, mode), jstr(&mut env, host_name));
    let eng = get_engine();
    sync_songs_mirror(&eng);
    let sess = get_choir_session();
    if let Ok(mut s) = sess.lock() {
        s.mode = m.to_uppercase();
        if !hn.trim().is_empty() {
            s.host_name = hn;
        }
        if !m.eq_ignore_ascii_case("HOST") {
            s.is_playing = false;
        }
    }
    if m.eq_ignore_ascii_case("HOST") {
        if let Ok(mut s) = sess.lock() {
            choirsync::ensure_pairing_code(&mut s, choirsync::now_ms());
        }
        choirsync::start_host_services(sess, get_songs_mirror());
    } else {
        choirsync::stop_host_services();
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_setHostActiveSong(
    mut env: JNIEnv,
    _c: JClass,
    song_id: JString,
    song_title: JString,
) -> jstring {
    let (sid, st) = (jstr(&mut env, song_id), jstr(&mut env, song_title));
    if let Ok(mut s) = get_choir_session().lock() {
        s.active_song_id = sid;
        s.active_song_title = st;
        s.is_playing = false;
        s.start_at_host_ms = 0;
        s.start_position_ms = 0;
        s.part_offsets_ms.clear();
        s.manifest_rev = s.manifest_rev.saturating_add(1);
        s.sync_seq = s.sync_seq.saturating_add(1);
        for m in &mut s.members {
            m.readiness = MemberReadiness::Assigned;
        }
    }
    let json = state_json(&get_engine());
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_setHostPlayback(
    mut env: JNIEnv,
    _c: JClass,
    playing: jboolean,
    start_at_ms: jlong,
    pos_ms: jlong,
) -> jstring {
    if let Ok(mut s) = get_choir_session().lock() {
        let now_playing = playing != 0;
        let new_start = start_at_ms.max(0) as u64;
        let new_pos = pos_ms.max(0) as u64;
        let prev_origin = s.start_at_host_ms as i128 - s.start_position_ms as i128;
        let new_origin = new_start as i128 - new_pos as i128;
        let jumped = now_playing && s.is_playing && (new_origin - prev_origin).abs() > 180;
        if now_playing != s.is_playing || jumped {
            s.sync_seq = s.sync_seq.saturating_add(1);
        }
        s.is_playing = now_playing;
        s.start_at_host_ms = new_start;
        s.start_position_ms = new_pos;
    }
    let json = state_json(&get_engine());
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_assignMemberRole(
    mut env: JNIEnv,
    _c: JClass,
    member_id: JString,
    role: JString,
) -> jstring {
    let (mid, r) = (jstr(&mut env, member_id), jstr(&mut env, role));
    if let Ok(mut s) = get_choir_session().lock() {
        if let Some(m) = s.members.iter_mut().find(|m| m.id == mid) {
            m.assigned_role = r;
            m.readiness = MemberReadiness::Assigned;
            s.manifest_rev += 1;
        }
    }
    let json = state_json(&get_engine());
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_scanChoirHosts(
    mut env: JNIEnv,
    _c: JClass,
) -> jstring {
    let hosts = choirsync::probe_lan_hosts_once();
    if let Ok(mut s) = get_choir_session().lock() {
        s.discovered_hosts = hosts;
    }
    let json = state_json(&get_engine());
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_setCalibrationOffset(
    mut env: JNIEnv,
    _c: JClass,
    offset_ms: jint,
) -> jstring {
    if let Ok(mut s) = get_choir_session().lock() {
        s.calibration_offset_ms = offset_ms.clamp(-250, 250);
    }
    let json = state_json(&get_engine());
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_setChoirEq(
    mut env: JNIEnv,
    _c: JClass,
    enabled: jboolean,
    preset: JString,
    bands_csv: JString,
) -> jstring {
    let preset_s = jstr(&mut env, preset);
    let bands_s = jstr(&mut env, bands_csv);
    let parsed_bands: Vec<f32> = bands_s
        .split(',')
        .filter_map(|part| part.trim().parse::<f32>().ok())
        .map(|v| v.clamp(-1.0, 1.0))
        .take(5)
        .collect();
    if let Ok(mut s) = get_choir_session().lock() {
        s.eq_enabled = enabled != 0;
        if !preset_s.trim().is_empty() {
            s.eq_preset = preset_s.trim().to_string();
        }
        if parsed_bands.len() == 5 {
            s.eq_bands = parsed_bands;
        }
        s.manifest_rev = s.manifest_rev.saturating_add(1);
    }
    let json = state_json(&get_engine());
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_setChoirPartOffsets(
    mut env: JNIEnv,
    _c: JClass,
    offsets_json: JString,
) -> jstring {
    let raw = jstr(&mut env, offsets_json);
    let parsed: std::collections::BTreeMap<String, i64> =
        serde_json::from_str(&raw).unwrap_or_default();
    if let Ok(mut s) = get_choir_session().lock() {
        s.part_offsets_ms = parsed
            .into_iter()
            .map(|(k, v)| (k, v.clamp(0, 60_000)))
            .collect();
        s.manifest_rev = s.manifest_rev.saturating_add(1);
        s.sync_seq = s.sync_seq.saturating_add(1);
    }
    let json = state_json(&get_engine());
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_startLanServer(
    _env: JNIEnv,
    _c: JClass,
    port: jint,
) -> jboolean {
    if lan_server::start_server(get_engine(), port.clamp(1024, 65535) as u16) {
        1
    } else {
        0
    }
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_stopLanServer(
    _env: JNIEnv,
    _c: JClass,
) -> jboolean {
    if lan_server::stop_server(get_engine()) {
        1
    } else {
        0
    }
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_isUpdateNewer(
    mut env: JNIEnv,
    _c: JClass,
    current: JString,
    latest: JString,
) -> jboolean {
    let (c, l) = (jstr(&mut env, current), jstr(&mut env, latest));
    if updater::is_newer_version(&c, &l) {
        1
    } else {
        0
    }
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_startYouTubeIngest(
    mut env: JNIEnv,
    _c: JClass,
    song_id: JString,
    role: JString,
    yt_url: JString,
) -> jboolean {
    let (sid, r, url) = (
        jstr(&mut env, song_id),
        jstr(&mut env, role),
        jstr(&mut env, yt_url),
    );
    let eng = get_engine();
    let cache_dir = eng
        .lock()
        .ok()
        .and_then(|g| g.data_dir_path())
        .unwrap_or_else(std::env::temp_dir);
    let cancel = get_ingest_cancel();
    cancel.store(false, std::sync::atomic::Ordering::SeqCst);
    let status = get_ingest_status();
    if let Ok(mut st) = status.lock() {
        *st = IngestJobStatus {
            running: true,
            stage: "Resolving".into(),
            ..Default::default()
        };
    }

    let (tx, mut rx) = tokio::sync::mpsc::channel::<ingest::IngestProgress>(16);
    let status_prog = status.clone();
    get_rt().spawn(async move {
        while let Some(p) = rx.recv().await {
            if let Ok(mut st) = status_prog.lock() {
                st.stage = p.stage;
                st.bytes_done = p.bytes_done;
                st.bytes_total = p.bytes_total.unwrap_or(0);
            }
        }
    });

    let resolver = get_resolver();
    let sess_arc = get_choir_session();
    get_rt().spawn(async move {
        let res = ingest::ingest(
            IngestSource::YouTube(url.clone()),
            &sid,
            &r,
            Some(tx),
            cancel,
            &cache_dir,
            &resolver,
        )
        .await;
        match res {
            Ok(tr) => {
                if let Ok(mut g) = eng.lock() {
                    g.add_choir_track_full(
                        &sid,
                        r,
                        tr.title.clone(),
                        tr.local_path,
                        url,
                        tr.sha256,
                        tr.duration_ms,
                        tr.source_label,
                    );
                }
                if let Ok(mut s) = sess_arc.lock() {
                    s.manifest_rev += 1;
                    s.fresh_track_distributed = !tr.reused_cached;
                }
                if let Ok(mut st) = status.lock() {
                    st.running = false;
                    st.stage = "Done".into();
                    st.completed_title = tr.title;
                }
            }
            Err(e) => {
                if let Ok(mut st) = status.lock() {
                    st.running = false;
                    st.stage = "Error".into();
                    st.error = e.to_string();
                }
            }
        }
    });
    1
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_cancelIngest(
    _env: JNIEnv,
    _c: JClass,
) {
    get_ingest_cancel().store(true, std::sync::atomic::Ordering::SeqCst);
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_getIngestStatusJson(
    mut env: JNIEnv,
    _c: JClass,
) -> jstring {
    let json = get_ingest_status()
        .lock()
        .ok()
        .and_then(|s| serde_json::to_string(&*s).ok())
        .unwrap_or_else(|| "{}".into());
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_setPresentationStyle(
    mut env: JNIEnv,
    _c: JClass,
    font_family: JString,
    font_weight: JString,
    text_align: JString,
    line_spacing_pct: jint,
) -> jstring {
    let ff = jstr(&mut env, font_family);
    let fw = jstr(&mut env, font_weight);
    let ta = jstr(&mut env, text_align);
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.set_presentation_style(ff, fw, ta, line_spacing_pct.max(105) as u32);
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_setChoirSongLyrics(
    mut env: JNIEnv,
    _c: JClass,
    song_id: JString,
    lyrics: JString,
) -> jstring {
    let sid = jstr(&mut env, song_id);
    let lyr = jstr(&mut env, lyrics);
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.set_choir_song_lyrics(&sid, lyr);
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_setCustomBgPath(
    mut env: JNIEnv,
    _c: JClass,
    path: JString,
) -> jstring {
    let p = jstr(&mut env, path);
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.set_custom_bg_path(p);
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_approveChoirMember(
    mut env: JNIEnv,
    _c: JClass,
    member_id: JString,
) -> jstring {
    let mid = jstr(&mut env, member_id);
    if let Ok(mut s) = get_choir_session().lock() {
        choirsync::approve_member(&mut s, &mid);
    }
    let json = state_json(&get_engine());
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_removeChoirMember(
    mut env: JNIEnv,
    _c: JClass,
    member_id: JString,
) -> jstring {
    let mid = jstr(&mut env, member_id);
    if let Ok(mut s) = get_choir_session().lock() {
        choirsync::remove_member(&mut s, &mid);
    }
    let json = state_json(&get_engine());
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_rotateChoirPairingCode(
    mut env: JNIEnv,
    _c: JClass,
) -> jstring {
    if let Ok(mut s) = get_choir_session().lock() {
        choirsync::rotate_pairing_code(&mut s, choirsync::now_ms());
    }
    let json = state_json(&get_engine());
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_rotateLanToken(
    mut env: JNIEnv,
    _c: JClass,
) -> jstring {
    let eng = get_engine();
    lan_server::rotate_lan_token(eng.clone());
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}
