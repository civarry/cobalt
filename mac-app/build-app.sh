#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
APP_DIR="$ROOT_DIR/mac-app/build/Cobalt.app"
CONTENTS="$APP_DIR/Contents"
MACOS="$CONTENTS/MacOS"
RESOURCES="$CONTENTS/Resources"

rm -rf "$APP_DIR"
mkdir -p "$MACOS" "$RESOURCES"

cat > "$CONTENTS/Info.plist" <<'EOF'
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>CFBundleExecutable</key>
  <string>Cobalt</string>
  <key>CFBundleIconFile</key>
  <string>AppIcon</string>
  <key>CFBundleIdentifier</key>
  <string>app.cobalt.mac</string>
  <key>CFBundleName</key>
  <string>Cobalt</string>
  <key>CFBundlePackageType</key>
  <string>APPL</string>
  <key>CFBundleShortVersionString</key>
  <string>1.0.0</string>
  <key>CFBundleVersion</key>
  <string>1</string>
  <key>LSMinimumSystemVersion</key>
  <string>13.0</string>
  <key>NSHighResolutionCapable</key>
  <true/>
  <key>NSAppleEventsUsageDescription</key>
  <string>Cobalt uses Messages to send your replies and attachments from Android.</string>
  <key>NSContactsUsageDescription</key>
  <string>Cobalt saves contact names you add from Android into Apple Contacts so they also appear in Messages.</string>
</dict>
</plist>
EOF

# Bundle app icon
if [ -f "$ROOT_DIR/assets/AppIcon.icns" ]; then
  cp "$ROOT_DIR/assets/AppIcon.icns" "$RESOURCES/AppIcon.icns"
fi

# Bundle the Android APK (prefer optimized release build when present).
APK_SRC="$ROOT_DIR/android/app/build/outputs/apk/release/app-release.apk"
if [ ! -f "$APK_SRC" ]; then
  APK_SRC="$ROOT_DIR/android/app/build/outputs/apk/debug/app-debug.apk"
fi
if [ -f "$APK_SRC" ]; then
  cp "$APK_SRC" "$RESOURCES/cobalt.apk"
  APK_CODE=$(awk -F'= ' '/versionCode = /{print $2; exit}' "$ROOT_DIR/android/app/build.gradle.kts" | tr -d '[:space:]')
  APK_NAME=$(awk -F'"' '/versionName = "/{print $2; exit}' "$ROOT_DIR/android/app/build.gradle.kts" | tr -d '[:space:]')
  if [ -n "$APK_CODE" ] && [ -n "$APK_NAME" ]; then
    printf '{"versionCode":%s,"versionName":"%s"}\n' "$APK_CODE" "$APK_NAME" > "$RESOURCES/apk-version.json"
  fi
fi

swiftc -O \
  "$ROOT_DIR/mac-app/Sources/Config.swift" \
  "$ROOT_DIR/mac-app/Sources/MessagesStore.swift" \
  "$ROOT_DIR/mac-app/Sources/MessageSender.swift" \
  "$ROOT_DIR/mac-app/Sources/BridgeServer.swift" \
  "$ROOT_DIR/mac-app/Sources/CobaltApp.swift" \
  -lsqlite3 \
  -framework AppKit \
  -framework SwiftUI \
  -framework CoreImage \
  -framework Contacts \
  -framework CryptoKit \
  -o "$MACOS/Cobalt"

SIGN_ID="${COBALT_CODESIGN_ID:-}"
if [ -z "$SIGN_ID" ]; then
  SIGN_ID="$(security find-identity -v -p codesigning 2>/dev/null | grep -v REVOKED | awk '/Apple Development:/{print $2}' | head -n 1 || true)"
fi
if [ -z "$SIGN_ID" ]; then
  SIGN_ID="-"
fi
echo "Signing with: $SIGN_ID"
codesign --force --deep --sign "$SIGN_ID" "$APP_DIR"

echo "Built standalone native app: $APP_DIR"
if [ "${1:-}" = "--install" ]; then
  rm -rf "/Applications/Cobalt.app"
  cp -R "$APP_DIR" "/Applications/Cobalt.app"
  echo "Installed: /Applications/Cobalt.app"
fi
