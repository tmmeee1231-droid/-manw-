# KILLUA Android app

This is the native Android wrapper for the KILLUA dashboard. It displays a
black/red launch lock and asks for the app password every time the app starts
or returns from the background. After unlock it opens the KILLUA GitHub Pages
dashboard in a WebView.

## Build

The password is deliberately not committed to this public repository. Set the
environment variable `KILLUA_APP_PASSWORD` before building. For the requested
build, set it to the agreed value in a private local shell or as a GitHub
Actions repository secret named `KILLUA_APP_PASSWORD`.

The password is embedded in the APK at build time and can be extracted by a
determined person. This is a simple app-entry screen, not strong device
security. Do not reuse it for accounts, banking, or sensitive information.

The current app is only a password-gated dashboard wrapper. It does not
silently monitor devices, access camera/microphone, or start remote sessions.
Any future device connection must require explicit on-device consent and a
visible way to stop the session.

## GitHub Actions

Pushing changes under `android/` starts the `Build KILLUA Android APK`
workflow. The installable APK is uploaded as the `KILLUA-debug-apk` artifact
when the repository secret `KILLUA_APP_PASSWORD` is configured.
