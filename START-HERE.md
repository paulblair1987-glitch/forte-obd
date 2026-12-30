# GT Performance · Android 0.7.0, Kia 0.7.3, iPhone 0.5.3 beta

GT Performance is an independent, read-only dashboard and logger for the Kia Forte GT. The initial test setup is a 2023 Forte GT, OBDLink LX, Android 12 or newer, and a compatible Gen5W radio that already runs NEMESIS. Tell us what hardware you have if your setup differs.

## iPhone 0.5.3 test build

Performance mode adapts polling to the scanner. The classic schedule remains available in setup. Slow adapters can miss the 500 ms timing window. Export drives before updating. Radio 0.7.3 is unchanged.

[Follow the iPhone guide](https://whiskey6.xyz/gt-performance/setup/#iphone) for AltStore, demo and parked testing. Skip the Android steps. For the optional radio, follow [iPhone over PAN or Wi-Fi](https://whiskey6.xyz/gt-performance/setup/#ios-kia). For failed connections, enable diagnostics before trying again and save the report privately.

## Install Android while parked

1. Download the [phone APK](https://github.com/paulblair1987-glitch/forte-obd/releases/tag/v0.7.0) and optional [radio USB ZIP](https://github.com/paulblair1987-glitch/forte-obd/releases/tag/v0.7.3) separately. Export existing logs before updating. Copy **GT-Performance-Phone-0.7.0.apk** to the phone and open it from Downloads. Follow Android’s installer prompts.
2. For a dedicated NEMESIS test USB, extract **GT-Performance-Radio-0.7.3-NEMESIS-USB.zip** to its root. The root should contain **NEMESIS.data** beside **packages**. If your USB already has a menu, use a separate test USB to preserve it.
3. With the radio started, insert the test USB. Open the NEMESIS package store, select **USB**, then select **GT Performance 0.7.3** and install.
4. These beta installers use a different signing certificate from the private test builds. Update an existing public beta installation in place. If either installer finds a private build already installed, export and save its logs first and report the installer message so we can help with the transition.

## Run the first test

1. Pair the OBDLink LX with the phone. If using the optional display, pair the Kia too. Open **GT Performance** and run **Setup check** on the phone. On the phone, open **Scanner & display** and select the LX and Kia. Choose **Forte GT** and leave **7-DCT** off for the first run.
2. On the phone, tap **Start drive**. If using the optional display, tap **RELAY** on the radio if needed. Confirm live RPM on the phone. With a radio connected, look for **Kia linked** and check the radio RPM too.
3. Take one short normal drive. Once parked, tap **End drive → Export logs to Downloads** on the phone. Pick the **Latest** session and check for the ZIP in Downloads.
4. If using the radio, choose **SETUP → Export CSV → Copy saved diagnostics to USB**. Wait for **USB export complete**. The diagnostic CSV is under **Forte-OBD-Logs**.
5. Fill out **BUG-REPORT.md** if anything fails. Share a description in the group and offer the logs privately. Raw exports can contain device and session information.

## After the first test

- **Interrupted drives.** With auto-export enabled, reopen GT Performance after parking and let the exports finish. Check Downloads for a ZIP starting with **Partial-**. If missing, choose **Export logs to Downloads** and select the drive by time. For an upgrade backup choose **All saved drives** and verify the ZIP before updating.
- **Fueling.** Choose **Mode → Fueling** before recording. **FUEL CUT** is an estimate. A missing reading alone is insufficient. After parking, open **Drive history → Replay & compare** to see shaded intervals. The extracted **Drive-review.html** shows event count and duration.
- **Optional 7-DCT.** Only enable this on the supported 2023 Forte GT dual-clutch setup with an OBDLink LX. Start in Park at idle. Once enabled, it applies to manual and Kia-link starts. Leave it off on manual-transmission cars. Fueling prioritizes AFR over transmission refresh. Slow transmission readings can pause and retry. Factory signals remain experimental.
- **Verification.** The 0.7.0 beta passed offline replay and package checks. Please verify relay reconnect after ending a drive.

The base Veepeak OBDCheck BLE profile is experimental, manual start only, without 7-DCT. See the [installation guide](https://whiskey6.xyz/gt-performance/setup/) for pictures and scanner choices.
