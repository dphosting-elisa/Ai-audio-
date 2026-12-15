#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
ndk="$ANDROID_HOME/ndk/27.2.12479018"
tool="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
work="$root/build/native-mp3"
mkdir -p "$work" "$root/app/src/main/assets/third-party"
cd "$work"
curl --fail --location --retry 3 --output lame-3.100.tar.gz https://deb.debian.org/debian/pool/main/l/lame/lame_3.100.orig.tar.gz
echo "ddfe36cab873794038ae2c1210557ad34857a4b6bdc515785d1da9e175b1da1e  lame-3.100.tar.gz" | sha256sum --check
for spec in arm64-v8a:aarch64-linux-android x86_64:x86_64-linux-android; do
  abi="$(echo "$spec" | cut -d: -f1)"; triple="$(echo "$spec" | cut -d: -f2)"
  mkdir -p "$work/$abi" "$root/app/src/main/jniLibs/$abi"
  tar -xzf lame-3.100.tar.gz -C "$work/$abi" --strip-components=1
  (
    cd "$work/$abi"
    export CC="$tool/$triple"29-clang AR="$tool/llvm-ar" RANLIB="$tool/llvm-ranlib" STRIP="$tool/llvm-strip"
    export CFLAGS="-O2 -fPIC" CPPFLAGS="" LDFLAGS=""
    ./configure --host="$triple" --disable-frontend --disable-decoder --disable-shared --enable-static --with-pic --disable-gtktest
    make -C libmp3lame -j2
    lib="libmp3lame/.libs/libmp3lame.a"
    test -f "$lib"
    "$CC" -O2 -fPIC -shared -Iinclude "$root/app/src/main/cpp/studio_mp3.c" "$lib" -lm \
      -Wl,--no-undefined -Wl,-z,max-page-size=16384 -o "$root/app/src/main/jniLibs/$abi/libstudio_mp3.so"
    "$tool/llvm-nm" -D "$root/app/src/main/jniLibs/$abi/libstudio_mp3.so" | grep 'Java_com_sonicworks_studio_NativeMp3_encode'
    cp COPYING "$root/app/src/main/assets/third-party/LAME-COPYING.txt"
  )
done
cp "$root/app/src/main/cpp/studio_mp3.c" "$work/"
cp "$root/scripts/build-native-mp3.sh" "$work/"
