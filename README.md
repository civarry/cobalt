# Cobalt

Use Apple Messages on your Android phone through your own Mac, privately over Tailscale.

- **Single native Mac app (`Cobalt.app`):** Built entirely in Swift with the bridge server compiled right inside the app. **No Node.js, no npm, no terminal commands.**
- **Native Android app (`Cobalt`):** Kotlin + Jetpack Compose + Material 3 app with iMessage-style slide transitions, overlapping group avatars, grouped bubble tails, outgoing blue gradient, tap-to-reveal timestamps, Delivered/Read status, Group Info and Contact Info sheets, shared photos grid, full-screen image lightbox, live sync notifications with inline reply, and `cobalt://pair` deep-link pairing.
- **No macOS SIP changes required.**

## Setup (for Anyone)

### 1. Set up Tailscale (Private & Secure)

Cobalt never opens router ports or exposes your messages to local Wi-Fi or the public internet.

1. **On your Mac:** Install Tailscale from [tailscale.com/download/mac](https://tailscale.com/download/mac), open it, and sign in.
2. **On your Android phone:** Install Tailscale from the Google Play Store, sign in with the **exact same account**, and turn it on.

### 2. Open `Cobalt.app`

1. Move `Cobalt.app` into `/Applications/` and open it.
2. If prompted, click **Open Settings** and enable **Full Disk Access** for **Cobalt**, then click **Refresh**.
3. Click **Tailscale Guide** anytime if Tailscale is not connected yet.

### 3. Scan & Pair

1. Scan the **Step 1 QR code** with your Android camera to download and install `cobalt.apk` directly from your Mac over Tailscale.
2. Open **Cobalt** on Android, tap **Scan QR Code**, and scan the **Step 2 QR code** to connect automatically.
3. On your first send from Android, allow macOS to let **Cobalt** control **Messages.app**.

## Requirements & Limitations

- **Mac:** macOS 13+ with **Messages.app** signed in to your Apple ID.
- **Phone number vs Apple ID:** Without an iPhone SIM registered, messaging uses your **Apple ID email**. Regular SMS/RCS stays on your Android phone.
- **Always-on Mac:** Your Mac must be awake and online for real-time sync and sending.

## Build from Source

```bash
# 1. Build the Android APK
cd android && gradle assembleDebug && cd ..

# 2. Build and install standalone Cobalt.app (bundles built-in Swift bridge + cobalt.apk)
./mac-app/build-app.sh --install
```

## Security Architecture

- **Tailscale-only binding:** Cobalt binds only to `127.0.0.1` and your Tailscale IPv4 address (never `0.0.0.0` / LAN).
- **Bearer token auth:** Every message, attachment, and WebSocket endpoint requires the 48-character random token stored in `~/.cobalt/config.json` (mode `0600`).
- **Safe attachments & AppleScript:** Attachment paths are validated inside `~/Library/Messages/Attachments`. Outgoing sends use `on run argv` and `(POSIX file ...) as alias` from a non-hidden temp folder (`0644`).
