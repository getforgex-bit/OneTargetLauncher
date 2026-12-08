//! Puente JNI con `com.forgex.onetarget.core.NativeCore` (Kotlin).
//!
//! Reglas de esta capa:
//! * Es fina: convierte tipos y delega en `pie`, `search` y `usage`.
//! * Nunca deja escapar un `panic` a la JVM (sería comportamiento indefinido):
//!   todo pasa por `catch_unwind` y, si algo falla, devuelve un valor neutro.

use crate::pie::{self, Bounds, HIT_NONE};
use crate::search::AppIndex;
use crate::library::{self, AppMeta, Params};
use crate::usage;
use crate::zones::{self, Reserved};
use jni::errors::Error;
use jni::objects::{JClass, JFloatArray, JIntArray, JLongArray, JObjectArray, JString};
use jni::sys::{jfloat, jfloatArray, jint, jintArray, jlong, jstring};
use jni::JNIEnv;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::Mutex;

/// Índice de la lista de apps actual. Solo hay una lista por proceso.
static INDEX: Mutex<Option<AppIndex>> = Mutex::new(None);

fn with_index<T>(f: impl FnOnce(&mut AppIndex) -> T) -> Option<T> {
    let mut guard = INDEX.lock().unwrap_or_else(|p| p.into_inner());
    guard.as_mut().map(f)
}

fn safe<T>(default: T, f: impl FnOnce() -> T) -> T {
    catch_unwind(AssertUnwindSafe(f)).unwrap_or(default)
}

fn ints_out(env: &mut JNIEnv, v: &[i32]) -> jintArray {
    match env.new_int_array(v.len() as i32) {
        Ok(arr) => {
            if env.set_int_array_region(&arr, 0, v).is_err() {
                return std::ptr::null_mut();
            }
            arr.into_raw()
        }
        Err(_) => std::ptr::null_mut(),
    }
}

fn floats_out(env: &mut JNIEnv, v: &[f32]) -> jfloatArray {
    match env.new_float_array(v.len() as i32) {
        Ok(arr) => {
            if env.set_float_array_region(&arr, 0, v).is_err() {
                return std::ptr::null_mut();
            }
            arr.into_raw()
        }
        Err(_) => std::ptr::null_mut(),
    }
}

/// Ejecuta `f` protegida y devuelve su resultado como `int[]` (vacío si falla).
fn ints_call(env: &mut JNIEnv, f: impl FnOnce(&mut JNIEnv) -> Result<Vec<i32>, Error>) -> jintArray {
    let v = catch_unwind(AssertUnwindSafe(|| f(env))).ok().and_then(Result::ok).unwrap_or_default();
    ints_out(env, &v)
}

fn read_strings(env: &mut JNIEnv, arr: &JObjectArray) -> Result<Vec<String>, Error> {
    let n = env.get_array_length(arr)?;
    let mut out = Vec::with_capacity(n as usize);
    for i in 0..n {
        let obj = env.get_object_array_element(arr, i)?;
        let js = JString::from(obj);
        let s: String = if js.is_null() { String::new() } else { env.get_string(&js)?.into() };
        env.delete_local_ref(js)?;
        out.push(s);
    }
    Ok(out)
}

fn read_floats(env: &mut JNIEnv, arr: &JFloatArray) -> Result<Vec<f32>, Error> {
    let n = env.get_array_length(arr)?;
    let mut buf = vec![0f32; n as usize];
    env.get_float_array_region(arr, 0, &mut buf)?;
    Ok(buf)
}

fn read_longs(env: &mut JNIEnv, arr: &JLongArray) -> Result<Vec<i64>, Error> {
    let n = env.get_array_length(arr)?;
    let mut buf = vec![0i64; n as usize];
    env.get_long_array_region(arr, 0, &mut buf)?;
    Ok(buf)
}

fn read_ints(env: &mut JNIEnv, arr: &JIntArray) -> Result<Vec<i32>, Error> {
    let n = env.get_array_length(arr)?;
    let mut buf = vec![0i32; n as usize];
    env.get_int_array_region(arr, 0, &mut buf)?;
    Ok(buf)
}

fn to_i32(v: impl IntoIterator<Item = usize>) -> Vec<i32> {
    v.into_iter().map(|i| i as i32).collect()
}

