//! Lets the Android app call the text rules it shares with Linux.

use jni::JNIEnv;
use jni::objects::{JByteArray, JClass};
use jni::sys::{JNI_VERSION_1_6, jboolean, jbyteArray, jint};
use rules::{Category, Cleanup, Options, Preset, Profile, Style, process};

#[unsafe(no_mangle)]
pub extern "system" fn JNI_OnLoad(_: *mut jni::sys::JavaVM, _: *mut std::ffi::c_void) -> jint {
    // Panic messages can quote the text being processed.
    std::panic::set_hook(Box::new(|_| {}));
    JNI_VERSION_1_6
}

fn text(env: &JNIEnv, bytes: &JByteArray) -> Option<String> {
    String::from_utf8(env.convert_byte_array(bytes).ok()?).ok()
}

/// UTF-8 in and out. Null means the caller should keep the original text.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_murdawkmedia_humtype_core_NativeText_process(
    env: JNIEnv,
    _: JClass,
    input: JByteArray,
    dictionary: JByteArray,
    light: jboolean,
    corrections: jboolean,
    punctuation: jboolean,
    newlines: jboolean,
    dictionary_only: jboolean,
) -> jbyteArray {
    let run = || {
        let profile = Profile::from_json(&text(&env, &dictionary)?).ok()?;
        let options = Options {
            cleanup: if light != 0 { Cleanup::Light } else { Cleanup::None },
            backtrack: corrections != 0,
            spoken_punctuation: punctuation != 0,
            allow_newlines: newlines != 0,
            style: (dictionary_only != 0)
                .then_some(Style { category: Category::Sensitive, preset: Preset::Formal }),
            ..Options::default()
        };
        let result = process(&text(&env, &input)?, &profile, &options).ok()?;
        Some(env.byte_array_from_slice(result.as_bytes()).ok()?.into_raw())
    };
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(run));
    result.ok().flatten().unwrap_or(std::ptr::null_mut())
}
