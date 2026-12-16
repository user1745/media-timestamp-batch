#!/bin/bash
export LD_LIBRARY_PATH=$HOME/.local/pkgconf/usr/lib/x86_64-linux-gnu
export PKG_CONFIG_LIBDIR=$HOME/ffbuild/prefix/lib/pkgconfig
export PKG_CONFIG_PATH=$PKG_CONFIG_LIBDIR
for lib in freetype2 x265 libwebp x264; do
  echo "== $lib"
  $HOME/ffbuild/bin/pkg-config --static --cflags --libs $lib || echo "ERR rc=$?"
done
echo "== configure extra_libs"
grep -n 'extra_libs\|extra-libs' $HOME/ffbuild/FFmpeg-n9.0.1/configure | head -8