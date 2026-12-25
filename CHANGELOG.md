# AKAvpn changelog

What users see in the app is in [`app/src/main/assets/whats_new.md`](app/src/main/assets/whats_new.md)
(Settings › Updates › Version history). This file records releases and how they were tested.
Versions are `1.2.<build>`; every build from `main` is published to
[AKAvpn-releases](https://github.com/abukaiser/AKAvpn-releases/releases).

## 1.2 (not released yet)
- New: home screen widget; pause for 5/15/60 minutes; connect on unknown Wi-Fi with trusted networks; server speed test (ping); QR code import (ZXing); app lock (androidx.biometric); daily data usage and a live speed graph; rename servers, with country flags; split tunneling "Only these use it"; the kill switch's real state on Home while connected (Android 10+); Bangla.
- New permissions: camera (asked when scanning a QR code), location (asked only for trusted Wi-Fi names), network and Wi-Fi state, start after a restart.
- Known limits: details of a rejected profile and the version notes are in English only. Android may end a pause a few minutes late while AKAvpn is closed, and may report a new Wi-Fi up to about 15 minutes late (longer in deep battery saving).
- Settings › Updates: *Check automatically* (once a day when the app is opened, on by default) and *Send the App* (asks for a password; only its hash is in `UpdateLogic`), as in AKAyvid.
- Fixed: the VPN couldn't start when an app chosen in split tunneling had been uninstalled.
- Fixed: started by Always-on VPN, AKAvpn gave up when the network or server wasn't ready right after a restart. It now keeps trying.
- Fixed: a cancelled connection attempt could overwrite the state of the next one (false "couldn't start" error when switching servers quickly). Cancel no longer waits for a slow server lookup.
- Fixed: every switch in Settings showed "off" after the screen was rebuilt (rotation, new color); switches operated with TalkBack or a keyboard weren't saved.
- Fixed: split tunneling changes weren't applied after rotating the phone or leaving with Home; rotating during Android's VPN permission question lost the connection request.
- Security: disconnecting from the lock screen (tile; notification on Android 12+) needs an unlock; a pasted profile is cleared from the clipboard (Android 9+); updates only over https.
- Clearer: "Starting" is no longer described as protected; "off" switches are visible; the ⋮ menu scrolls; long server names keep their IPv6 line.
- Tested with unit and screen tests only; not yet on a phone.

## 1.1.24
- New app icon and logo everywhere: home-screen icon (adaptive foreground, milk-white #FEFBF5 background, themed monochrome), the logo tile in the top bar and Settings › About, and the welcome logo. The 1024 × 1024 px source files are in `docs/icon/`. Screenshots updated to match.
- Tested on the owner's phone (2026-12-14): updated from 1.1.21 to 1.1.24 inside the app. Works.

## 1.1.21
- Test version for in-app updates (nothing changed in the app).
- Tested on the owner's phone (2026-12-09): updated from 1.1.19 to 1.1.21 inside the app. Works.

## 1.1.19
- Test version for in-app updates (nothing changed in the app). Published although the account's artifact storage was still full: the artifact uploads failed but no longer stop the release.
- Tested on the owner's phone (2026-12-09): updated from 1.1.17 to 1.1.19 inside the app. Works.

## 1.1.17
- Test version for in-app updates (nothing changed in the app). First version built after the code repository became private.
- Build 1.1.15 was never published: the artifact upload failed because the account's artifact storage was full. The uploads may now fail without stopping a release and are kept 7 days; old artifacts were deleted.
- Tested on the owner's phone (2026-12-09): updated from 1.1.13 to 1.1.17 inside the app. Works.

## 1.1.13
- Test version for in-app updates (a rebuild of 1.1.12; nothing else changed).
- Tested on the owner's phone (2026-12-09): updated from 1.1.12 to 1.1.13 inside the app (Check for updates, download, Android's installer, "what's new" notice). Works.

## 1.1.12
- In-app updates: Settings › Updates › Check for updates and Version history; a notice after an update. Releases are published to the public AKAvpn-releases repository, which the update check reads (only when you tap it).
- Tested on the owner's phone (2026-12-09): installed by hand; later updated to 1.1.13 from inside the app.
