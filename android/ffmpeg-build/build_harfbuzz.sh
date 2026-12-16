#!/bin/bash
# 交叉编译 harfbuzz 8.3.0 静态库 (FFmpeg 9 drawtext 依赖)
set -e
NDK="$HOME/android-ndk-r27c"
PREFIX="$HOME/ffbuild/prefix"
SRC="$HOME/ffbuild/src/harfbuzz-8.3.0"
BLD="$HOME/ffbuild/hb-build"
cmake -S "$SRC" -B "$BLD" \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 \
  -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX="$PREFIX" \
  -DBUILD_SHARED_LIBS=OFF -DCMAKE_PREFIX_PATH="$PREFIX" -DFREETYPE_LIBRARY="$PREFIX/lib/libfreetype.a" -DFREETYPE_INCLUDE_DIRS="$PREFIX/include/freetype2" -DFREETYPE_INCLUDE_DIR_ft2build="$PREFIX/include/freetype2" -DFREETYPE_INCLUDE_DIR_freetype2="$PREFIX/include/freetype2" \
  -DHB_HAVE_FREETYPE=ON -DHB_HAVE_GLIB=OFF -DHB_HAVE_ICU=OFF \
  -DHB_HAVE_GRAPHITE2=OFF -DHB_BUILD_UTILS=OFF -DHB_BUILD_SUBSET=OFF \
  -DHB_HAVE_GOBJECT=OFF -DHB_HAVE_INTROSPECTION=OFF
cmake --build "$BLD" -j"$(nproc)"
cmake --install "$BLD"
ls -la "$PREFIX/lib" | grep -i harfbuzz || true
ls -la "$PREFIX/lib/pkgconfig" | grep -i harfbuzz || true
echo "=== HB_DONE ==="