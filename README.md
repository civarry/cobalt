# Cobalt

Your Mac's iMessage and SMS conversations on Android, privately over Tailscale.

No cloud relays, no Firebase, no Node.js setup, and no macOS SIP changes required.

| Setup | Connected |
| --- | --- |
| ![Cobalt macOS Setup](docs/screenshots/mac-setup.png) | ![Cobalt macOS Connected](docs/screenshots/mac-connected.png) |

## What it does

- **Native macOS menu bar app (`Cobalt.app`):** Built in Swift with the bridge server compiled in. Reads `chat.db` and Apple Contacts in read-only mode, sends messages and attachments through AppleScript, and transcodes HEIC/TIFF images to JPEG.
- **Native Android app (`Cobalt`):** Built in Kotlin and Jetpack Compose with blue/green bubbles, group avatars, unread indicators, live read/delivery/edit sync, incoming tapback reactions, local caching, server-side search, FaceTime web link support, contact editing synced to Apple Contacts, and a one-tap in-app updater.
- **Private by default:** Binds only to `127.0.0.1` and your Tailscale IPv4 address (never `0.0.0.0` or local Wi-Fi), protected by a 48-character random bearer token stored locally at `~/.cobalt/config.json` (`0600`).

## Quick start

1. **Install Tailscale** on your [Mac](https://tailscale.com/download/mac) and [Android phone](https://tailscale.com/download/android), sign in with the same account, and turn it on.
2. **Download `Cobalt-macOS.zip`** from [Releases](https://github.com/civarry/cobalt/releases), move `Cobalt.app` to `/Applications`, and clear Gatekeeper quarantine once (`xattr -cr /Applications/Cobalt.app`).
3. **Open `Cobalt.app`** on your Mac and enable **Full Disk Access** when prompted.
4. **Scan Step 1** with your phone camera to install `cobalt.apk` directly from your Mac.
5. **Scan Step 2** inside the Cobalt Android app to pair and start syncing.

## Requirements and limits

- **Mac:** macOS 13+ with Messages.app signed in and kept awake for live sync.
- **Not supported (by design):** Deleting/unsending messages on the Mac, sending native tapback reactions, and typing indicators. Cobalt avoids disabling SIP or writing directly to `chat.db`.

## Build from source

```bash
# Build the Android release APK
cd android && gradle assembleRelease && cd ..

# Build Cobalt.app (bundles the Swift bridge and APK)
./mac-app/build-app.sh
```

## Legal

Released under the [MIT License](LICENSE). By using Cobalt, you agree to the [Terms and Disclaimer](TERMS.md).

Cobalt is an independent open-source project and is not affiliated with Apple Inc., Google LLC, or Tailscale Inc.
