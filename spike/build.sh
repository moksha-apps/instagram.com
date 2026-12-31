#!/bin/sh
# Run from the applet root before the ordinary Dev build.
set -eu
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to the Android NDK directory}"
tools="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$(uname -s | tr A-Z a-z)-x86_64"
out="$PWD/src/standaloneDeveloper/jniLibs/arm64-v8a"
mkdir -p "$out" build/blood
# Some SDK installs provide the API 26 link stubs only. Blood still targets API 28.
sys="$tools/sysroot/usr/lib/aarch64-linux-android"
if [ ! -d "$sys/28" ] && [ -d "$sys/26" ]; then
    export BLOOD_CC="$PWD/build/blood/cc"
    cat > "$BLOOD_CC" <<WRAP
#!/bin/sh
exec "$tools/bin/clang" -B"$sys/26" -L"$sys/26" "\$@"
WRAP
    chmod +x "$BLOOD_CC"
fi
(cd spike && blood check --offline && blood build --offline --target android-arm64 --emit cdylib --release -o "$out/libigpolicy.so")
"$tools/bin/clang" --target=aarch64-linux-android26 -shared -fPIC -Wl,-z,max-page-size=16384 -Wl,--no-undefined \
    -o "$out/libigbridge.so" spike/bridge.c -L"$out" -ligpolicy
