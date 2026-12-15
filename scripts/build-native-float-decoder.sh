#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
ndk="$ANDROID_HOME/ndk/27.2.12479018"
tool="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
work="$root/build/native-float-decoder"
mkdir -p "$work" "$root/app/src/main/assets/third-party"
cd "$work"
curl --fail --location --retry 3 --output ffmpeg-7.1.3.tar.xz https://ffmpeg.org/releases/ffmpeg-7.1.3.tar.xz
echo "f0bf043299db9e3caacb435a712fc541fbb07df613c4b893e8b77e67baf3adbe  ffmpeg-7.1.3.tar.xz" | sha256sum --check
for spec in arm64-v8a:aarch64-linux-android:aarch64 x86_64:x86_64-linux-android:x86_64; do
  abi="$(echo "$spec" | cut -d: -f1)"; triple="$(echo "$spec" | cut -d: -f2)"; arch="$(echo "$spec" | cut -d: -f3)"
  mkdir -p "$work/$abi" "$root/app/src/main/jniLibs/$abi"
  tar -xf ffmpeg-7.1.3.tar.xz -C "$work/$abi" --strip-components=1
  (
    cd "$work/$abi"
    cc="$tool/$triple"29-clang
    ./configure --target-os=android --arch="$arch" --enable-cross-compile \
      --cc="$cc" --cxx="$tool/$triple"29-clang++ --ar="$tool/llvm-ar" --ranlib="$tool/llvm-ranlib" \
      --nm="$tool/llvm-nm" --strip="$tool/llvm-strip" --enable-pic --enable-static --disable-shared \
      --disable-programs --disable-doc --disable-autodetect --disable-network --disable-everything \
      --disable-avdevice --disable-avfilter --disable-swscale --disable-swresample --disable-postproc \
      --disable-asm --disable-x86asm --disable-debug --enable-avcodec --enable-avformat --enable-avutil \
      --enable-demuxer=mov,mp3 --enable-decoder=aac,mp3float --enable-parser=aac,mpegaudio --enable-protocol=file
    make -j4
    "$cc" -O2 -fPIC -shared -I. "$root/app/src/main/cpp/studio_float_decoder.c" \
      -Wl,--start-group libavformat/libavformat.a libavcodec/libavcodec.a libavutil/libavutil.a -Wl,--end-group \
      -lm -lz -latomic -Wl,--exclude-libs,ALL -Wl,--no-undefined -Wl,-z,max-page-size=16384 \
      -o "$root/app/src/main/jniLibs/$abi/libstudio_float_decoder.so"
    "$tool/llvm-nm" -D "$root/app/src/main/jniLibs/$abi/libstudio_float_decoder.so" | grep Java_com_sonicworks_studio_NativeFloatDecoder_read
    cp COPYING.LGPLv2.1 "$root/app/src/main/assets/third-party/FFmpeg-COPYING.LGPLv2.1.txt"
    cp config.h "$work/config-$abi.h"
  )
done
cp "$root/app/src/main/cpp/studio_float_decoder.c" "$work/"
cp "$root/scripts/build-native-float-decoder.sh" "$work/"
