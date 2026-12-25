<p align="center">
  <img src="docs/icon/app_icon_256.png" width="128" alt="AKAvpn logo: a red ribbon A with a pink shield and keyhole">
</p>

# AKAvpn: a personal one-tap WireGuard VPN for Android

AKAvpn is a small Android app for your own phone. You import a WireGuard profile from a free
VPN account (Proton VPN Free), then tap **Connect**. While connected, **all apps and all DNS
lookups** go through the VPN.

- Uses Android's built-in VPN permission and the **official WireGuard library** (`com.wireguard.android:tunnel`).
- Says **Connected** only after the VPN server actually answers (a WireGuard *handshake*). Until then it says **Connecting…**. After 20 seconds with no answer, it turns off and explains why.
- If the server can't carry IPv6, IPv6 is **blocked** while connected, so it can't leak around the VPN.
- Profiles (including your private key) are **encrypted** with a key kept in the phone's Android Keystore. They're never backed up or synced. Deleting a profile erases its keys.
- No ads, no analytics, no traffic logs, no servers of our own, no paid services.
- **Check for updates** in Settings: AKAvpn contacts GitHub when you tap it (and once a day if *Check automatically* is on), downloads the new version and opens Android's installer. Your profiles and settings are kept.

<p>
  <img src="docs/screenshots/welcome.jpg" width="200" alt="Welcome screen">
  <img src="docs/screenshots/disconnected.jpg" width="200" alt="Not connected">
  <img src="docs/screenshots/connecting.jpg" width="200" alt="Connecting">
  <img src="docs/screenshots/connected.jpg" width="200" alt="Connected">
</p>
<p>
  <img src="docs/screenshots/error.jpg" width="200" alt="Error explained in plain language">
  <img src="docs/screenshots/profiles.jpg" width="200" alt="Profiles">
  <img src="docs/screenshots/help.jpg" width="200" alt="Help">
</p>
<p>
  <img src="docs/screenshots/menu.jpg" width="200" alt="The ⋮ menu">
  <img src="docs/screenshots/settings.jpg" width="200" alt="Settings">
  <img src="docs/screenshots/split.jpg" width="200" alt="Split tunneling">
</p>
<p>
  <img src="docs/screenshots/paused.jpg" width="200" alt="VPN paused">
  <img src="docs/screenshots/usage.jpg" width="200" alt="Data usage per day">
  <img src="docs/screenshots/bangla.jpg" width="200" alt="Home in Bangla">
</p>

### What's in the ⋮ menu

| Item | What it does |
|---|---|
| **Settings** | Appearance (Dark / Black AMOLED, Carbon / Flat / Glass style, 7 colour themes, font size), connection, notifications, privacy, updates (check for updates, version history) and about |
| **Servers & profiles** | Switch between your saved WireGuard profiles (switching while connected moves the VPN over) |
| **Import from file** / **Paste from clipboard** / **Scan QR code** | Add a profile from a `.conf` file, copied configuration text or a WireGuard QR code |
| **Split tunneling** | Choose apps that connect directly, outside the VPN (for banking or casting apps that dislike VPNs), or the only apps that use the VPN |
| **Kill switch** | Explains and opens Android's *Always-on VPN* + *Block connections without VPN* |
| **DNS** | Keep your provider's DNS (default) or use Cloudflare, Quad9, Google or AdGuard. Lookups always stay inside the VPN |
| **Data usage** | How much data went through the VPN each day (only amounts; kept on the phone for 60 days) |
| **Leak test**, **Help & guides**, **About AKAvpn** | Check for leaks, step-by-step guides, version and credits |

Also new: a connection timer, an optional status notification with a **Disconnect** button,
a **Quick Settings tile**, a **home screen widget**, auto-connect on launch, and haptic feedback.

### More features

