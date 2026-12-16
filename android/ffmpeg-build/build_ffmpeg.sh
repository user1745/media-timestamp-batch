#!/bin/bash
# 交叉编译 FFmpeg 9.0.1 + ffprobe (Android arm64-v8a, API 26, 静态依赖 + PIE 可执行文件)
set -e
NDK="$HOME/android-ndk-r27c"
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64"
API=26
export CC="$TOOLCHAIN/bin/aarch64-linux-android$API-clang"
export CXX="$TOOLCHAIN/bin/aarch64-linux-android$API-clang++"
export AR="$TOOLCHAIN/bin/llvm-ar"
export RANLIB="$TOOLCHAIN/bin/llvm-ranlib"
export NM="$TOOLCHAIN/bin/llvm-nm"
export STRIP="$TOOLCHAIN/bin/llvm-strip"
export SYSROOT="$TOOLCHAIN/sysroot"
export PATH="$TOOLCHAIN/bin:$PATH"

WORK="$HOME/ffbuild"
PREFIX="$WORK/prefix"
FF_PREFIX="$WORK/ff-install"
export PKG_CONFIG="$WORK/bin/pkg-config"
export PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig"
export PKG_CONFIG_PATH="$PREFIX/lib/pkgconfig"

sed -i 's/ -pthread//' "$PREFIX/lib/pkgconfig/harfbuzz.pc"
# 修正 x265.pc (cmake 生成的 private libs 含有无效片段)
cat > "$PREFIX/lib/pkgconfig/x265.pc" <<EOF
prefix=$PREFIX
exec_prefix=\${prefix}
libdir=\${prefix}/lib
includedir=\${prefix}/include
Name: x265
Description: H.265/HEVC video encoder
Version: 3.5
Libs: -L\${libdir} -lx265
Libs.private: -lm
Cflags: -I\${includedir}
EOF

cd "$WORK/FFmpeg-n9.0.1"
echo "=== configure ==="
make distclean >/dev/null 2>&1 || true
./configure \
  --prefix="$FF_PREFIX" \
  --target-os=android --arch=aarch64 --cpu=armv8-a --enable-cross-compile \
  --cc="$CC" --cxx="$CXX" --ar="$AR" --ranlib="$RANLIB" --nm="$NM" --strip="$STRIP" \
  --sysroot="$SYSROOT" \
  --pkg-config="$WORK/bin/pkg-config" --pkg-config-flags="--static" \
  --enable-gpl --enable-libx264 --enable-libx265 --enable-libfreetype --enable-libharfbuzz --enable-libwebp \
  --disable-programs --enable-ffmpeg --enable-ffprobe \
  --disable-doc --disable-htmlpages --disable-manpages --disable-podpages --disable-txtpages \
  --disable-debug --disable-autodetect --disable-network \
  --disable-iconv --enable-zlib --disable-bzlib --disable-lzma \
  --enable-pic \
  --extra-cflags="-O2 -fPIE -fPIC -I$PREFIX/include" \
  --extra-ldflags="-fPIE -pie -L$PREFIX/lib -Wl,-z,max-page-size=16384" \
  --extra-libs="-lc++_static -lc++abi $TOOLCHAIN/lib/clang/18/lib/linux/aarch64/libunwind.a" \
  > "$WORK/ff_cfg.log" 2>&1 || { echo "CONFIGURE_FAILED"; tail -40 "$WORK/ff_cfg.log"; exit 1; }
echo "=== configure ok, building ==="
make -j"$(nproc)" > "$WORK/ff_build.log" 2>&1 || { echo "BUILD_FAILED"; tail -60 "$WORK/ff_build.log"; exit 1; }
echo "=== make done, installing ==="
make install > "$WORK/ff_install.log" 2>&1 || { echo "INSTALL_FAILED"; tail -20 "$WORK/ff_install.log"; exit 1; }
ls -la "$FF_PREFIX/bin"
$STRIP --strip-all "$FF_PREFIX/bin/ffmpeg" "$FF_PREFIX/bin/ffprobe"
echo "=== stripped ==="
ls -la "$FF_PREFIX/bin"
file "$FF_PREFIX/bin/ffmpeg" "$FF_PREFIX/bin/ffprobe"
readelf -d "$FF_PREFIX/bin/ffmpeg" | grep NEEDED || true
readelf -lW "$FF_PREFIX/bin/ffmpeg" | grep -E 'LOAD|INTERP' | head -6 || true
echo "=== FFMPEG_DONE ==="