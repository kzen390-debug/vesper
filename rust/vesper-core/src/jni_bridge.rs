use crate::choirsync::{self, ChoirSong, ChoirSyncSession};
use crate::engine::VesperEngine;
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

fn get_engine() -> Arc<Mutex<VesperEngine>> {
    ENGINE.get_or_init(|| Arc::new(Mutex::new(VesperEngine::new(None)))).clone()
}

fn get_choir_session() -> Arc<Mutex<ChoirSyncSession>> {
    CHOIR_SESSION.get_or_init(|| Arc::new(Mutex::new(ChoirSyncSession::default()))).clone()
}

fn get_songs_mirror() -> Arc<Mutex<Vec<ChoirSong>>> {
    CHOIR_SONGS_MIRROR.get_or_init(|| Arc::new(Mutex::new(Vec::new()))).clone()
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
    env.new_string(val).expect("Failed to allocate Java string").into_raw()
}

fn state_json(engine: &Arc<Mutex<VesperEngine>>) -> String {
    sync_songs_mirror(engine);
    if let (Ok(mut eng), Ok(sess)) = (engine.lock(), get_choir_session().lock()) {
        eng.choir_session = sess.clone();
        serde_json::to_string(&eng.ui_state()).unwrap_or_else(|_| "{}".to_string())
    } else {
        "{}".to_string()
    }
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_initEngine(
    mut env: JNIEnv, _c: JClass, data_dir: JString,
) -> jstring {
    let dir = jstr(&mut env, data_dir);
    let path = if dir.trim().is_empty() { None } else { Some(PathBuf::from(dir)) };
    let eng = ENGINE.get_or_init(|| Arc::new(Mutex::new(VesperEngine::new(path.clone()))));
    let json = state_json(eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_getStateJson(
    mut env: JNIEnv, _c: JClass,
) -> jstring {
    let json = state_json(&get_engine());
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_searchScripture(
    mut env: JNIEnv, _c: JClass, query: JString, translation: JString,
) -> jstring {
    let (q, tr) = (jstr(&mut env, query), jstr(&mut env, translation));
    let eng = get_engine();
    let json = eng.lock().ok().and_then(|g| serde_json::to_string(&g.search_scripture(&q, &tr)).ok()).unwrap_or_else(|| "[]".into());
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_setPreview(
    mut env: JNIEnv, _c: JClass, title: JString, subtitle: JString, body: JString, source_kind: JString,
) -> jstring {
    let (t, st, b, sk) = (jstr(&mut env, title), jstr(&mut env, subtitle), jstr(&mut env, body), jstr(&mut env, source_kind));
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() { g.set_preview(t, st, b, sk); }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_publishPreview(
    mut env: JNIEnv, _c: JClass,
) -> jstring {
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() { g.publish_preview(); }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_publishDirect(
    mut env: JNIEnv, _c: JClass, title: JString, subtitle: JString, body: JString, source_kind: JString,
) -> jstring {
    let (t, st, b, sk) = (jstr(&mut env, title), jstr(&mut env, subtitle), jstr(&mut env, body), jstr(&mut env, source_kind));
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() { g.publish_direct(t, st, b, sk); }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_setOutputMode(
    mut env: JNIEnv, _c: JClass, mode: JString,
) -> jstring {
    let m = jstr(&mut env, mode);
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() { g.set_output_mode(&m); }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_setTheme(
    mut env: JNIEnv, _c: JClass, theme_id: JString,
) -> jstring {
    let tid = jstr(&mut env, theme_id);
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() { g.set_theme(tid); }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_setScalePercent(
    mut env: JNIEnv, _c: JClass, scale: jint,
) -> jstring {
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() { g.set_scale_percent(scale.max(70) as u32); }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_stepLivePage(
    mut env: JNIEnv, _c: JClass, delta: jint,
) -> jstring {
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() { g.step_live_page(delta); }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_clearLive(
    mut env: JNIEnv, _c: JClass,
) -> jstring {
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() { g.clear_live(); }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_addServiceItem(
    mut env: JNIEnv, _c: JClass, kind: JString, title: JString, subtitle: JString, body: JString,
) -> jstring {
    let (k, t, st, b) = (jstr(&mut env, kind), jstr(&mut env, title), jstr(&mut env, subtitle), jstr(&mut env, body));
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() { g.add_service_item(k, t, st, b); }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_removeServiceItem(
    mut env: JNIEnv, _c: JClass, id: JString,
) -> jstring {
    let id_s = jstr(&mut env, id);
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() { g.remove_service_item(&id_s); }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_moveServiceItem(
    mut env: JNIEnv, _c: JClass, id: JString, direction: jint,
) -> jstring {
    let id_s = jstr(&mut env, id);
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() { g.move_service_item(&id_s, direction); }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_upsertHymn(
    mut env: JNIEnv, _c: JClass, id: JString, title: JString, author: JString, body: JString,
) -> jstring {
    let (i, t, a, b) = (jstr(&mut env, id), jstr(&mut env, title), jstr(&mut env, author), jstr(&mut env, body));
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() { g.upsert_hymn(i, t, a, b); }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_removeHymn(
    mut env: JNIEnv, _c: JClass, id: JString,
) -> jstring {
    let id_s = jstr(&mut env, id);
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() { g.remove_hymn(&id_s); }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_undoRemoveHymn(
    mut env: JNIEnv, _c: JClass,
) -> jstring {
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() { g.undo_remove_hymn(); }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_saveSermonNote(
    mut env: JNIEnv, _c: JClass, title: JString, body: JString,
) -> jstring {
    let (t, b) = (jstr(&mut env, title), jstr(&mut env, body));
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() { g.save_sermon_note(t, b); }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_upsertChoirSong(
    mut env: JNIEnv, _c: JClass, id: JString, title: JString, key_sig: JString, bpm: jint, yt_url: JString,
) -> jstring {
    let (i, t, k, yt) = (jstr(&mut env, id), jstr(&mut env, title), jstr(&mut env, key_sig), jstr(&mut env, yt_url));
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() { g.upsert_choir_song(i, t, k, bpm.max(40) as u32, yt); }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_addChoirTrack(
    mut env: JNIEnv, _c: JClass, song_id: JString, role: JString, label: JString, local_path: JString, source_url: JString,
) -> jstring {
    let (sid, r, l, lp, su) = (jstr(&mut env, song_id), jstr(&mut env, role), jstr(&mut env, label), jstr(&mut env, local_path), jstr(&mut env, source_url));
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() { g.add_choir_track(&sid, r, l, lp, su); }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_removeChoirTrack(
    mut env: JNIEnv, _c: JClass, song_id: JString, track_id: JString,
) -> jstring {
    let (sid, tid) = (jstr(&mut env, song_id), jstr(&mut env, track_id));
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() { g.remove_choir_track(&sid, &tid); }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_removeChoirSong(
    mut env: JNIEnv, _c: JClass, song_id: JString,
) -> jstring {
    let sid = jstr(&mut env, song_id);
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() { g.remove_choir_song(&sid); }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_setChoirSessionMode(
    mut env: JNIEnv, _c: JClass, mode: JString, host_name: JString,
) -> jstring {
    let (m, hn) = (jstr(&mut env, mode), jstr(&mut env, host_name));
    let eng = get_engine();
    sync_songs_mirror(&eng);
    let sess = get_choir_session();
    if let Ok(mut s) = sess.lock() {
        s.mode = m.to_uppercase();
        if !hn.trim().is_empty() { s.host_name = hn; }
        if !m.eq_ignore_ascii_case("HOST") {
            s.is_playing = false;
        }
    }
    if m.eq_ignore_ascii_case("HOST") {
        choirsync::start_host_services(sess, get_songs_mirror());
    } else {
        choirsync::stop_host_services();
    }
    let json = state_json(&eng);
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_setHostActiveSong(
    mut env: JNIEnv, _c: JClass, song_id: JString, song_title: JString,
) -> jstring {
    let (sid, st) = (jstr(&mut env, song_id), jstr(&mut env, song_title));
    if let Ok(mut s) = get_choir_session().lock() {
        s.active_song_id = sid;
        s.active_song_title = st;
        s.is_playing = false;
        s.start_position_ms = 0;
    }
    let json = state_json(&get_engine());
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_setHostPlayback(
    mut env: JNIEnv, _c: JClass, playing: jboolean, start_at_ms: jlong, pos_ms: jlong,
) -> jstring {
    if let Ok(mut s) = get_choir_session().lock() {
        s.is_playing = playing != 0;
        s.start_at_host_ms = start_at_ms.max(0) as u64;
        s.start_position_ms = pos_ms.max(0) as u64;
    }
    let json = state_json(&get_engine());
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_assignMemberRole(
    mut env: JNIEnv, _c: JClass, member_id: JString, role: JString,
) -> jstring {
    let (mid, r) = (jstr(&mut env, member_id), jstr(&mut env, role));
    if let Ok(mut s) = get_choir_session().lock() {
        if let Some(m) = s.members.iter_mut().find(|m| m.id == mid) {
            m.assigned_role = r;
        }
    }
    let json = state_json(&get_engine());
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_scanChoirHosts(
    mut env: JNIEnv, _c: JClass,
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
    mut env: JNIEnv, _c: JClass, offset_ms: jint,
) -> jstring {
    if let Ok(mut s) = get_choir_session().lock() {
        s.calibration_offset_ms = offset_ms.clamp(-250, 250);
    }
    let json = state_json(&get_engine());
    ret_str(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_startLanServer(
    _env: JNIEnv, _c: JClass, port: jint,
) -> jboolean {
    if lan_server::start_server(get_engine(), port.clamp(1024, 65535) as u16) { 1 } else { 0 }
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_stopLanServer(
    _env: JNIEnv, _c: JClass,
) -> jboolean {
    if lan_server::stop_server(get_engine()) { 1 } else { 0 }
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_isUpdateNewer(
    mut env: JNIEnv, _c: JClass, current: JString, latest: JString,
) -> jboolean {
    let (c, l) = (jstr(&mut env, current), jstr(&mut env, latest));
    if updater::is_newer_version(&c, &l) { 1 } else { 0 }
}