- **Pause** (Home, while connected): turns the VPN off for 5, 15 or 60 minutes, then on again. This phone isn't protected meanwhile. With AKAvpn closed, Android may resume a few minutes late.
- **Connect on unknown Wi-Fi** (Settings › Connection): connects when you join a Wi-Fi network that isn't in **Trusted Wi-Fi networks**. Usually at once; if Android stopped AKAvpn it can take about 15 minutes or longer. Android tells a Wi-Fi's name only to apps with location permission ("Allow all the time"); AKAvpn never reads your location. Without it, AKAvpn connects on every Wi-Fi.
- **Test server speed** (Servers): shows how quickly each server answers and offers the quickest. Works while disconnected. A server that doesn't answer may still work.
- **Rename** (Servers › ⋮ next to a server). A country code in capitals in the name (such as `NL Home`) shows its flag.
- **App lock** (Settings › Privacy): fingerprint, face or phone PIN to open AKAvpn, after 30 seconds away. The widget, tile and notification keep working without it.
- **Kill switch status** (Home › Protection): whether Android really blocks internet without the VPN. Android tells this only while connected, on Android 10 or newer.
- **Language** (Settings › Appearance): English or Bangla. Details of a rejected profile and the version notes are in English only.

> **You don't need a computer.** GitHub builds the app for free in the cloud. You download it
> and install it on your phone in your phone's web browser.

---

## Which free VPN providers work?

I checked each provider's official pages (December 2026) for: **unlimited data**, **no speed cap**,
and **permission to use a third-party WireGuard app**.

| Provider | Free data | Third-party WireGuard app | Works with AKAvpn? |
|---|---|---|---|
| **Proton VPN Free** | Unlimited ("All Proton VPN users, even those on our Free plan, have unlimited bandwidth and data") | Yes, official `.conf` downloads for "any WireGuard client" | ✅ **Yes** |
| Windscribe Free | Not relevant: see next column | Config generator "requires a paid account" | ❌ |
| RiseupVPN | No cap mentioned | OpenVPN-based (Bitmask), no WireGuard files | ❌ |
| Cloudflare WARP (1.1.1.1) | Free tier | Cloudflare publishes no WireGuard file download. Only the unofficial `wgcf` tool makes one, so permission couldn't be verified | ❌ |

Only **Proton VPN Free** met all three requirements, so the app is set up for Proton first.
The app can save and switch between any number of standard WireGuard profiles. You can keep
several Proton servers, or add another provider later if it starts offering WireGuard files.

