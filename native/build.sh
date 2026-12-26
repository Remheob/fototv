#!/bin/bash
# Baut native/lib/*/libairplay_native.so aus jqssun/android-airplay-server (UxPlay, playfair, libplist, FFmpeg, OpenSSL) und Oboe.
# NDK: Pfad zum Android NDK 27.0.12077973. Benötigt git, cmake, ninja, perl, make.
set -euo pipefail
cd "$(dirname "$0")"
: "${NDK:?Pfad zum Android NDK fehlt}"
WORK=${WORK:-$PWD/work}; HERE=$PWD; mkdir -p "$WORK"
if [ ! -d "$WORK/src" ]; then
  git clone https://github.com/jqssun/android-airplay-server "$WORK/src"
  cd "$WORK/src"
  git checkout a46cca0a6a1274e9e33c0e750f0f1c1eb1d881ea
  git submodule update --init
  for p in app/src/main/cpp/patches/UxPlay/*.patch; do git -C app/src/main/cpp/third_party/UxPlay apply --unidiff-zero "$PWD/$p"; done
  git apply "$HERE/fototv.patch"
  git -C app/src/main/cpp/third_party/openssl-cmake apply "$HERE/openssl-cmake.patch"
  git clone -b 1.9.3 --depth 1 https://github.com/google/oboe "$WORK/oboe"
fi
for abi in arm64-v8a armeabi-v7a; do
  cmake -G Ninja -S "$WORK/src/app/src/main/cpp" -B "$WORK/$abi" -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=$abi -DANDROID_PLATFORM=android-28 -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release \
    -DOPENSSL_BUILD_HASH=7bdf55ac20f2779e99e5eca306f824fad2b37dee5a06cc35ed5a8b85a6060010 \
    -Doboe_DIR="$HERE/shim" -DOBOE_SRC="$WORK/oboe"
  ninja -C "$WORK/$abi"
  mkdir -p "$HERE/lib/$abi"
  "$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" -o "$HERE/lib/$abi/libairplay_native.so" "$WORK/$abi/libairplay_native.so"
done
