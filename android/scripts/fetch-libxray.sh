#!/bin/bash
# Downloads the Xray core for Android (libXray, Xray-core v26) used by ServerYab.
# Source: the "libXray.aar" bundled in the npm package expo-xray-vpn (MIT).
# The archive is checked against a fixed SHA-256 before anything is extracted.
set -euo pipefail
cd "$(dirname "$0")/.."

VER=0.7.30
SHA256=64f0b4ac1c1dffc46595b867a1534b0de89e5bbadb39ea6722b7cbb843f2a4bc
URL="https://registry.npmjs.org/expo-xray-vpn/-/expo-xray-vpn-${VER}.tgz"

if [ -f native/lib/arm64-v8a/libgojni.so ] && [ -f native/lib/armeabi-v7a/libgojni.so ] && [ -f libs/libxray-classes.jar ]; then
  echo "libXray already present"
  exit 0
fi

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
echo "Downloading $URL ..."
curl -fsSL -o "$tmp/pkg.tgz" "$URL"
echo "$SHA256  $tmp/pkg.tgz" | sha256sum -c -

tar xzf "$tmp/pkg.tgz" -C "$tmp" package/android/libs/libXray.aar
mkdir -p "$tmp/aar" native/lib/arm64-v8a native/lib/armeabi-v7a libs
unzip -q -o "$tmp/package/android/libs/libXray.aar" -d "$tmp/aar"
cp "$tmp/aar/jni/arm64-v8a/libgojni.so"   native/lib/arm64-v8a/
cp "$tmp/aar/jni/armeabi-v7a/libgojni.so" native/lib/armeabi-v7a/
cp "$tmp/aar/classes.jar" libs/libxray-classes.jar
echo "libXray ready"
