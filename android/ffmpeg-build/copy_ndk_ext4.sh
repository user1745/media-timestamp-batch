#!/bin/bash
echo "copy start $(date)"
rm -rf "$HOME/android-ndk-r27c"
cp -a /mnt/d/Android/Sdk/ndk/27.2.12479018 "$HOME/android-ndk-r27c"
echo "NDK_COPY_DONE rc=$? $(date)"