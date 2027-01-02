use jni::objects::{JClass, JString};
use jni::sys::jstring;
use jni::JNIEnv;
use rupantor::avro::AvroPhonetic;
use std::panic::{catch_unwind, AssertUnwindSafe};

// Thread-local lazy parser avoids lock contention and works even if AvroPhonetic is !Sync.
thread_local! {
    static AVRO: AvroPhonetic = AvroPhonetic::new();
}

const MAX_INPUT_BYTES: usize = 512;

/// JNI entry point for `com.example.keyboard.RupantorNative.nativeConvert(input: String): String?`
#[no_mangle]
pub extern "system" fn Java_com_example_keyboard_RupantorNative_nativeConvert(
    mut env: JNIEnv,
    _class: JClass,
    input: JString,
) -> jstring {
    if input.is_null() {
        return std::ptr::null_mut();
    }

    let input_str: String = match env.get_string(&input) {
        Ok(js) => js.into(),
        Err(_) => return std::ptr::null_mut(),
    };

    if input_str.is_empty() || input_str.len() > MAX_INPUT_BYTES {
        return std::ptr::null_mut();
    }

    let converted = catch_unwind(AssertUnwindSafe(|| {
        AVRO.with(|avro| avro.convert(&input_str))
    }));

    match converted {
        Ok(bn) if !bn.is_empty() => match env.new_string(bn) {
            Ok(out) => out.into_raw(),
            Err(_) => std::ptr::null_mut(),
        },
        _ => std::ptr::null_mut(),
    }
}

/// JNI entry point for `com.example.keyboard.RupantorNative.nativeVersion(): String?`
#[no_mangle]
pub extern "system" fn Java_com_example_keyboard_RupantorNative_nativeVersion(
    env: JNIEnv,
    _class: JClass,
) -> jstring {
    match env.new_string("rupantor-0.3") {
        Ok(out) => out.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}
