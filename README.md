# Cobalt: iMessage on Android Over Tailscale

Use your Mac's Apple Messages (iMessage and SMS) on an Android phone, privately over your own Tailscale network.

No cloud relays, no Firebase setup, no Node.js scripts, and no macOS SIP changes required.

**Website:** [civarry.github.io/cobalt](https://civarry.github.io/cobalt/) | **Download:** [Latest Release](https://github.com/civarry/cobalt/releases/latest)

| Mac Setup | Mac Connected | Android App |
| --- | --- | --- |
| ![Cobalt macOS Setup - QR pairing for iMessage on Android](docs/screenshots/mac-setup.png) | ![Cobalt macOS Connected - live iMessage sync over Tailscale](docs/screenshots/mac-connected.png) | ![Cobalt Android app - iMessage thread and in-app FaceTime web link support](docs/screenshots/android-facetime.png) |

## Features

- **Single native macOS app (`Cobalt.app`):** Built in Swift with the HTTP/WebSocket bridge and Android APK compiled inside. Reads `chat.db` and Apple Contacts in read-only mode, sends messages and attachments via AppleScript, and transcodes HEIC/TIFF images to JPEG.
- **iMessage-style Android app (`Cobalt`):** Built in Kotlin and Jetpack Compose with blue/green bubbles, group avatars, unread dots, live read/delivery/edit sync, incoming tapback reactions, local offline cache, server-side search, clickable links, in-app FaceTime web link calls with saved thread links and Picture-in-Picture, Apple Contacts editing, and a one-tap in-app updater.
- **Private by default:** Binds strictly to `127.0.0.1` and your Tailscale IPv4 address (never `0.0.0.0` or local Wi-Fi), secured with a 48-character random bearer token in `~/.cobalt/config.json` (`0600`).

## Quick start

1. **Install Tailscale** on your [Mac](https://tailscale.com/download/mac) and [Android phone](https://tailscale.com/download/android), sign in with the same account, and turn it on.
2. **Download `Cobalt-macOS.zip`** from [Releases](https://github.com/civarry/cobalt/releases/latest), move `Cobalt.app` to `/Applications`, and run `xattr -cr /Applications/Cobalt.app` once.
3. **Open `Cobalt.app`** on your Mac and enable **Full Disk Access** when prompted.
4. **Scan Step 1** with your phone camera to install `cobalt.apk` directly from your Mac.
5. **Scan Step 2** inside the Cobalt Android app to pair and start syncing.

## Comparison with BlueBubbles and AirMessage

| Feature | Cobalt | BlueBubbles | AirMessage |
| --- | --- | --- | --- |
| Transport | Direct Tailscale only (zero relays) | Cloudflare / Ngrok / Zrok / LAN | Cloud relay or port forwarding |
| Firebase setup | None | Required for push notifications | Optional |
| Android APK | Bundled in `Cobalt.app` via QR + 1-tap updater | Separate Play Store / GitHub install | Separate install (unmaintained) |
| macOS SIP changes | Never required | Required for Private API | Not required |

## Requirements and limits

- **Mac:** macOS 13+ with Messages.app signed in and kept awake for live sync.
- **Not supported (by design):** Placing or ringing native FaceTime calls, deleting/unsending messages on the Mac, sending native outgoing tapbacks, and typing indicators. Cobalt avoids disabling SIP or writing directly to `chat.db`.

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
