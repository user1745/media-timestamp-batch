#!/bin/bash
# 交叉编译 FFmpeg 依赖库 (arm64-v8a, API 26): x265 / libwebp / freetype / x264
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
SRC="$WORK/src"
PREFIX="$WORK/prefix"
mkdir -p "$WORK" "$PREFIX" "$WORK/bin"

# pkg-config 包装(使用无 root 的 pkgconf)
cat > "$WORK/bin/pkg-config" <<'EOF'
#!/bin/bash
export LD_LIBRARY_PATH="$HOME/.local/pkgconf/usr/lib/x86_64-linux-gnu"
exec "$HOME/.local/pkgconf/usr/bin/pkg-config" "$@"
EOF
chmod +x "$WORK/bin/pkg-config"
export PKG_CONFIG="$WORK/bin/pkg-config"
export PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig"
export PKG_CONFIG_PATH="$PREFIX/lib/pkgconfig"

NPROC=$(nproc)
echo "NPROC=$NPROC CC=$CC"

echo "=== [1/4] x265 3.5 ==="
cd "$WORK"
if [ ! -d x265_3.5 ]; then tar xzf "$SRC/x265_3.5.tar.gz"; fi
rm -rf x265-build
cmake -S x265_3.5/source -B x265-build \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 \
  -DCMAKE_INSTALL_PREFIX="$PREFIX" \
  -DENABLE_SHARED=OFF -DENABLE_CLI=OFF -DENABLE_ASSEMBLY=OFF -DENABLE_PIC=ON \
  -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_C_FLAGS="-Wl,-z,max-page-size=16384" -DCMAKE_CXX_FLAGS="-Wl,-z,max-page-size=16384" \
  > "$WORK/x265_cfg.log" 2>&1 || { tail -30 "$WORK/x265_cfg.log"; exit 1; }
cmake --build x265-build -j"$NPROC" > "$WORK/x265_build.log" 2>&1 || { tail -40 "$WORK/x265_build.log"; exit 1; }
cmake --install x265-build > "$WORK/x265_install.log" 2>&1
ls "$PREFIX/lib" | grep -i x265 || true
if [ ! -f "$PREFIX/lib/pkgconfig/x265.pc" ]; then
  mkdir -p "$PREFIX/lib/pkgconfig"
  cat > "$PREFIX/lib/pkgconfig/x265.pc" <<EOF
prefix=$PREFIX
exec_prefix=\${prefix}
libdir=\${prefix}/lib
includedir=\${prefix}/include
Name: x265
Description: H.265/HEVC video encoder
Version: 3.5
Libs: -L\${libdir} -lx265
Libs.private: -lm -ldl -lpthread
Cflags: -I\${includedir}
EOF
fi

echo "=== [2/4] libwebp 1.5.0 ==="
cd "$WORK"
if [ ! -d libwebp-1.5.0 ]; then tar xzf "$SRC/libwebp-1.5.0.tar.gz"; fi
cd libwebp-1.5.0
./configure --host=aarch64-linux-android --prefix="$PREFIX" \
  --enable-static --disable-shared --with-pic \
  --disable-sdl --disable-gl --disable-png --disable-jpeg --disable-tiff --disable-gif \
  > "$WORK/webp_cfg.log" 2>&1 || { tail -30 "$WORK/webp_cfg.log"; exit 1; }
make -j"$NPROC" > "$WORK/webp_build.log" 2>&1 || { tail -40 "$WORK/webp_build.log"; exit 1; }
make install > "$WORK/webp_install.log" 2>&1
ls "$PREFIX/lib" | grep -i webp || true

echo "=== [3/4] freetype 2.13.3 ==="
cd "$WORK"
if [ ! -d freetype-2.13.3 ]; then tar xJf "$SRC/freetype-2.13.3.tar.xz"; fi
cd freetype-2.13.3
./configure --host=aarch64-linux-android --prefix="$PREFIX" \
  --with-pic --enable-static --disable-shared \
  --without-zlib --without-bzip2 --without-png --without-harfbuzz --without-brotli \
  CC="$CC" AR="$AR" RANLIB="$RANLIB" CFLAGS="-O2 -fPIC" \
  > "$WORK/ft_cfg.log" 2>&1 || { tail -30 "$WORK/ft_cfg.log"; exit 1; }
make -j"$NPROC" > "$WORK/ft_build.log" 2>&1 || { tail -40 "$WORK/ft_build.log"; exit 1; }
make install > "$WORK/ft_install.log" 2>&1
ls "$PREFIX/lib" | grep -i freetype || true

echo "=== [4/4] x264 ==="
cd "$WORK"
if [ ! -d x264-master ]; then tar xjf "$SRC/x264-master.tar.bz2"; fi
cd x264-master
./configure --host=aarch64-linux-android --prefix="$PREFIX" \
  --enable-static --disable-shared --enable-pic --disable-cli \
  --sysroot="$SYSROOT" \
  --extra-cflags="-O2 -fPIC -I$PREFIX/include" \
  --extra-ldflags="-L$PREFIX/lib -Wl,-z,max-page-size=16384" \
  > "$WORK/x264_cfg.log" 2>&1 || { tail -30 "$WORK/x264_cfg.log"; exit 1; }
make -j"$NPROC" > "$WORK/x264_build.log" 2>&1 || { tail -40 "$WORK/x264_build.log"; exit 1; }
make install > "$WORK/x264_install.log" 2>&1
ls "$PREFIX/lib" | grep -i x264 || true

echo "=== LIBS_DONE ==="
ls -la "$PREFIX/lib" "$PREFIX/lib/pkgconfig"