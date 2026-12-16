#!/bin/bash
cd /mnt/d/Android/vbt_android/ffmpeg-build/src || exit 1
dl() {
  local url="$1" out="$2"
  if [ -s "$out" ]; then echo "EXISTS $out $(stat -c%s "$out")"; return 0; fi
  echo "GET $url"
  curl -L --fail --retry 3 -sS -o "$out.part" "$url" && mv "$out.part" "$out" && echo "OK $out $(stat -c%s "$out")" || echo "FAIL $url"
}
dl "https://ffmpeg.org/releases/ffmpeg-9.0.1.tar.xz" ffmpeg-9.0.1.tar.xz
dl "https://code.videolan.org/videolan/x264/-/archive/master/x264-master.tar.bz2" x264-master.tar.bz2
dl "https://download.savannah.gnu.org/releases/freetype/freetype-2.13.3.tar.xz" freetype-2.13.3.tar.xz
dl "https://storage.googleapis.com/downloads.webmproject.org/releases/webp/libwebp-1.5.0.tar.gz" libwebp-1.5.0.tar.gz
dl "https://download.videolan.org/pub/videolan/x265/x265_3.5.tar.gz" x265_3.5.tar.gz
echo DONE
ls -la