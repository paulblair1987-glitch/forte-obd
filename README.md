# GT Performance

GT Performance is an independent, read-only dashboard and drive logger for the Kia Forte GT. The Android phone app reads an OBDLink LX over Bluetooth, records the drive, and relays live readings to the GT Performance app on a compatible Gen5W radio running NEMESIS. The dashboard includes RPM, boost, speed, fueling, and optional 7-DCT telemetry on the tested configuration.

## 0.5.13 beta

- [Quick setup and first test](START-HERE.md)
- [Bug-report template](BUG-REPORT.md)
- [Offline regression results](validation/0.5.13-regression.md)

The first test configuration is a 2023 Forte GT, OBDLink LX, Android 12 or newer, and Gen5W with NEMESIS. Beta signup is open to everyone. Different setups are welcome in feedback, and hardware support is confirmed through testing. This repository contains the source. Testers receive the signed installer bundle separately.

Automatic drives use engine-only monitoring. For the tested Forte GT and LX, optional 7-DCT monitoring starts on manual drives after the parked checks. When the TCM reports the stationary first/first pattern, the dash can show **TCM ready** with the actual gear blank. Factory signals are experimental. The 0.5.13 regression run passed 216 paired polling trials. Independent installs and in-car operation are part of the first tester round.

Use the stock instrument cluster as your driving reference. Set up the apps and review logs while parked. [Open a GitHub issue](https://github.com/paulblair1987-glitch/forte-obd/issues/new) with the build, configuration, steps, and exact error. Keep VINs and raw logs out of public issues.

## Build and test

Use JDK 17, Python 3, Android SDK platform 36, and Android build tools 36.0.0. Set ANDROID_HOME to the SDK directory and run the PowerShell build from the repository root.

    ./build.ps1

The build runs the desktop checks and writes unsigned APKs to out/. The phone minimum API is 31. The radio minimum API is 19. To build a signed local distribution, pass -Sign, -Keystore, and -Alias for your release key. Use the same signing certificate as the existing installation for an in-place update. Keep keys and passwords outside the repository.

Run the portable regression suite and USB menu test with:

    bash test.sh
    python tools/test_usb_menu.py

The full [virtual vehicle comparison](tools/virtual/README.md) also needs a sibling baseline checkout and local capture data. The repository includes reduced test fixtures and aggregate results. [Technical notes](TECHNICAL.md) and the [CSV schema](CSV-SCHEMA.md) describe the diagnostic paths and exports. [Older validation reports](validation/) cover the earlier direct-radio Bluetooth experiments.
