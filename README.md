<p align="center"><img src="screens/tracewire-icon.svg" width="96" height="96" alt="Tracewire icon"></p>

<h1 align="center">Tracewire</h1>

<p align="center"><b>See which app talks to which server.</b><br>A free Android app. No adverts, no tracking.</p>

<p align="center"><a href="https://torusapps.com/tracewire/"><b>Download Tracewire APK</b></a> &nbsp;·&nbsp; <a href="https://torusapps.com/apps/">All Torus apps</a> &nbsp;·&nbsp; <a href="https://torusapps.com/tracewire/privacy/">Privacy policy</a></p>

<p align="center"><img src="screens/tracewire-1.webp" width="220" alt="Tracewire screen 1"> <img src="screens/tracewire-2.webp" width="220" alt="Tracewire screen 2"> <img src="screens/tracewire-3.webp" width="220" alt="Tracewire screen 3"></p>

## Open source

Tracewire is free and open source under the [GNU GPL version 3](LICENSE), with the additional terms in [NOTICE](NOTICE). Anyone can read the code, check what it does and build it themselves.

- **Source code:** the [`Tracewire/`](Tracewire/) folder.
- **How it is secured:** [SECURITY.md](SECURITY.md) explains what it protects against and how.
- **Every release is checked:** the [Verify release](../../actions/workflows/verify.yml) workflow builds Tracewire from this code and confirms the published APK matches it file for file (apart from its signature).
- **Forks are welcome,** but they must keep the credit "Based on Tracewire by Jonathan Jackson – torusapps.com" in their About screen, use their own name and icon, and stay under GPL-3.0.
- **Questions and ideas:** [Torus Apps community](https://github.com/CustomGPTer/torus-community/discussions).

### Build it yourself

JDK 21 and the Android SDK:

```
cd Tracewire
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew :app:assembleRelease
python3 ../.github/verify_apk.py Tracewire.apk app/build/outputs/apk/release/app-release-unsigned.apk
```

Without the signing files the build is left unsigned. The last line compares your build with an APK downloaded from torusapps.com or the Releases page.

## About Tracewire

Tracewire shows, live, which app on your phone is talking to which server, who owns it, where it is and how much data it uses. It blocks ads and trackers, with a firewall and encrypted DNS.

### Seeing everything

- **Every connection, live:** Which app opened it, the server's name, its address and port, how much went each way and whether it is still open. Search by app, site, company or country.
- **Who is behind each server:** The company that owns the server and the network it is on, and whether it is advertising, analytics, social media or simply a delivery network.
- **A world map of your data:** See which countries your data travels to, how much each one gets, and which apps send it there.
- **Each app laid bare:** A privacy grade from A to F with plain reasons, the sites and companies it reaches, its activity across the day and its data for the week.

### Protection

- **Block ads and trackers:** One switch stops every app reaching the advertising and analytics companies on the list. If an app misbehaves, let it through on its page.
- **A firewall for every app:** Switch off Wi-Fi, mobile data, roaming, screen-off or background use for any app. Block a site for one app or all of them, or whole countries.
- **Lockdown:** Only the apps you choose can go online. Everything else is cut off until you turn it off. Android's own services keep working.
- **Encrypted DNS:** Website look-ups go encrypted to Quad9, Cloudflare or Mullvad, so your network cannot see or change them. Normal DNS takes over if they cannot be reached.

### Your data

- **Data plan and forecasts:** Set your allowance and billing day. Tracewire shows where you will be by the end of the month, a daily budget and the day you would run out.
- **Alerts that matter:** A new app going online, an app reaching a new country, heavy use in the background, or a jump in data. Each one can be switched off.
- **While you slept:** Each morning: which apps woke up overnight, how much they used and who they talked to.
- **Android's own records:** With Usage access, every app's mobile and Wi-Fi totals for months back, even from before you installed Tracewire.

### Everyday

- **Reports and exports:** A PDF privacy report, a CSV list of every connection for Excel, and a packet capture for Wireshark.
- **Widgets and a tile:** Two home screen widgets with live speed and what was blocked, and a Quick Settings tile to start or stop.
- **App lock:** Optional fingerprint, face or PIN lock, and it can hide Tracewire from the recent apps screen.
- **Your look:** Dark or light, following your phone, with an opening animation you can shorten or switch off.

## Download the Tracewire APK

- **Official download:** [torusapps.com/tracewire](https://torusapps.com/tracewire/), where you confirm you have read the note above before the APK downloads.
- **Needs:** Android 10 or later. **Works on:** phones, tablets, foldables.
- **Updates:** the free [Torus Apps](https://torusapps.com/torusapps/) app installs every Torus app and keeps them up to date.

## Privacy

| Adverts | Trackers | Internet access |
| :---: | :---: | :---: |
| None | None | Yes |

Full details: [privacy policy](https://torusapps.com/tracewire/privacy/) and [terms of use](https://torusapps.com/tracewire/terms/).

---

Tracewire is developed by Jonathan Jackson and is one of the free Android apps at [Torus Apps](https://torusapps.com/), all with no adverts and no tracking. Questions: [hello@torusapps.com](mailto:hello@torusapps.com).

If it's useful to you, you can [buy me a coffee](https://torusapps.com/coffee?from=github). Even one helps, and nothing is ever locked.
