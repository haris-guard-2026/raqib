#!/bin/bash
# Builds build/Raqib.app for Apple silicon, macOS 14 or later. Usage: ./build.sh [test]
set -euo pipefail
cd "$(dirname "$0")"; OUT=build; mkdir -p "$OUT"; CORE=../core; ORT=Vendor/onnxruntime
if [ "${1:-}" = "test" ]; then swiftc -swift-version 5 Sources/Logic.swift Tests/main.swift -o "$OUT/tests"; "$OUT/tests" "$CORE"; exit; fi
# ONNX Runtime, from Microsoft's own release, checked before use.
if [ ! -f "$ORT/lib/libonnxruntime.1.20.0.dylib" ]; then
  mkdir -p "$ORT"; curl -sSfL -o "$OUT/ort.tgz" https://github.com/microsoft/onnxruntime/releases/download/v1.20.0/onnxruntime-osx-arm64-1.20.0.tgz
  echo "2bcfaafa9ff0a3a94f78e3af2f135ffde5bb2d79b08e83a50dbc450b0d20ddae  $OUT/ort.tgz" | shasum -a 256 -c -
  tar xzf "$OUT/ort.tgz" -C "$ORT" --strip-components 2
fi
APP="$OUT/Raqib.app"; rm -rf "$APP"; mkdir -p "$APP/Contents/"{MacOS,Resources,Frameworks}
clang -O2 -target arm64-apple-macos14.0 -I "$ORT/include" -c Native/nudenet.c -o "$OUT/nudenet.o"
swiftc -O -swift-version 5 -target arm64-apple-macos14.0 -import-objc-header Native/nudenet.h "$OUT/nudenet.o" "$ORT/lib/libonnxruntime.1.20.0.dylib" \
  -Xlinker -rpath -Xlinker @executable_path/../Frameworks Sources/*.swift -o "$APP/Contents/MacOS/Raqib"
cp "$ORT/lib/libonnxruntime.1.20.0.dylib" "$APP/Contents/Frameworks/"
cp "$CORE"/models/*.onnx "$CORE"/ayat.json "$CORE"/messages.json "$CORE"/fonts/*.ttf "$APP/Contents/Resources/"
cp -R "$CORE/ayat" "$APP/Contents/Resources/"; cp -R Resources/NSFW.mlpackage Resources/Raqib.icns "$APP/Contents/Resources/"; cp Resources/Info.plist "$APP/Contents/"; cp ../LICENSE ../NOTICE.md "$APP/Contents/Resources/" 2>/dev/null || true
# RAQIB_SIGN names a signing identity (RAQIB_KEYCHAIN its keychain). One lasting identity keeps the screen permission across updates; without one the app is signed ad hoc.
S="${RAQIB_SIGN:--}"; K=(); [ -n "${RAQIB_KEYCHAIN:-}" ] && K=(--keychain "$RAQIB_KEYCHAIN")
codesign --force ${K[@]+"${K[@]}"} --sign "$S" "$APP/Contents/Frameworks/libonnxruntime.1.20.0.dylib"
codesign --force ${K[@]+"${K[@]}"} --sign "$S" --options runtime --entitlements Resources/Raqib.entitlements "$APP"; codesign --verify --deep --strict "$APP" && echo "built $APP"
