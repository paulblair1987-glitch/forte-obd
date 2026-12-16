# Forte OBD

An experimental read-only performance dashboard for a 2023 Kia Forte GT on the factory Gen5W head unit. It talks to an OBDLink LX over Bluetooth Classic SPP and reads standard Mode 01 vehicle data. The app is packaged for NEMESIS and targets Android 4.4.2/API 19 and a 1920 x 720 display.

![Forte OBD Horizon dashboard with simulated readings](validation/Forte-OBD-0.4.1-horizon-preview.png)

## Hardware status in 0.4.4

The LX paired successfully and one 0.4.3 session returned ten ECU readings. Sustained communication is still unresolved. In the latest 0.4.4 tests, all seven established sessions lost serial reads 87 to 127 ms after the radio reported an A2DP profile failure for the selected LX. Later radio traces show the factory Bluetooth manager issuing disconnect commands during retries. Those controller traces cover separate retries.

Both delayed tests ran with ccNC Settings in the foreground. A comparison using the factory Kia paired-device screen remains open. The current question is whether the factory connection manager can keep an LX paired for secure SPP while skipping its call and media profiles.

- [Bluetooth investigation and earlier tests](BLUETOOTH-INVESTIGATION.md)
- [Physical results and timing from the initial successful connection](validation/LX-20261215.md)
- [Parked test procedure](PARKED-TEST.md)
- [Build verification and simulation results](validation/results-0.4.4.md)

## Build in Windows

Install JDK 17, Python 3, Android SDK platform 36 and build tools 36.0.0. Set `ANDROID_HOME` to the SDK folder. Run from the extracted source folder.

```powershell
.\build.ps1
```

The build runs the JVM, Bluetooth, serial and USB file-copy checks and writes `out/Forte-OBD-0.4.4-unsigned.apk`. Sign locally with the original certificate for an app update. For a local build and package using the existing key and alias, run the following with your original key path.

```powershell
.\build.ps1 -Sign -Keystore 'C:\path\to\original.keystore' -Alias 'forte-obd'
```

The script enables v1/JAR signing for API 19 and prompts locally for the key password. Compare the signer SHA-256 certificate digest with the installed release using `apksigner verify --verbose --min-sdk-version 19 --print-certs` on both APKs. A version or certificate mismatch calls for checking the files before attempting an update. `python package.py SIGNED.apk` validates the app ID, version and presence of v1 entries before creating the nested USB archive. Use `apksigner` for cryptographic verification.

The generated `Forte-OBD-0.4.4-NEMESIS-USB.zip` contains `NEMESIS.data` and `packages/com.fortegt.obd.zip`. Extract those entries to the USB root, then use NEMESIS → Package Store → USB → Forte OBD. `nemesis-layout/` is a noninstallable reference layout.

## Dashboard and logger

While parked, open **Setup → Connect**, choose the OBDLink LX, and allow the scan to finish. Setup displays supported PIDs, sample age, and measured reply rates. **Style** switches between Horizon, Track and GT Obsidian. **Demo** opens synthetic telemetry and the Logger can show synthetic traces.

Open **Logger → Start** once the ECU readings are live. Name the session, return to the dashboard if desired, and check the red REC indicator. **Channels** selects up to three graph lanes and **Range** toggles between 15, 60 and 120 seconds. The recorder captures every available field. Choose **Stop**, then **History** to review a saved trace, scan earlier or later windows, see valid-sample statistics, export a CSV or confirm deletion. **Storage** configures the total cap for new sessions. An existing session keeps its original cap.

The app finalizes performance recording on manual stop, disconnect or leaving the activity. Selecting an adapter in Connect or BT Tests creates a new diagnostic CSV before bonding or service discovery. Insert the NEMESIS update stick and choose **Setup → Export CSV → Copy saved diagnostics to USB** to copy the saved attempt files, including logs from before the update. For a performance recording, use **History → Export → Copy this session to USB**.

The USB dialog displays the path relative to the stick. The normal destination is `Forte-OBD-Logs/`. If the radio restricts top-level writes, USB export tries `Android/data/com.fortegt.obd/files/exports/` on that stick. If neither destination is writable, the dialog reports the failure and the app retains the original logs. **Save elsewhere** still uses the Android picker or the radio's app storage. Opening a system picker may stop the live session.

See [technical notes](TECHNICAL.md) for data validity and [CSV format](CSV-SCHEMA.md) for the recorded fields. The stock instrument cluster remains the driving reference. Configure recording and review sessions while parked.

## Validation

Run `bash test.sh /absolute/path/to/preview-folder` with JDK 17 and Bash to run the JVM tests and generate desktop renders and a labeled synthetic CSV. The PNGs use the same shared layout as the Android app. The [parked test matrix](BLUETOOTH-TEST-MATRIX.md) covers direct pairing and reconnect controls. Files in `validation/` record earlier tests and previews.
