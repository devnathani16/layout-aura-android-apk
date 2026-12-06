# LayoutAura Android SMS Gateway

Official open-source Android companion app for the **[LayoutAura Notification Engine](https://layoutaura.com)**.

Pair any Android phone with your LayoutAura Apps and dispatch transactional/OTP SMS through your own SIM card (SIM 1 or SIM 2) via instant `ntfy` SSE wake-ups—with zero third-party SMS gateway fees.

---

## Why This Repo Is Open Source

Because an SMS gateway app requires `SEND_SMS` and `READ_PHONE_STATE` permissions, this repository is published openly under the **Apache 2.0 License** so any developer can audit every line of code or compile the APK from source.

- Only communicates with `https://layoutaura.com/api/*` and `ntfy` wake-up topics.
- Zero ad SDKs, zero analytics trackers, zero incoming SMS reading (`READ_SMS` / `RECEIVE_SMS` are **not** requested).
- Device credentials (`device_token` and `device_secret`) are stored locally on-device in `SharedPreferences` (`LocalVault.kt`).

---

## Features

- **Browser Deep-Link Login (`layoutaura://auth`)**: Sign in via Google or Email on `layoutaura.com/android-login` and return automatically to the app using a one-time code exchange (`/api/device/exchange-code`), plus fallback email/password login.
- **Multi-App Sharing**: Connect one Android phone to multiple isolated LayoutAura Apps simultaneously.
- **SIM 1 / SIM 2 Routing**: Detects active SIM slots and supports targeting a specific SIM or matching by `from_number`.
- **Instant ntfy SSE Wake-Up**: Foreground service listens on a private `ntfy` stream so queued SMS tasks dispatch in under a second without battery-draining polling.

---

## Permissions Explained

| Permission | Purpose |
| :--- | :--- |
| `INTERNET` | Communicate with `https://layoutaura.com/api` and `ntfy` SSE stream |
| `SEND_SMS` | Dispatch queued SMS messages from your device |
| `READ_PHONE_STATE` / `READ_PHONE_NUMBERS` | Detect available SIM 1 / SIM 2 slots and phone numbers for routing |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_DATA_SYNC` | Keep the SSE listener active reliably in the background |
| `POST_NOTIFICATIONS` | Show the persistent Android foreground service status notification |
| `WAKE_LOCK` | Prevent CPU sleep mid-dispatch while sending an SMS task |

---

## Build From Source (or Download Verified GitHub Release)

Every commit to `main` is automatically compiled by **GitHub Actions** ([`.github/workflows/build-apk.yml`](.github/workflows/build-apk.yml)) and published to **[GitHub Releases](https://github.com/devnathani16/layout-aura-android-apk/releases)** along with `SHA256SUMS.txt`, so you can verify the APK was built directly from this exact source code.

1. Open this folder in **Android Studio** (or use Gradle 8.9 + JDK 17 + Android SDK 34):
   ```bash
   gradle assembleDebug --no-daemon
   ```
2. The compiled APK will be output at:
   `app/build/outputs/apk/debug/app-debug.apk`

---

## License

Licensed under the **Apache License 2.0** — see [LICENSE](LICENSE).
