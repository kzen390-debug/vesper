use crate::engine::VesperEngine;
use crate::lan_server;
use crate::updater;
use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jint, jstring};
use jni::JNIEnv;
use std::path::PathBuf;
use std::sync::{Arc, Mutex, OnceLock};

static ENGINE: OnceLock<Arc<Mutex<VesperEngine>>> = OnceLock::new();

fn get_engine() -> Arc<Mutex<VesperEngine>> {
    ENGINE
        .get_or_init(|| Arc::new(Mutex::new(VesperEngine::new(None))))
        .clone()
}

fn jstr_to_string(env: &mut JNIEnv, s: JString) -> String {
    env.get_string(&s).map(|v| v.into()).unwrap_or_default()
}

fn to_jstring(env: &mut JNIEnv, val: &str) -> jstring {
    env.new_string(val)
        .expect("Failed to allocate Java string")
        .into_raw()
}

fn state_json(engine: &Arc<Mutex<VesperEngine>>) -> String {
    engine
        .lock()
        .ok()
        .and_then(|g| serde_json::to_string(&g.ui_state()).ok())
        .unwrap_or_else(|| "{}".to_string())
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_initEngine(
    mut env: JNIEnv,
    _class: JClass,
    data_dir: JString,
) -> jstring {
    let dir = jstr_to_string(&mut env, data_dir);
    let path = if dir.trim().is_empty() {
        None
    } else {
        Some(PathBuf::from(dir))
    };
    let eng = ENGINE.get_or_init(|| Arc::new(Mutex::new(VesperEngine::new(path.clone()))));
    let json = state_json(eng);
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_getStateJson(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let eng = get_engine();
    let json = state_json(&eng);
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_searchScripture(
    mut env: JNIEnv,
    _class: JClass,
    query: JString,
    translation: JString,
) -> jstring {
    let q = jstr_to_string(&mut env, query);
    let tr = jstr_to_string(&mut env, translation);
    let eng = get_engine();
    let json = eng
        .lock()
        .ok()
        .and_then(|g| serde_json::to_string(&g.search_scripture(&q, &tr)).ok())
        .unwrap_or_else(|| "[]".to_string());
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_setPreview(
    mut env: JNIEnv,
    _class: JClass,
    title: JString,
    subtitle: JString,
    body: JString,
    source_kind: JString,
) -> jstring {
    let t = jstr_to_string(&mut env, title);
    let st = jstr_to_string(&mut env, subtitle);
    let b = jstr_to_string(&mut env, body);
    let sk = jstr_to_string(&mut env, source_kind);
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.set_preview(t, st, b, sk);
    }
    let json = state_json(&eng);
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_publishPreview(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.publish_preview();
    }
    let json = state_json(&eng);
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_publishDirect(
    mut env: JNIEnv,
    _class: JClass,
    title: JString,
    subtitle: JString,
    body: JString,
    source_kind: JString,
) -> jstring {
    let t = jstr_to_string(&mut env, title);
    let st = jstr_to_string(&mut env, subtitle);
    let b = jstr_to_string(&mut env, body);
    let sk = jstr_to_string(&mut env, source_kind);
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.publish_direct(t, st, b, sk);
    }
    let json = state_json(&eng);
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_setScalePercent(
    mut env: JNIEnv,
    _class: JClass,
    scale: jint,
) -> jstring {
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.set_scale_percent(scale.max(70) as u32);
    }
    let json = state_json(&eng);
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_stepLivePage(
    mut env: JNIEnv,
    _class: JClass,
    delta: jint,
) -> jstring {
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.step_live_page(delta);
    }
    let json = state_json(&eng);
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_toggleBlackout(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.toggle_blackout();
    }
    let json = state_json(&eng);
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_clearLive(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.clear_live();
    }
    let json = state_json(&eng);
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_addServiceItem(
    mut env: JNIEnv,
    _class: JClass,
    kind: JString,
    title: JString,
    subtitle: JString,
    body: JString,
) -> jstring {
    let k = jstr_to_string(&mut env, kind);
    let t = jstr_to_string(&mut env, title);
    let st = jstr_to_string(&mut env, subtitle);
    let b = jstr_to_string(&mut env, body);
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.add_service_item(k, t, st, b);
    }
    let json = state_json(&eng);
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_removeServiceItem(
    mut env: JNIEnv,
    _class: JClass,
    id: JString,
) -> jstring {
    let id_s = jstr_to_string(&mut env, id);
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.remove_service_item(&id_s);
    }
    let json = state_json(&eng);
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_moveServiceItem(
    mut env: JNIEnv,
    _class: JClass,
    id: JString,
    direction: jint,
) -> jstring {
    let id_s = jstr_to_string(&mut env, id);
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.move_service_item(&id_s, direction);
    }
    let json = state_json(&eng);
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_upsertHymn(
    mut env: JNIEnv,
    _class: JClass,
    id: JString,
    title: JString,
    author: JString,
    body: JString,
) -> jstring {
    let id_s = jstr_to_string(&mut env, id);
    let t = jstr_to_string(&mut env, title);
    let a = jstr_to_string(&mut env, author);
    let b = jstr_to_string(&mut env, body);
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.upsert_hymn(id_s, t, a, b);
    }
    let json = state_json(&eng);
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_removeHymn(
    mut env: JNIEnv,
    _class: JClass,
    id: JString,
) -> jstring {
    let id_s = jstr_to_string(&mut env, id);
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.remove_hymn(&id_s);
    }
    let json = state_json(&eng);
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_undoRemoveHymn(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.undo_remove_hymn();
    }
    let json = state_json(&eng);
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_saveSermonNote(
    mut env: JNIEnv,
    _class: JClass,
    title: JString,
    body: JString,
) -> jstring {
    let t = jstr_to_string(&mut env, title);
    let b = jstr_to_string(&mut env, body);
    let eng = get_engine();
    if let Ok(mut g) = eng.lock() {
        g.save_sermon_note(t, b);
    }
    let json = state_json(&eng);
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_startLanServer(
    _env: JNIEnv,
    _class: JClass,
    port: jint,
) -> jboolean {
    let eng = get_engine();
    let ok = lan_server::start_server(eng, port.clamp(1024, 65535) as u16);
    if ok { 1 } else { 0 }
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_stopLanServer(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    let eng = get_engine();
    let ok = lan_server::stop_server(eng);
    if ok { 1 } else { 0 }
}

#[no_mangle]
pub extern "system" fn Java_com_vesperworship_app_nativebridge_VesperNative_isUpdateNewer(
    mut env: JNIEnv,
    _class: JClass,
    current: JString,
    latest: JString,
) -> jboolean {
    let c = jstr_to_string(&mut env, current);
    let l = jstr_to_string(&mut env, latest);
    if updater::is_newer_version(&c, &l) { 1 } else { 0 }
}