#[no_mangle]
pub extern "system" fn Java_com_forgex_onetarget_core_NativeCore_version<'l>(
    env: JNIEnv<'l>,
    _cls: JClass<'l>,
) -> jstring {
    env.new_string(env!("CARGO_PKG_VERSION")).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

/// Reemplaza la lista de apps. Devuelve el orden alfabético (índices de `labels`).
#[no_mangle]
pub extern "system" fn Java_com_forgex_onetarget_core_NativeCore_setApps<'l>(
    mut env: JNIEnv<'l>,
    _cls: JClass<'l>,
    labels: JObjectArray<'l>,
) -> jintArray {
    ints_call(&mut env, |env| {
        let labels = read_strings(env, &labels)?;
        let index = AppIndex::new(&labels);
        let order = to_i32(index.alphabetical().iter().copied());
        *INDEX.lock().unwrap_or_else(|p| p.into_inner()) = Some(index);
        Ok(order)
    })
}

/// Letra de sección (code point) de cada app, en el orden de `setApps`.
#[no_mangle]
pub extern "system" fn Java_com_forgex_onetarget_core_NativeCore_sections<'l>(
    mut env: JNIEnv<'l>,
    _cls: JClass<'l>,
) -> jintArray {
    ints_call(&mut env, |_| {
        Ok(with_index(|idx| idx.sections().into_iter().map(|c| c as i32).collect()).unwrap_or_default())
    })
}

#[no_mangle]
pub extern "system" fn Java_com_forgex_onetarget_core_NativeCore_setUsage<'l>(
    mut env: JNIEnv<'l>,
    _cls: JClass<'l>,
    scores: JFloatArray<'l>,
) {
    let _ = catch_unwind(AssertUnwindSafe(|| {
        if let Ok(v) = read_floats(&mut env, &scores) {
            with_index(|idx| idx.set_usage(&v));
        }
    }));
}

#[no_mangle]
pub extern "system" fn Java_com_forgex_onetarget_core_NativeCore_search<'l>(
    mut env: JNIEnv<'l>,
    _cls: JClass<'l>,
    query: JString<'l>,
    limit: jint,
) -> jintArray {
    ints_call(&mut env, |env| {
        let q: String = env.get_string(&query)?.into();
        let limit = limit.max(0) as usize;
        Ok(with_index(|idx| to_i32(idx.search(&q, limit))).unwrap_or_default())
    })
}

/// Centro del menú circular: `[cx, cy]`.
#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_com_forgex_onetarget_core_NativeCore_pieCenter<'l>(
    mut env: JNIEnv<'l>,
    _cls: JClass<'l>,
    edge: jint,
    touch_x: jfloat,
    touch_y: jfloat,
    outer_r: jfloat,
    margin: jfloat,
    left: jfloat,
    top: jfloat,
    right: jfloat,
    bottom: jfloat,
) -> jfloatArray {
    let b = Bounds { left, top, right, bottom };
    let (cx, cy) = safe(((left + right) / 2.0, (top + bottom) / 2.0), || {
        pie::place_center(edge, touch_x, touch_y, outer_r, margin, b)
    });
    floats_out(&mut env, &[cx, cy])
}

#[no_mangle]
pub extern "system" fn Java_com_forgex_onetarget_core_NativeCore_pieStartAngle<'l>(
    _env: JNIEnv<'l>,
    _cls: JClass<'l>,
    count: jint,
) -> jfloat {
    safe(-90.0, || pie::start_angle(count.max(0) as usize))
}

/// Toque directo. `outer_limit <= 0` = sin límite exterior.
#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_com_forgex_onetarget_core_NativeCore_pieHit<'l>(
    _env: JNIEnv<'l>,
    _cls: JClass<'l>,
    cx: jfloat,
    cy: jfloat,
    x: jfloat,
    y: jfloat,
    inner_r: jfloat,
    count: jint,
    start_deg: jfloat,
    outer_limit: jfloat,
) -> jint {
    let limit = if outer_limit > 0.0 { Some(outer_limit) } else { None };
    safe(HIT_NONE, || pie::hit_test(cx, cy, x, y, inner_r, count.max(0) as usize, start_deg, limit))
}

