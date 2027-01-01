#!/bin/sh
# Builds the x86 and x64 DLLs with MinGW-w64 and copies them to src/main/resources.
# Needs the JNI headers of a Windows JDK in JNI_INCLUDE. With Docker, from the project root:
#
#   docker run --rm -v "<project root>:/work" -v "<Windows JDK>/include:/jni:ro" -e JNI_INCLUDE=/jni \
#     debian:12 sh -c "apt-get update && apt-get install -y g++-mingw-w64 && sh /work/src/main/cpp/build.sh"
set -eu

cd "$(dirname "$0")"
out=../resources/com/melloware/jintellitype/windows
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

# The sources include "stdafx.h", which matters on case-sensitive file systems
cp StdAfx.h "$tmp/stdafx.h"

build() {
    "$1-windres" JIntellitype_private.rc -O coff -o "$tmp/$2.res"
    "$1-g++" -shared -static -s -O2 -Wall -DNDEBUG \
        -I"$tmp" -I"$JNI_INCLUDE" -I"$JNI_INCLUDE/win32" \
        JIntellitype.cpp JIntellitypeHandler.cpp JIntellitypeThread.cpp "$tmp/$2.res" \
        -Wl,--add-stdcall-alias -Wl,--no-insert-timestamp \
        -o "$tmp/$2" -luser32 -lgdi32
    cp "$tmp/$2" "$out/$2"
}

build i686-w64-mingw32 JIntellitype.dll
build x86_64-w64-mingw32 JIntellitype64.dll
