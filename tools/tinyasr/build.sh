#!/usr/bin/env bash
# Rebuild the checked-in Android bridge, or build the host bridge for tools/jvm-check.
# Sources are fetched without any voice models. Work directory must be outside the repository.
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
src="$root/tools/tinyasr"
work=${TINY_BUILD_DIR:-"${XDG_CACHE_HOME:-$HOME/.cache}/scribbit/tinyasr"}
rev=c2e03f26442ab2e4b9e14c3919a85eede2f86d84
mkdir -p "$work"
cd "$work"
if [ ! -d "$rev/.git" ]; then
    git init -q "$rev"
fi
if ! git -C "$rev" cat-file -e "$rev^{commit}" 2>/dev/null; then
    git -C "$rev" remote add origin https://github.com/dkaraush/tinyasr.git 2>/dev/null || git -C "$rev" remote set-url origin https://github.com/dkaraush/tinyasr.git
    git -C "$rev" fetch --depth 1 --filter=blob:none origin "$rev"
fi
git -C "$rev" checkout "$rev" -- Cargo.toml src include LICENSE
cd "$rev"
cmp LICENSE "$root/app/src/main/assets/TinyASR-LICENSE.txt"
name=libscribbit_tiny.so
flags=(-O2 -shared -fPIC -Iinclude "-Wl,--gc-sections,--version-script=$src/exports.map" "-Wl,-soname,$name")
case "${1:-android}" in
    host)
        : "${JAVA_HOME:?Point JAVA_HOME to JDK 17}"
        cargo build --release --features c-api
        cc "${flags[@]}" -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" "$src/bridge.c" \
            target/release/libtinyasr.a -lpthread -lm -ldl -o "$work/$name"
        echo "$work/$name"
        ;;
    android)
        : "${ANDROID_NDK_HOME:?Point ANDROID_NDK_HOME to NDK r27d}"
        cargo build --release --features c-api --target aarch64-linux-android
        compiler="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/${NDK_HOST_TAG:-linux-x86_64}/bin/aarch64-linux-android26-clang"
        "$compiler" "${flags[@]}" -fstack-protector-strong -Wl,-z,max-page-size=16384,-z,now,--no-undefined,-s \
            "$src/bridge.c" target/aarch64-linux-android/release/libtinyasr.a -lm -ldl -llog \
            -o "$root/app/src/main/jniLibs/arm64-v8a/$name"
        ;;
    *) echo "Usage: $0 [host|android]" >&2; exit 2 ;;
esac
