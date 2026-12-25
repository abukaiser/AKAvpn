# What's new in AKAvpn

Newest first. "## 1.2" covers every 1.2.x build. The cloud build reads the first section for the
release notes, so add a section here when the version in app/build.gradle.kts changes.

## 1.2
- Home screen widget: see the VPN status and connect with one tap (Settings › Connection).
- Pause the VPN for 5, 15 or 60 minutes. It connects again by itself.
- Connect on unknown Wi-Fi: turns the VPN on when you join a Wi-Fi network you haven't marked as trusted.
- Test server speed on the Servers page, and use the server that answers quickest.
- Import a profile by scanning its QR code.
- App lock: open AKAvpn with your fingerprint, face or phone PIN.
- Data usage per day, and a live speed graph while connected.
- Rename servers; their country flag is shown.
- Split tunneling can also work the other way: only the apps you choose use the VPN.
- Home shows whether Android's kill switch is really on while you are connected.
- AKAvpn in Bangla: Settings › Appearance › Language.
- Check automatically: once a day when you open AKAvpn, it looks for a new version and asks before anything is downloaded. You can turn it off in Settings › Updates.
- Send the App: Settings › Updates sends the AKAvpn app file by WhatsApp, Bluetooth and more. It asks for a password first.
- Fixed: the VPN could not start after you uninstalled an app chosen in split tunneling.
- Fixed: with Always-on VPN, AKAvpn keeps trying after the phone restarts instead of giving up when the network is slow.
- Safer: disconnecting from the lock screen needs the phone to be unlocked, and a pasted profile is removed from the clipboard.
- Fixed: switches in Settings could show the wrong position after rotating the phone or changing the color.
- Cancel works at once while connecting, and the menu scrolls when it doesn't fit.

## 1.1
- New app icon and logo.
- Check for updates: Settings › Updates finds a newer AKAvpn, downloads it and opens Android's installer. Your profiles and settings are kept.
- Version history: Settings › Updates lists what changed in each version.
- Redesigned app with Settings for appearance (Dark or Black AMOLED, Carbon, Flat or Glass style, 7 colours, font size).
- Split tunneling, DNS choice, Quick Settings tile, auto-connect, a connection timer and an optional status notification with Disconnect.

## 1.0
- One-tap WireGuard VPN for free Proton VPN profiles: all apps and DNS go through the VPN.
- Says Connected only after the server answers; blocks IPv6 when the server can't carry it.
- Profiles are encrypted with a key in the Android Keystore and never backed up.
