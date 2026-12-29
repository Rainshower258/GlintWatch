# GlintWatch · 寻光哨

[简体中文](README.md) · **English**

GlintWatch helps you decide where to look more closely in a room. Use your Android phone’s camera to look for infrared (IR) lights and lens reflections. A magnetometer and nearby wireless signals can help you narrow down an area. A bright spot, device name or strong signal alone cannot confirm a camera. A clear scan can still miss an offline device.

**[Download the Android APK](https://github.com/Rainshower258/GlintWatch/releases/latest/download/GlintWatch.apk)** · [Release notes](https://github.com/Rainshower258/GlintWatch/releases)

## Install and get started

1. On Android 8.0 or later, download `GlintWatch.apk` and open it from Downloads. If prompted, allow the app opening this file to install it. You can revoke that permission afterward.
2. Start with **Physical → IR & lenses → Start camera**. Allow camera access. You can do this check without joining the room’s Wi-Fi.
3. **Quick scan** on the Home tab actively checks devices on the local network. **Only use it on networks you own or have explicit permission from the administrator to scan.** On shared or hotel Wi-Fi without permission, use the Physical tab.

## Choose a language

Tap the gear in the top right and open **Settings → App language**. If the app opens in Chinese, look for **设置 → 应用语言** and select **English**.

- **System default** uses Simplified Chinese if Chinese is the phone’s first language. All other languages default to English.
- **简体中文** and **English** apply immediately and stay selected after a restart. Choose **System default** to follow the phone again.

The preference stays on your phone and requires no extra permission. Device names, saved rules, logs and existing reports keep their original text. Choose a language before scanning for consistent results throughout a session. To upgrade from 1.0, install the new APK over the existing app.

## Check a room

### Test the camera with an infrared remote

Dim the lights and select **Front IR**. Point an infrared TV remote at the front camera. Hold down a button and release it. If a bright spot appears and disappears with the button press, the camera can see that remote’s IR light under these conditions. If you see nothing, try **Rear IR**. A Bluetooth-only remote won’t work for this test.

Leave sensitivity at **Standard** and move the phone slowly. When a bright spot appears, hold still, turn on the lights and identify the object. Indicator LEDs can also show up in a dark room. Try **Low** sensitivity if you see too many spots.

### Check reflections and magnetic fields

Select **Flashlight** on the same screen. Aim the rear camera at the surface and move the phone slightly from side to side. Watch whether the glint comes from glass, a screw or a small opening. Turn on the room lights to inspect it. Leave suspicious objects in place. Never cover, touch or dismantle smoke detectors, sprinklers or outlets.

For a second check, open **Physical → Magnetic → Start scan**. Hold the phone still away from metal until the baseline settles. Move slowly along the surface. If the reading stays high in one place, move away and repeat the same path. Speakers, magnetic accessories and steel inside walls can produce similar changes.

### Narrow down an area with wireless signals

- **Nearby devices.** Open **Network → Wi-Fi** or **Network → Bluetooth** and tap **Start scan**. Grant the requested permissions. If the list is empty, check that the radio is on. Android 8–11 requires location permission for Bluetooth scans. Wi-Fi results may also require Location to be on. Signals can come from adjoining rooms.
- **Track a signal.** Tap **Track** on a device. Hold the phone in the same position, walk a few steps and pause. Compare readings at several places and inspect areas where the signal stays stronger. Walls and your body affect the readings. Signal strength cannot give a precise distance or direction.
- **Authorized local networks.** Use **Network → LAN → Start scan** to check the current private network. **Quick scan** also summarizes nearby wireless findings. The app skips LAN checks when mobile data or a VPN is the active network. Client isolation can hide devices even on the same Wi-Fi.

### Review findings and export a report

Tap **Mark as mine** on a device you have identified as yours. Tap **Watch** to flag one for review. Manage both groups under **Records → My lists**. Watchlist matches are shown separately and do not add to the independent score.

Open **Records → Reports** and leave **Redact details (recommended)** on. Choose **Markdown** for reading or **JSON** for processing. Tap **Share** beneath a saved redacted report to choose a recipient. Redacted reports keep the assessment and module summaries while omitting device identifiers and free text. Review original files before using **Save original**. They may contain nearby device names, addresses and service responses.

The [detailed user guide in Chinese](docs/USER_GUIDE.md) covers remote-control tests, permissions and common blind spots.

<details>
<summary>Verify the APK and build from source</summary>

The Android package name is `com.glintwatch`. Run `apksigner verify --print-certs GlintWatch.apk` to inspect the release certificate. Its SHA-256 fingerprint is `b8987d9deccda25c89dd18eb4f7023512903c40ad07f7eced26778d1765ea4a9`.

Install JDK 17 and Android SDK Platform 37. From the repository root, run the following command. On Windows, use `gradlew.bat`.

```sh
./gradlew testDebugUnitTest lintRelease assembleDebug
```

For a signed release, keep your keystore outside the repository. Set `GW_STORE_FILE` to its absolute path, `GW_KEY_ALIAS` to the signing alias, and `GW_STORE_PASS` and `GW_KEY_PASS` to their respective passwords. Run `./gradlew assembleRelease`. The APK is written to `app/build/outputs/apk/release/`. Without signing credentials, the release APK is unsigned.

</details>

The source is licensed under the [Apache License 2.0](LICENSE). See [third-party notices](THIRD_PARTY_NOTICES.md) for component and protocol references.