/// Selección durante el arrastre posterior a la pulsación larga.
#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_com_forgex_onetarget_core_NativeCore_pieDragHit<'l>(
    _env: JNIEnv<'l>,
    _cls: JClass<'l>,
    down_x: jfloat,
    down_y: jfloat,
    x: jfloat,
    y: jfloat,
    arm_threshold: jfloat,
    cx: jfloat,
    cy: jfloat,
    inner_r: jfloat,
    count: jint,
    start_deg: jfloat,
) -> jint {
    safe(HIT_NONE, || {
        pie::drag_hit(down_x, down_y, x, y, arm_threshold, cx, cy, inner_r, count.max(0) as usize, start_deg)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_forgex_onetarget_core_NativeCore_usageBump<'l>(
    _env: JNIEnv<'l>,
    _cls: JClass<'l>,
    score: jfloat,
    last_ms: jlong,
    now_ms: jlong,
    half_life_ms: jlong,
) -> jfloat {
    safe(1.0, || usage::bump(score, last_ms, now_ms, half_life_ms))
}

/// Índices de las apps más usadas (orden de los arrays recibidos).
#[no_mangle]
pub extern "system" fn Java_com_forgex_onetarget_core_NativeCore_usageRank<'l>(
    mut env: JNIEnv<'l>,
    _cls: JClass<'l>,
    scores: JFloatArray<'l>,
    last_ms: JLongArray<'l>,
    now_ms: jlong,
    half_life_ms: jlong,
    limit: jint,
) -> jintArray {
    ints_call(&mut env, |env| {
        let s = read_floats(env, &scores)?;
        let l = read_longs(env, &last_ms)?;
        Ok(to_i32(usage::rank(&s, &l, now_ms, half_life_ms, limit.max(0) as usize)))
    })
}

/// Franja de un borde: `[x, y, ancho, alto]` en píxeles de pantalla, o vacío si no cabe.
#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_com_forgex_onetarget_core_NativeCore_edgeZone<'l>(
    mut env: JNIEnv<'l>,
    _cls: JClass<'l>,
    edge: jint,
    screen_w: jint,
    screen_h: jint,
    res_left: jint,
    res_top: jint,
    res_right: jint,
    res_bottom: jint,
    thickness: jint,
    extra: jint,
) -> jintArray {
    let reserved = Reserved { left: res_left, top: res_top, right: res_right, bottom: res_bottom };
    let v = safe(Vec::new(), || {
        zones::edge_zone(edge, screen_w, screen_h, reserved, thickness, extra)
            .map(|z| vec![z.x, z.y, z.w, z.h])
            .unwrap_or_default()
    });
    ints_out(&mut env, &v)
}

/// Categoría de cada app (ver constantes `CAT_*` en `library.rs`).
#[no_mangle]
pub extern "system" fn Java_com_forgex_onetarget_core_NativeCore_classify<'l>(
    mut env: JNIEnv<'l>,
    _cls: JClass<'l>,
    packages: JObjectArray<'l>,
    labels: JObjectArray<'l>,
    android_categories: JIntArray<'l>,
    flags: JIntArray<'l>,
) -> jintArray {
    ints_call(&mut env, |env| {
        let p = read_strings(env, &packages)?;
        let l = read_strings(env, &labels)?;
        let c = read_ints(env, &android_categories)?;
        let f = read_ints(env, &flags)?;
        Ok((0..p.len())
            .map(|i| {
                library::classify(
                    &p[i],
                    l.get(i).map(String::as_str).unwrap_or(""),
                    c.get(i).copied().unwrap_or(-1),
                    f.get(i).copied().unwrap_or(0),
                )
            })
            .collect())
    })
}

/// Biblioteca completa (automáticas + secciones propias + orden del usuario),
/// aplanada: `[id, n, i1..in, id, n, ...]`.
#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_com_forgex_onetarget_core_NativeCore_libraryCompose<'l>(
    mut env: JNIEnv<'l>,
    _cls: JClass<'l>,
    categories: JIntArray<'l>,
    scores: JFloatArray<'l>,
    last_ms: JLongArray<'l>,
    install_ms: JLongArray<'l>,
    alpha_rank: JIntArray<'l>,
    custom_flat: JIntArray<'l>,
    order: JIntArray<'l>,
    now_ms: jlong,
    half_life_ms: jlong,
) -> jintArray {
    ints_call(&mut env, |env| {
        let c = read_ints(env, &categories)?;
        let s = read_floats(env, &scores)?;
        let l = read_longs(env, &last_ms)?;
        let ins = read_longs(env, &install_ms)?;
        let a = read_ints(env, &alpha_rank)?;
        let custom = library::unflatten_custom(&read_ints(env, &custom_flat)?);
        let order = read_ints(env, &order)?;
        let n = c.len().min(s.len()).min(l.len()).min(ins.len()).min(a.len());
        let apps: Vec<AppMeta> = (0..n)
            .map(|i| AppMeta {
                category: c[i],
                usage_score: s[i],
                usage_last_ms: l[i],
                install_ms: ins[i],
                alpha: a[i].max(0) as usize,
            })
            .collect();
        let params = Params { now_ms, half_life_ms, ..Params::default() };
        Ok(library::flatten(&library::compose(&apps, &custom, &order, &params)))
    })
}
