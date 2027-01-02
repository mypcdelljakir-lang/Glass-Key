# GlassKey Rupantor Native Engine (MPL-2.0)

This crate wraps the open-source **`rupantor`** Rust library (`MPL-2.0`, OpenBangla ecosystem) in a small JNI shared library (`libglasskey_rupantor.so`) for GlassKey's Banglish (Avro Phonetic) typing mode.

## License Notice (MPL-2.0)
- `rupantor` is licensed under the **Mozilla Public License 2.0 (MPL-2.0)**: https://github.com/OpenBangla/rupantor
- Keep `rupantor` unmodified as a crates.io dependency; if you ever modify any `rupantor` source files directly, those modified files must remain under MPL-2.0 and include attribution.
- GlassKey's Kotlin code calls this library strictly over JNI and works cleanly even without the `.so` (falls back automatically to `BanglishEngine.kt`).

## Build with GitHub Actions (Recommended)
Push this repository to GitHub and run the **Build Rupantor Native (.so)** workflow in the Actions tab. Download the `rupantor-jniLibs` artifact and place the ABI folders inside:
```text
app/src/main/jniLibs/
  arm64-v8a/libglasskey_rupantor.so
  armeabi-v7a/libglasskey_rupantor.so
  x86_64/libglasskey_rupantor.so
```

## Build Locally (`cargo-ndk`)
```bash
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
cargo install cargo-ndk
cd native/glasskey-rupantor
cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -o ../../app/src/main/jniLibs build --release
```
Once those `.so` files are placed in `app/src/main/jniLibs/`, `RupantorNative.isAvailable` turns `true` automatically and GlassKey uses the native Rust Avro Phonetic engine with zero extra code changes.
