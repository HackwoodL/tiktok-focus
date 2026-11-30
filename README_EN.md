# TikTokFocus

[简体中文](README.md) | **English**

An LSPosed / Xposed self-discipline module for TikTok (`com.zhiliaoapp.musically` and `com.ss.android.ugc.trill`). Replaces passive home feeds with a pure-black AMOLED shield and focus-gated mute while keeping Search, Inbox, Profile, and single video playback intact.

## Features

- **AMOLED Shield & Zero-Leak Mute**: Locally blacks out (`#000000`) For You, Following (optional hot-toggleable allowlist, off by default), Friends, Shop, LIVE, STEM, and Explore feeds. Multi-layer player + AudioTrack muting stops cold-start audio leaks and restores sound immediately when opening Search, Inbox, Profile, or a single video.
- **Timed Breaks / Permanent Block**: Default 15 min break (picker offers 5 / 10 / 15 min or custom up to 30 min) followed by a 2h mandatory cooldown with one-tap early lock, or turn on Permanent Block Mode to remove break access completely.
- **Optional Limits & Bottom-Bar Cleanup**: Daily quota cap, scheduled curfew, and independent bottom-bar toggles to hide Friends / Shop / `+` / Inbox (all off by default; Home and Profile are always kept, and hiding the active tab switches back to Home).
- **Native Experience**: Material 3 UI, EN/ZH language toggle, and live hot-sync with zero restarts.

## Usage

1. Download and install the APK from [Releases](../../releases).
2. Enable the module in LSPosed and select **TikTok** only.
3. Force-stop and relaunch TikTok.

## Build

Requires JDK 17+ and Android SDK (API 35):

```bash
./gradlew testDebugUnitTest assembleDebug
```

## Notes & License

- Supports Android 8.1 to 17 and LSPosed v1.9 to v2.x; built against TikTok `47.9.3`.
- Independent third-party open-source tool unaffiliated with ByteDance or TikTok. Zero network access or telemetry; for personal digital wellbeing only.
- Licensed under [GPL-3.0](LICENSE).
