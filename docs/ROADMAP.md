# Cobalt Open-Source Roadmap

Goal: keep Cobalt a lightweight, native Swift Mac app + Kotlin/Compose Android app routed strictly over Tailscale (zero Firebase, zero third-party cloud, no mandatory SIP disable), while adopting proven reliability and UX features from open-source bridges (BlueBubbles, AirMessage).

## TODO & Intent

1. **Optimistic sending and tap-to-retry (Android)**
   - **Intent:** Pressing Send should feel instant instead of spinning 1-3 seconds waiting for AppleScript + SQLite + WebSocket.
   - **Scope:** Show outgoing bubble immediately with `Sending` state, reconcile against real server message on arrival, mark `Failed` with tap-to-retry if sending fails.
   - **Verify:** Gradle `assembleDebug` passes; sending flow clears draft immediately and preserves failed text for retry.

2. **Boot recovery and background sync check (Android)**
   - **Intent:** Ensure incoming messages recover automatically after phone reboots and Android 15/16 Doze / 6-hour `dataSync` caps.
   - **Scope:** Add `RECEIVE_BOOT_COMPLETED` receiver to restart `SyncService` after boot, plus a `WorkManager` periodic fallback sync check (every 15 minutes) that polls for missed messages and posts notifications.
   - **Verify:** Gradle `assembleDebug` passes; manifest registers boot receiver cleanly.

3. **Live read receipts, edits, and unsends (Mac + Android)**
   - **Intent:** Keep existing message states accurate without reopening a thread.
   - **Scope:** Poll recent `chat.db` rows for changes to `is_read`, `is_delivered`, `error`, and `date_edited` / unsent flags; broadcast `message_updated` events over WebSocket and patch in-memory state on Android.
   - **Verify:** Mac Swift build + Android `assembleDebug` pass; `/api/health` and API smoke checks pass.

4. **Streaming attachments and non-image viewer (Mac + Android)**
   - **Intent:** Support video, voice memos, PDFs, and general files safely without loading huge files into Mac RAM or leaving dead attachment chips on Android.
   - **Scope:** Stream attachment and APK responses in chunks (`InputStream` / POSIX write loop) on Mac; on Android, tapping any non-image attachment downloads it to cache and opens via `FileProvider` + `ACTION_VIEW` (or saves cleanly).
   - **Verify:** Mac Swift build + Android `assembleDebug` pass; `/download/cobalt.apk` returns HTTP 200 with full byte size.

5. **Resilient `attributedBody` decoder (Mac)**
   - **Intent:** Prevent blank messages on rich-text, links, mentions, and longer `NSArchiver` `typedstream` payloads.
   - **Scope:** Expand `decodeAttributedBody` scanning past `"NSString"` and `"NSMutableString"` with safe bounds checks, plus fallback scan for embedded UTF-8 length-prefixed segments.
   - **Verify:** Mac Swift build passes; real `chat.db` decode check on `attributedBody`-only rows succeeds cleanly.

6. **Thread reply quotes and link previews (Future)**
   - **Intent:** Match modern iMessage context cleanly without SIP changes.
   - **Scope:** Parse `thread_originator_guid` from `chat.db` to display inline reply-context headers above bubbles, and show clean domain cards for URL messages.

7. **Git hygiene and rollback**
   - Each completed roadmap item is verified (real build + smoke check) and committed individually so any change can be inspected or reverted cleanly with `git revert <commit>`.
