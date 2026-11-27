# Signal Spot

**Find the best place in your home for your phone's mobile signal.** It's useful when a phone is a hotspot or USB-tether modem for a router.

Signal Spot shows your live cellular signal, refreshing every second, in plain words. The real Android and 3GPP term sits beside each one, so you learn what the numbers mean. Walk around, hold still for about 15 seconds at each place, and tap **Save this spot**. The bigger the bar, the better the spot.

<p>
  <img src="screenshots/main.png" width="300" alt="Main screen: network type, signal strength, signal quality, ping">
  <img src="screenshots/details.png" width="300" alt="Ping, tower, best spot so far, saved spots, glossary">
</p>

## What it shows

| Card | Plain meaning | Technical term |
|---|---|---|
| Network | 4G or 5G, and how much of the last minute was on 5G | `NETWORK_TYPE_LTE`, `NETWORK_TYPE_NR` (5G SA), LTE + NR (5G NSA) |
| Signal strength | How strong the tower's signal is here. Closer to 0 is better: -80 great, -100 OK, -110 bad | `LTE rsrp` / `NR ssRsrp` in dBm, 10-second average |
| Signal quality | How clean the signal is: 13+ clean, 5+ OK, under 3 very noisy | `LTE rssnr` / `NR ssSinr` in dB |
| Internet test | Round trip to Google DNS: under 80 ms is good | `ping 8.8.8.8`, average and lost out of the last 10 |
| Tower | Which tower and frequency band you're on | band (`B40`, `n78`…), `ci` / `nci`, `earfcn` / `nrarfcn`, `pci` |
| Best so far | Your best 10-second average, and a hint when you're back at that spot | – |
| Saved spots | Name the place (e.g. "Living room, left corner") and tap Save. Spots stay saved on the phone; the best one is marked ★ best | `rsrp`, `sinr`, `ping` and band saved per spot; long-press to delete |

> The 5G icon in the status bar can mean "this tower supports 5G" even when your data runs on 4G. Signal Spot shows what is really carrying your data.

## Install

Download `SignalSpot.apk` from [Releases](../../releases) and open it on your phone. Allow installs from unknown sources when Android asks.

Or install it with adb, granting the permissions in the same step:

```sh
adb install -r -g SignalSpot.apk
```

**Permissions:**
- Phone (`READ_PHONE_STATE`) for the network type.
- Location (`ACCESS_FINE_LOCATION`), because Android only shows tower and band info to apps with location access. The **Location** switch must also be on to see the Tower card. Signal strength, quality and ping work without it.

Nothing is collected or sent anywhere. The only network traffic is the ping to 8.8.8.8.

Requires Android 10 (API 29) or newer.

## Build from source

The app is one Java file with no libraries and no Gradle, so it builds in a few seconds with the plain SDK tools.

You need:
- JDK 17 or newer
- the Android SDK, with any recent `build-tools` and `platforms/android-*`

```sh
export JAVA_HOME=/path/to/jdk-17        # optional if java is already on PATH
export ANDROID_HOME=/path/to/Android/Sdk # defaults to %LOCALAPPDATA%\Android\Sdk on Windows
bash build.sh                            # -> build/SignalSpot.apk
```

`build.sh` runs these steps: `aapt2 link` → `javac` → `d8` → `zipalign` → `apksigner`. On the first run it creates a local `debug.keystore`. That keystore is not committed, so your build will be signed with your own key.

## Project layout

```
AndroidManifest.xml
src/io/local/signalspot/MainActivity.java   # whole app: UI built in code + 1 s update loop + ping thread
build.sh
screenshots/
```

## Credit

Signal Spot was created by **Prateek Agrawal** ([@devprateekagrawal](https://github.com/devprateekagrawal)).

If you fork it, ship it in your own app, or build on the code, please:

- keep the `LICENSE` file and its copyright line. The MIT License requires this.
- keep the "Signal Spot by Prateek Agrawal" credit line at the bottom of the app screen, or credit the original in your own about screen.
- link back to https://github.com/devprateekagrawal/signal-spot in your README.

A star ⭐ helps others find the project. Thank you!

## License

[MIT](LICENSE) © 2026 Prateek Agrawal