Honest notes about Proton Free: Proton officially states unlimited data and no speed limit.
Some reviewers report slower speeds at busy times. The free plan also limits which servers you can
pick and how many devices can connect at once (check your account page).
Sources: [Proton: bandwidth](https://protonvpn.com/support/does-protonvpn-have-bandwidth-limit),
[Proton: WireGuard configurations](https://protonvpn.com/support/wireguard-configurations),
[Windscribe: config generators](https://windscribe.com/features/config-generators),
[RiseupVPN](https://riseup.net/en/vpn),
[wgcf (unofficial WARP tool)](https://github.com/ViRb3/wgcf).

---

## Step 1: Get the app onto your phone (about 5 minutes)

You'll need Android 8.0 or newer. Do all of this on your phone.

1. **Open the download page** in your phone's browser (Chrome, Samsung Internet, etc.):
   **https://github.com/abukaiser/AKAvpn-releases/releases/latest**
   *(If the page says "not found", the cloud build hasn't finished yet. Open the repository's
   **Actions** tab, wait for the green tick next to "Build AKAvpn", then try again.)*
2. Under **Assets**, tap the file named like **AKAvpn-1.1.12.apk** (the number is the app version). Your browser may warn that "this type of file can harm
   your device". Tap **Download anyway**. You built this file yourself from this repository.
3. When the download finishes, tap **Open** (or find it in the **Files** app › **Downloads**).
4. Android will say **"For your security, your phone is not allowed to install unknown apps from
   this source."** Tap **Settings**, switch on **Allow from this source**, then go back.
5. Tap **Install**.
   - If **Google Play Protect** says the app is unrecognised, tap **More details** ›
     **Install anyway**. It warns about every app that doesn't come from the Play Store.
     If it asks to send the app for scanning, either answer is fine.
6. Tap **Open**. You'll see **Welcome to AKAvpn** and an **Import VPN profile** button.

**Updating later:** open AKAvpn › ⋮ › **Settings** › **Check for updates**. If there is a newer version,
tap **Update**: AKAvpn downloads it and Android asks "Do you want to update this app?". The first
time, Android asks you to allow installing from AKAvpn (**Allow from this source**). Your profiles and
settings are kept; the VPN turns off during the update, so connect again afterwards.
**Check automatically** (on by default) looks for a new version once a day when you open the app, and asks
before anything is downloaded. **Send the App** shares the installed AKAvpn file (WhatsApp, Bluetooth and
more) after a password; your VPN profiles are never included.
**Settings** › **Version history** shows what changed. Every version is also listed on the
[AKAvpn-releases](https://github.com/abukaiser/AKAvpn-releases/releases) page, newest first.

<details>
<summary>How the cloud build works (optional)</summary>

The file `.github/workflows/build.yml` tells GitHub Actions to build and test the app every time
the code changes. Each build from `main` is published as its own release (`v1.2.N`, with the file
`AKAvpn-1.2.N.apk`), where N is the build number, both in this repository and in the public
[AKAvpn-releases](https://github.com/abukaiser/AKAvpn-releases) repository, which holds only the APKs
and the `latest.json` that the app's *Check for updates* reads. Publishing there needs the repository
secret `RELEASES_TOKEN` (a fine-grained token with *Contents: Read and write* on AKAvpn-releases).
The release notes come from the first section of `app/src/main/assets/whats_new.md`, which must match
the version in `app/build.gradle.kts` (add a `## 1.3` section when you change it to 1.3). Builds from other branches are tested, but aren't published. To rebuild by hand: repository › **Actions** › **Build AKAvpn** › **Run workflow**.

Android only installs an update if it's signed with the same key as the installed app. The first
cloud build creates that key and stores it in the repository's GitHub Actions cache. GitHub deletes
caches that go unused for 7 days. If yours is deleted, the next build gets a new key, and installing
it will fail with **"App not installed"** or **"package conflicts"**. If that happens, uninstall
AKAvpn, install the new file, and import your profile again.

**Permanent signing key (recommended):** add two repository secrets so the key never
expires. Go to repository › **Settings** › **Secrets and variables** › **Actions** ›
**New repository secret**, and add `AKAVPN_KEYSTORE_BASE64` (the key file, base64-encoded) and
`AKAVPN_KEYSTORE_PASSWORD`. When these are set, the build uses them instead of the cache. Keep a
private copy of the key: losing it means uninstalling and re-importing once.

Building on a computer instead (needs Android Studio or the Android SDK and JDK 17+):
`./gradlew testDebugUnitTest lintDebug assembleRelease`. The file appears in
`app/build/outputs/apk/release/`.
</details>

---

## Step 2: Download your free Proton WireGuard profile (about 3 minutes)

These steps follow Proton's official guide
([protonvpn.com/support/wireguard-configurations](https://protonvpn.com/support/wireguard-configurations)).
Do them in your phone's browser.

1. Go to **https://account.protonvpn.com** and sign in. If you don't have an account, sign up for
   the **Free** plan. No payment details are needed.
2. Open **Downloads** in the menu (tap ☰ if you don't see it), then scroll to **WireGuard configuration**.
3. Fill in the form:
   - **Name**: anything, for example `phone`.
   - **Platform**: **Android**.
   - **VPN options**: leave **VPN Accelerator** on. On the free plan it's the only option.
   - **Server**: pick one of the free servers, or use the recommended one.
4. Tap **Create**, wait a few seconds, then tap **Download**. A small file ending in **.conf** is
   saved to your **Downloads** folder.

🔒 **This file contains your private key. Treat it like a password.** Don't paste it into chats
(including this one), email it or upload it anywhere. AKAvpn reads it directly from your phone.
If it ever leaks, delete that configuration in your Proton account and download a new one.

---

## Step 3: Import the profile

1. Open **AKAvpn** and tap **Import VPN profile**.
2. In the file picker, open **Downloads** and tap the `.conf` file.
3. You'll see **Profile imported**, plus a note such as *"This server doesn't support IPv6, so IPv6
   is blocked while you're connected."* That's expected for Proton.
   You can also tap **Scan QR code** if your provider or computer shows a WireGuard QR code.
4. **Delete the downloaded `.conf` file** from your Downloads folder. AKAvpn now has its own
   encrypted copy.

If something is wrong with the file, AKAvpn tells you what in plain language. For example:
"This is an OpenVPN file, not WireGuard", "This profile doesn't set a DNS server", or
"The private key is damaged".

## Step 4: Connect

1. Tap **Connect**.
2. The first time, Android asks **"Connection request: AKAvpn wants to set up a VPN connection…"**.
   Tap **OK**.
3. The status shows **Connecting… (waiting for the server to answer)**, then **Connected** in green,
   with "Last reply from server: …" and how much data this session has used.
4. A 🔑 key icon appears in your status bar. That's Android confirming a VPN is active.
5. Tap **Disconnect** to go back to your normal connection.

**More profiles:** tap **Import another profile** (for example, a second Proton server). Tap a
profile in **Your profiles** to select it. If you're connected, the VPN switches to it.
**Delete** removes the profile and its encrypted keys from the phone.

### Recommended: turn on the kill switch

Android has a built-in kill switch. It also starts the VPN automatically after a restart.
1. Open **Settings › Network & internet › VPN** (Samsung: **Settings › Connections › More connection
   settings › VPN**).
2. Tap the ⚙️ next to **AKAvpn**.
3. Turn on **Always-on VPN** and **Block connections without VPN**.

After a restart it keeps trying until the network is ready. With this on, no app can reach the internet unless AKAvpn is connected. This includes the brief
moment while you switch profiles. AKAvpn connects your selected profile when Android starts it.

---

## The five-minute test

Do this once after setting up, and again any time you want peace of mind. Use your phone's browser.

**Before you start (VPN off, on Wi-Fi):**
- [ ] Open **https://ipleak.net** and write down the **IP address** and the **ISP/location** shown at
      the top. That's your normal connection.
- [ ] In **Settings › Network & internet › Private DNS**, choose **Automatic** (or **Off**) for this test.
      If it's set to a provider name such as `dns.google`, Android sends DNS to that provider
      instead of Proton.

**1. Public IP changes (1 min)**
- [ ] In AKAvpn tap **Connect** and wait for **Connected**.
- [ ] Reload **https://ipleak.net**. The IP and location should now be the Proton server's country,
      **not** the IP you wrote down. ✅ = different IP.

**2. DNS leak (1 min)**
- [ ] On **https://ipleak.net**, scroll to **DNS addresses**. You should **not** see your home
      internet provider or mobile carrier.
- [ ] Optional second opinion: **https://www.dnsleaktest.com** › **Standard test**. The servers listed
      should belong to Proton (or Proton's data-centre provider), not your own provider.

**3. IPv6 leak (1 min)**
- [ ] Open **https://test-ipv6.com**. With Proton Free it should say **"No IPv6 address detected"**,
      and the IPv4 address shown should be the Proton one. ✅ = no IPv6 from your own provider.
      ❌ If it shows an IPv6 address from your real provider, IPv6 is leaking. Tell me what it says.

**4. Wi-Fi → mobile data (1 min)**
- [ ] Keep AKAvpn connected and **turn Wi-Fi off**.
- [ ] AKAvpn may briefly show **Connecting…**, then **Connected** again within a few seconds.
- [ ] Reload **https://ipleak.net**. You should still see the Proton IP, not your mobile carrier.
- [ ] Turn Wi-Fi back on and check once more.

**5. Disconnect restores normal internet (1 min)**
- [ ] Tap **Disconnect**. The status shows **Not connected** and the 🔑 icon disappears.
- [ ] Reload **https://ipleak.net**. Your original IP (the one you wrote down) is back, and websites load normally.

If every box is ticked, you're done. 🎉

---

## Troubleshooting

| What you see | What to do |
|---|---|
| **"The server didn't respond within 20 seconds"** | Try the other network (Wi-Fi or mobile data). Some networks block VPNs. Otherwise, download a configuration for a different Proton free server. If you deleted the configuration in your Proton account, download a new one. |
| **"Couldn't find the VPN server's address"** | You're offline. Check Wi-Fi or mobile data. |
| **"VPN permission not given"** | Tap Connect again and choose **OK**. If no window appears, another VPN app is set to Always-on. Turn it off in Settings › VPN. |
| **"Android turned the VPN off"** | Another VPN app started, or you disconnected from the phone's settings. Tap Connect again. |
| **"This saved profile couldn't be unlocked"** | This can happen after changing the phone's screen lock or restoring a backup. Delete the profile and import it again. |
| **Connected but some sites don't load** | Disconnect and connect again. If it continues, try another Proton server. |
| **"App not installed" when updating** | See "How the cloud build works" above: uninstall, install the new file, re-import. |

## What's inside (for the curious)

```
app/src/main/java/com/akavpn/app/
  config/ProfileValidator.kt  checks a .conf file, explains problems, forces "all traffic + DNS through the VPN"
  data/SecureBox.kt           AES-256-GCM encryption with a non-exportable Android Keystore key
  data/ProfileStore.kt        saves encrypted profiles in private, never-backed-up app storage
  data/UsageStore.kt          bytes per day, on this phone only
  vpn/VpnController.kt        starts/stops/pauses WireGuard, waits for a real handshake, 20 s timeout
  system/                     notification, tile, widget, Wi-Fi auto-connect, ping
  ui/MainActivity.kt          the screen: Home, Profiles and Help tabs
app/src/main/res/             layouts, colours, icons, logo, fonts (Nunito + Lexend)
app/src/test/...              unit tests and screen render tests (Robolectric)
docs/screenshots/             pictures of every screen: the render tests save them to app/build/screenshots/,
                              then they are scaled to 540 px wide and copied here by hand
docs/icon/                    the app icon and logo: 1024 × 1024 px foreground, monochrome and background
.github/workflows/build.yml   free cloud build + test + publish to the "latest" release
```

How "no leaks" is enforced:
- Every imported profile is rewritten to `AllowedIPs = 0.0.0.0/0, ::/0` with exactly one server,
  so Android sends **all** IPv4 and IPv6 traffic into the tunnel. Per-app rules in the file are removed;
  only your own choice in Split tunneling applies.
- When the server has no IPv6 address (Proton Free), IPv6 still goes into the tunnel, which can't
  carry it. It's blocked instead of leaking.
- A DNS server from the provider is required. Profiles without one are rejected.
- `PersistentKeepalive = 25` is added if missing, so the first handshake happens immediately and
  mobile networks don't silently drop the connection.
- Backups and device transfer are disabled for the app's data.

The screen pictures are made by the render tests (`./gradlew testDebugUnitTest`). The tests write
full-size versions to `app/build/screenshots/`.

License note: fonts Nunito and Lexend are under the SIL Open Font License (see `licenses/`). The QR scanner is ZXing (Apache-2.0). The WireGuard library is © WireGuard LLC under the Apache-2.0 license.
"WireGuard" is a registered trademark of Jason A. Donenfeld. AKAvpn is not affiliated with
WireGuard or Proton.
