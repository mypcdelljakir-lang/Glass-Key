package com.example.keyboard

/**
 * Optional JNI bridge to the MPL-2.0 `rupantor` Rust Avro Phonetic engine (`libglasskey_rupantor.so`).
 *
 * When the prebuilt `.so` libraries (built via `.github/workflows/build-rupantor-native.yml` or local
 * `cargo-ndk`) are placed in `app/src/main/jniLibs/<abi>/libglasskey_rupantor.so`, [isAvailable]
 * becomes `true` and [convert] runs natively in Rust. Otherwise it safely falls back to the built-in
 * Kotlin Avro-style engine in [BanglishEngine] with zero crashes or startup overhead.
 */
object RupantorNative {

    private const val LIB_NAME = "glasskey_rupantor"
    private const val MAX_INPUT_LEN = 256

    val isAvailable: Boolean = try {
        System.loadLibrary(LIB_NAME)
        true
    } catch (_: Throwable) {
        false
    }

    val engineVersion: String? = if (isAvailable) {
        try {
            nativeVersion()
        } catch (_: Throwable) {
            null
        }
    } else {
        null
    }

    /**
     * Converts a Roman phonetic word/phrase using the native Rust `rupantor` Avro Phonetic parser.
     * Returns `null` when the native library is not bundled or conversion fails safely.
     */
    fun convert(romanInput: String): String? {
        if (!isAvailable) return null
        val trimmed = romanInput.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_INPUT_LEN) return null
        return try {
            nativeConvert(trimmed)?.takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            null
        }
    }

    @JvmStatic
    private external fun nativeConvert(input: String): String?

    @JvmStatic
    private external fun nativeVersion(): String?
}
