# GT Performance 0.5.19 beta

GT Performance is an independent, read-only dashboard and logger for the Kia Forte GT. The initial test setup is a 2023 Forte GT, OBDLink LX, Android 12 or newer, and a compatible Gen5W radio that already runs NEMESIS. Tell us what hardware you have if your setup differs.

## Install while parked

1. Extract the beta download on a computer. Copy **GT-Performance-Phone-0.5.19.apk** to the phone and open it from Downloads. Follow Android’s installer prompts.
2. For a dedicated NEMESIS test USB, extract **GT-Performance-Radio-0.5.19-NEMESIS-USB.zip** to its root. The root should contain **NEMESIS.data** beside **packages**. If your USB already has a menu, use a separate test USB to preserve it.
3. With the radio started, insert the test USB. Open the NEMESIS package store, select **USB**, then select **GT Performance 0.5.19** and install.
4. These beta installers use a different signing certificate from the private test builds. Update an existing public beta installation in place. If either installer finds a private build already installed, export and save its logs first and report the installer message so we can help with the transition.

## Run the first test

1. Pair the OBDLink LX and Kia display with the phone. Open **GT Performance** on both devices. On the phone, open **Scanner & display** and select the LX and Kia. Choose **Forte GT** and leave **7-DCT · manual starts only** off for the first run.
2. On the phone, tap **Start drive**. On the radio, tap **RELAY** if needed. Look for **Kia linked** on the phone, then check that the radio shows live RPM at idle.
3. Take one short normal drive. Once parked, tap **End drive → Export logs to Downloads** on the phone. Pick the **Latest** session and check for the ZIP in Downloads.
4. On the radio, choose **SETUP → Export CSV → Copy saved diagnostics to USB**. Wait for **USB export complete**. The diagnostic CSV is under **Forte-OBD-Logs**.
5. Fill out **BUG-REPORT.md** if anything fails. Share a description in the group and offer the logs privately. Raw exports can contain device and session information.

**Known behavior.** Automatic starts use engine-only monitoring. Manual 7-DCT testing is optional for the supported Forte GT and LX. At a stop the transmission may show **TCM ready** with gear blank. Factory signals are experimental. The package was verified on a PC and still needs first-install and in-car validation on the pilot hardware.
