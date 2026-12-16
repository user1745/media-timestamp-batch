#!/bin/bash
cd /mnt/d/Android/ndk_dl || exit 1
for d in pkgconf_*.deb; do
  echo "== $d"
  dpkg-deb -c "$d" | head -20
done
echo "--- local pkgconf tree"
find "$HOME/.local/pkgconf" -maxdepth 5 | head -30