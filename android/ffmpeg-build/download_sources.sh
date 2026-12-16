#!/bin/bash
# 下载 Android NDK r27c 与 FFmpeg/x264/freetype 源码（全部落盘 D 盘）
set -e
NDK_DL=/mnt/d/Android/ndk_dl
NDK_DEST=/mnt/d/Android/Sdk/ndk/27.2.12479018
SRC_DIR=/mnt/d/Android/vbt_android/ffmpeg-build/src
mkdir -p "$NDK_DL" "$SRC_DIR"

echo "=== [1/5] check user-space tools (apt-get download) ==="
cd "$NDK_DL"
if [ ! -x "$HOME/.local/pkgconf/usr/bin/pkgconf" ]; then
  mkdir -p "$HOME/.local/pkgconf"
  # 下载并解包 pkgconf（无 root 权限也可用）
  (apt-get download pkgconf libpkgconf3 2>&1 || true) | tail -2
  for deb in pkgconf_*.deb libpkgconf3_*.deb; do
    [ -f "$deb" ] && dpkg-deb -x "$deb" "$HOME/.local/pkgconf" || true
  done
  ls "$HOME/.local/pkgconf/usr/bin" 2>/dev/null || true
fi
if [ ! -x "$HOME/.local/unzip/usr/bin/unzip" ]; then
  mkdir -p "$HOME/.local/unzip"
  (apt-get download unzip 2>&1 || true) | tail -2
  for deb in unzip_*.deb; do
    [ -f "$deb" ] && dpkg-deb -x "$deb" "$HOME/.local/unzip" || true
  done
fi
UNZIP="$HOME/.local/unzip/usr/bin/unzip"
if [ ! -x "$UNZIP" ]; then
  echo "unzip 不可用，尝试 busybox"
  UNZIP="busybox unzip"
fi
echo "UNZIP=$UNZIP"

echo "=== [2/5] NDK r27c (linux zip) ==="
NDK_ZIP="$NDK_DL/android-ndk-r27c-linux.zip"
if [ ! -s "$NDK_ZIP" ] || [ "$(stat -c%s "$NDK_ZIP")" -lt 100000000 ]; then
  curl -L --fail --retry 3 -C - -o "$NDK_ZIP" \
    "https://dl.google.com/android/repository/android-ndk-r27c-linux.zip"
fi
ls -lh "$NDK_ZIP"

if [ ! -x "$NDK_DEST/toolchains/llvm/prebuilt/linux-x86_64/bin/clang" ]; then
  echo "extracting NDK ..."
  rm -rf "$NDK_DL/extract" && mkdir -p "$NDK_DL/extract"
  $UNZIP -q "$NDK_ZIP" -d "$NDK_DL/extract"
  rm -rf "$NDK_DEST"
  mkdir -p "$(dirname "$NDK_DEST")"
  mv "$NDK_DL/extract/android-ndk-r27c" "$NDK_DEST"
  echo "NDK installed -> $NDK_DEST"
fi
ls "$NDK_DEST/toolchains/llvm/prebuilt/linux-x86_64/bin/clang"

echo "=== [3/5] FFmpeg 9.0.1 ==="
cd "$SRC_DIR"
if [ ! -f ffmpeg-9.0.1.tar.xz ]; then
  curl -L --fail --retry 3 -C - -o ffmpeg-9.0.1.tar.xz "https://ffmpeg.org/releases/ffmpeg-9.0.1.tar.xz"
fi
ls -lh ffmpeg-9.0.1.tar.xz

echo "=== [4/5] x264 ==="
if [ ! -d x264-master ]; then
  if [ ! -f x264-master.tar.bz2 ] || [ ! -s x264-master.tar.bz2 ]; then
    curl -L --fail --retry 3 -C - -o x264-master.tar.bz2 \
      "https://code.videolan.org/videolan/x264/-/archive/master/x264-master.tar.bz2" \
      || curl -L --fail --retry 3 -o x264-master.tar.gz "https://github.com/mirror/x264/archive/refs/heads/master.tar.gz"
  fi
  ls -lh x264-master.tar.*
fi

echo "=== [5/5] freetype ==="
if [ ! -f freetype-2.13.3.tar.xz ]; then
  curl -L --fail --retry 3 -C - -o freetype-2.13.3.tar.xz \
    "https://download.savannah.gnu.org/releases/freetype/freetype-2.13.3.tar.xz"
fi
ls -lh freetype-2.13.3.tar.xz

echo "=== DONE downloads ==="