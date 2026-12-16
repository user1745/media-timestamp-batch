#!/bin/bash
mkdir -p "$HOME/ff_src_dl"; cd "$HOME/ff_src_dl" || exit 1
dl() {
  local url="$1" out="$2"
  if [ -s "$out" ]; then echo "EXISTS $out $(stat -c%s "$out")"; return 0; fi
  echo "GET $out $(date +%T)"
  curl -L --fail --retry 2 --max-time 240 -sS -o "$out.part" "$url" && mv "$out.part" "$out" && echo "OK $out $(stat -c%s "$out")" || echo "FAIL $out $url"
}
dl "https://code.videolan.org/videolan/x264/-/archive/master/x264-master.tar.bz2" x264-master.tar.bz2
dl "https://github.com/mirror/x264/archive/refs/heads/master.tar.gz" x264-master.tar.gz
dl "https://download.savannah.gnu.org/releases/freetype/freetype-2.13.3.tar.xz" freetype-2.13.3.tar.xz
dl "https://github.com/freetype/freetype/archive/refs/tags/VER-2-13-3.tar.gz" freetype-2.13.3-gh.tar.gz
dl "https://storage.googleapis.com/downloads.webmproject.org/releases/webp/libwebp-1.5.0.tar.gz" libwebp-1.5.0.tar.gz
dl "https://download.videolan.org/pub/videolan/x265/x265_3.5.tar.gz" x265_3.5.tar.gz
dl "https://mirror.freedif.org/ffmpeg/releases/ffmpeg-9.0.1.tar.xz" ffmpeg-9.0.1.tar.xz
dl "https://ffmpeg.org/releases/ffmpeg-9.0.1.tar.xz" ffmpeg-9.0.1.tar.xz
echo "DL_DONE $(date +%T)"
ls -la