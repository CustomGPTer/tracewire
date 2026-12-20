# Tracewire security

This page explains how Tracewire watches your phone's connections without sending them anywhere, in plain terms, with pointers to the code so anyone can check it.

## How it works

Tracewire uses Android's VPN feature to see every connection your apps make, but the "VPN" exists only on your phone. Traffic is passed straight on to the internet; there is no Tracewire server.

## What Tracewire records

- For each connection: the app, the address, the server name the app asked for (TLS SNI or HTTP Host) and how much data moved. It does not read the contents of encrypted connections.
- Country, network owner and tracker lookups use lists inside the app (`assets/geo.bin`, `assets/trackers.tsv`). Lookups never leave the phone.
- History stays on the phone, protected by an optional fingerprint or screen-lock check. Screens are hidden from screenshots and the recent-apps preview, and Android backup is switched off.

## What goes online

Your apps' own traffic, passed on unchanged, and DNS through the provider you choose. Tracewire's update check reads torusapps.com's app list and checks its Ed25519 signature (`TorusLinks.kt`). Tracewire does not start by itself after a restart, so it can't switch off another VPN without you knowing.

## Permissions

VPN, usage access (data use per app), the list of installed apps (to name them), notifications and a quick-settings tile. No adverts, trackers or analytics.

## Check the APK matches this code

Every release is checked automatically: the **Verify release** workflow builds Tracewire from this source and compares every file inside the published APK with its own build. The only files allowed to differ are the signature files, which only the original signing key can make, and Android's start-up speed hints in `assets/dexopt/`, which the build tools write slightly differently on each machine. You can run the same check yourself with `.github/verify_apk.py`.

## Reporting a problem

If you find a security problem, please email **hello@torusapps.com** with "Tracewire security" in the subject, rather than opening a public issue. Reports are read by the developer, and confirmed issues are fixed and credited (with your permission) on torusapps.com.
