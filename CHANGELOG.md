# AKAvpn changelog

What users see in the app is in [`app/src/main/assets/whats_new.md`](app/src/main/assets/whats_new.md)
(Settings › Updates › Version history). This file records releases and how they were tested.
Versions are `1.1.<build>`; every build from `main` is published to
[AKAvpn-releases](https://github.com/abukaiser/AKAvpn-releases/releases).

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
