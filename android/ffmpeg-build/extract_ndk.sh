#!/bin/bash
UNZIP=$HOME/.local/unzip/usr/bin/unzip
EXTRACT=/mnt/d/Android/ndk_dl/extract
DEST=/mnt/d/Android/Sdk/ndk/27.2.12479018
echo "start $(date)"
rm -rf "$EXTRACT"; mkdir -p "$EXTRACT"
cd /mnt/d/Android/ndk_dl
$UNZIP -q -o android-ndk-r27c-linux.zip -d "$EXTRACT"
echo "unzip_rc=$?"
rm -rf "$DEST"
mkdir -p "$(dirname "$DEST")"
mv "$EXTRACT/android-ndk-r27c" "$DEST"
echo "NDK_INSTALLED rc=$? $(date)"
ls "$DEST/toolchains/llvm/prebuilt/linux-x86_64/bin/clang"