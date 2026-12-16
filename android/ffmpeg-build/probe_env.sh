#!/bin/bash
echo "whoami=$(whoami)"
for t in pkg-config pkgconf nasm yasm autoconf automake libtool unzip xz make gcc g++ git python3 file; do printf "%-12s %s\n" "$t" "$(command -v $t || echo MISSING)"; done
echo "--- URL HEAD ---"
for u in \
 "https://dl.google.com/android/repository/android-ndk-r27c-linux.zip" \
 "https://dl.google.com/android/repository/android-ndk-r27c-windows.zip" \
 "https://ffmpeg.org/releases/ffmpeg-9.0.1.tar.xz" \
 "https://ffmpeg.org/releases/ffmpeg-8.0.1.tar.xz" \
 "https://code.videolan.org/videolan/x264/-/archive/master/x264-master.tar.bz2" \
 "https://download.savannah.gnu.org/releases/freetype/freetype-2.13.3.tar.xz" \
 "https://github.com/mirror/x264/archive/refs/heads/master.tar.gz" \
 "https://github.com/freetype/freetype/archive/refs/tags/VER-2-13-3.tar.gz"; do
  printf "%s -> " "$u"
  timeout 20 curl -s -o /dev/null -w "%{http_code} len=%{size_download} type=%{content_type}\n" -I -L "$u" || echo FAIL
done
