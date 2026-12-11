# KILLUA Android app

Native Android application for KILLUA. The app-entry password is read from
the private GitHub Actions secret `KILLUA_APP_PASSWORD`; do not commit it.

## Current implementation
- Native black/red Compose interface (no website WebView).
- App lock on launch and whenever the app returns from the background.
- Native tabs for devices, pairing, and settings.
- Honest unavailable state until the pairing/signaling backend is deployed.
- No hidden monitoring, camera/microphone capture, or automatic remote session.

## Remote access roadmap
A working remote-control system still needs:
1. A deployed authenticated pairing API and per-device credential enrollment.
2. A device-side Android service with explicit pairing approval.
3. Android MediaProjection consent and a persistent foreground notification for screen sharing.
4. A WebRTC signaling/media path and an explicitly enabled accessibility-based input channel.
5. A visible stop control on the target device and session revocation from the dashboard.

The current UI does not claim that remote viewing or input control is already working.

## Build
The password is not committed. GitHub Actions reads it from the repository
secret named `KILLUA_APP_PASSWORD`.
