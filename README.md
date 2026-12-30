# GT Performance

GT Performance is an independent, read-only dashboard and drive logger for the Kia Forte GT. The Android phone app reads an OBDLink LX over Bluetooth, records the drive, and relays live readings to the GT Performance app on a compatible Gen5W radio running NEMESIS. The dashboard includes RPM, boost, speed, fueling, and optional 7-DCT telemetry on the tested configuration.

## GT Performance Lab 0.5.0 public beta

[Open Lab](https://whiskey6.xyz/gt-performance/lab/) · [Offline ZIP](https://github.com/paulblair1987-glitch/forte-obd/releases/download/lab-v0.5.0/GT-Performance-Lab-0.5.0.zip) · [Guide](https://whiskey6.xyz/gt-performance/lab/README.md) · [Release notes and checksums](https://github.com/paulblair1987-glitch/forte-obd/releases/tag/lab-v0.5.0)

Try the demo or open a single Android drive ZIP or iPhone Telemetry.csv. Compare two drives, inspect recording gaps, review supported DCT shifts and export a local summary. For offline use, extract the ZIP and open **index.html** in Chrome or Edge. Lab keeps recordings in your browser. Public Track Lab rankings are separate. Use timing only on a closed course.

## iPhone 0.5.3 test build

Performance mode adapts polling to the scanner. The classic schedule remains available in setup. Slow adapters can miss the 500 ms timing window. Export drives before updating. Radio 0.7.3 is unchanged.

[Download the test IPA](https://github.com/paulblair1987-glitch/forte-obd/releases/download/ios-v0.5.3-test/GT-Performance-iOS-0.5.3-AltStore.ipa) · [Installation with screenshots](https://whiskey6.xyz/gt-performance/setup/#iphone) · [Release notes](https://github.com/paulblair1987-glitch/forte-obd/releases/tag/ios-v0.5.3-test)

Build 17 requires iOS 16 or later and AltStore Classic with AltServer on a Windows PC or Mac. Try Demo mode without an adapter. Design a dashboard, record a session, review a saved drive and export a CSV or diagnostic ZIP. The base Veepeak OBDCheck BLE and OBDLink CX are experimental. This build needs physical testing. The optional [Kia display over PAN or Wi-Fi](https://whiskey6.xyz/gt-performance/setup/#ios-kia) requires radio 0.7.3, compatible Gen5W with NEMESIS, a reachable private network and an open radio dashboard. Try demo first. Choose Pair and remember on the radio and enable Remember on the iPhone for automatic reconnect. Background recording is experimental. 7-DCT remains Android-only.

## Android 0.7.0 beta

[Android phone APK](https://github.com/paulblair1987-glitch/forte-obd/releases/download/v0.7.0/GT-Performance-Phone-0.7.0.apk) · [Kia radio USB ZIP](https://github.com/paulblair1987-glitch/forte-obd/releases/download/v0.7.3/GT-Performance-Radio-0.7.3-NEMESIS-USB.zip) · [Installation guide](https://whiskey6.xyz/gt-performance/setup/)

Use Android 0.7.0 with [radio 0.7.3](https://github.com/paulblair1987-glitch/forte-obd/releases/tag/v0.7.3). The repository source is an earlier public reference snapshot.

- [Quick setup and first test](START-HERE.md)
- [Bug-report template](BUG-REPORT.md)
- [GitHub release and downloads](https://github.com/paulblair1987-glitch/forte-obd/releases/tag/v0.7.0)
- [Whiskey Six downloads and leaderboard](https://whiskey6.xyz/gt-performance/)

The first test configuration is a 2023 Forte GT, OBDLink LX, Android 12 or newer, and Gen5W with NEMESIS. Beta signup is open to everyone. Different setups are welcome in feedback, and hardware support is confirmed through testing.

Leave experimental 7-DCT monitoring and factory signals off for the first engine-only test. Use **Share latest run on Whiskey Six** after saving a drive to review peak telemetry in the browser. Published leaderboard results require a closed-course run. Raw logs stay on the device during leaderboard sharing.

Use the stock instrument cluster as your driving reference. Set up the apps and review logs while parked. [Open a GitHub issue](https://github.com/paulblair1987-glitch/forte-obd/issues/new) with the build, configuration, steps, and exact error. Keep VINs and raw logs out of public issues.

## Build and test

Use JDK 17, Python 3, Android SDK platform 36, and Android build tools 36.0.0. Set ANDROID_HOME to the SDK directory and run the PowerShell build from the repository root.

    ./build.ps1

The build runs the desktop checks and writes unsigned APKs to out/. The phone minimum API is 31. The radio minimum API is 19. To build a signed local distribution, pass -Sign, -Keystore, and -Alias for your release key. Use the same signing certificate as the existing installation for an in-place update. Keep keys and passwords outside the repository.

Run the portable regression suite and USB menu test with:

    bash test.sh
    python tools/test_usb_menu.py

The full [virtual vehicle comparison](tools/virtual/README.md) also needs a sibling baseline checkout and local capture data. The repository includes reduced test fixtures and aggregate results. [Technical notes](TECHNICAL.md) and the [CSV schema](CSV-SCHEMA.md) describe the diagnostic paths and exports. [Older validation reports](validation/) cover the earlier direct-radio Bluetooth experiments.
