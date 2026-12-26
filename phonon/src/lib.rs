//! Flow's bridge to Phonon. Kotlin holds one handle per loaded checkpoint and asks for whole
//! lines: the DJ's lines are short, so a FloatArray per line is simpler than streaming.
use jni::JNIEnv;
use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jfloat, jfloatArray, jint, jlong, jstring, JNI_FALSE, JNI_TRUE};
use ptts::preprocess::Normalize;
use ptts::synth::{DeviceKind, Quant, SpeechOptions, Synth, SynthBuilder};
use std::cell::RefCell;
use std::collections::HashMap;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::Path;

struct Engine {
    synth: Synth,
    normalize: Normalize,
    delta: Option<f32>,
}

thread_local! { static LAST_ERROR: RefCell<Option<String>> = const { RefCell::new(None) }; }

fn fail(e: impl ToString) { LAST_ERROR.with(|l| *l.borrow_mut() = Some(e.to_string())); }

fn guarded<T>(f: impl FnOnce() -> Result<T, String>) -> Option<T> {
    match catch_unwind(AssertUnwindSafe(f)) {
        Ok(Ok(v)) => Some(v),
        Ok(Err(e)) => { fail(e); None }
        Err(_) => { fail("internal error"); None }
    }
}

fn text(env: &mut JNIEnv, s: &JString) -> Result<String, String> {
    env.get_string(s).map(|s| s.into()).map_err(|e| e.to_string())
}

fn open(dir: &Path) -> Result<Engine, String> {
    let cfg = ptts::checkpoint::read_config(&dir.join("config.json")).map_err(|e| e.to_string())?;
    let synth = SynthBuilder::new(cfg, dir.join("model.q8.gguf"), Normalize::OFF)
        .tokenizer_file(dir.join("tokenizer.json"))
        .device(DeviceKind::Cpu)
        .quant(Quant::Q80)
        .build()
        .map_err(|e| e.to_string())?;
    Ok(Engine { synth, normalize: "en".parse::<Normalize>().map_err(|e| e.to_string())?, delta: None })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_aedev_flow_player_dj_PhononNative_open(
    mut env: JNIEnv, _: JClass, dir: JString, threads: jint,
) -> jlong {
    guarded(|| {
        let dir = text(&mut env, &dir)?;
        // A few cores are plenty for a short line, and leave the rest to the music.
        xn::utils::set_num_threads(threads.max(1) as usize);
        open(Path::new(&dir)).map(|e| Box::into_raw(Box::new(e)) as jlong)
    }).unwrap_or(0)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_aedev_flow_player_dj_PhononNative_addVoice(
    mut env: JNIEnv, _: JClass, handle: jlong, name: JString, path: JString,
) -> jboolean {
    let engine = unsafe { &mut *(handle as *mut Engine) };
    let ok = guarded(|| {
        let (name, path) = (text(&mut env, &name)?, text(&mut env, &path)?);
        engine.synth.add_voice_file(&name, Path::new(&path)).map_err(|e| e.to_string())
    });
    if ok.is_some() { JNI_TRUE } else { JNI_FALSE }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_aedev_flow_player_dj_PhononNative_say(
    mut env: JNIEnv, _: JClass, handle: jlong, line: JString, voice: JString,
    temperature: jfloat, seed: jlong, duration_delta: jfloat,
) -> jfloatArray {
    let engine = unsafe { &mut *(handle as *mut Engine) };
    let pcm = guarded(|| {
        let (line, voice) = (text(&mut env, &line)?, text(&mut env, &voice)?);
        if engine.delta != Some(duration_delta) {
            let c = HashMap::from([("duration_delta".to_string(), duration_delta.to_string())]);
            engine.synth.set_conditions(c).map_err(|e| e.to_string())?;
            engine.delta = Some(duration_delta);
        }
        let opts = SpeechOptions { voice: Some(voice), temperature: Some(temperature), seed: Some(seed as u64), ..Default::default() };
        engine.synth.say_with(&engine.normalize.apply(&line), &opts).map_err(|e| e.to_string())
    });
    let Some(pcm) = pcm else { return std::ptr::null_mut() };
    match env.new_float_array(pcm.len() as i32) {
        Ok(arr) => {
            if env.set_float_array_region(&arr, 0, &pcm).is_err() { return std::ptr::null_mut(); }
            arr.into_raw()
        }
        Err(e) => { fail(e); std::ptr::null_mut() }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_aedev_flow_player_dj_PhononNative_lastError(env: JNIEnv, _: JClass) -> jstring {
    let msg = LAST_ERROR.with(|l| l.borrow_mut().take()).unwrap_or_default();
    env.new_string(msg).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_io_github_aedev_flow_player_dj_PhononNative_close(_: JNIEnv, _: JClass, handle: jlong) {
    if handle != 0 { drop(unsafe { Box::from_raw(handle as *mut Engine) }); }
}
