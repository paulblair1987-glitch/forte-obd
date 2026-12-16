# Forte OBD 0.4.3 verification

- The Windows build compiled the APK with SDK 36 and D8 min API 19. Android packaging tools reported `com.fortegt.obd`, version 0.4.3, versionCode 8, minSdk 19 and `.DashboardActivity`.
- Desktop checks passed for bond state and reason capture, unrelated devices, cancellation and late events, service lookup, existing bonds, discovery shutdown, missing finish broadcasts and timeout. The secure socket test verified zero bytes written and no application-initiated bond. The existing OBD and poll tests, performance logger checks, and USB export checks passed. The serial suite used eight simulated scenarios. Synthetic telemetry included 800 RPM and 0 mph.
- APK alignment and v1 and v2 signing verified. The certificate matched the working 0.4.2 APK. The signed APK inside the NEMESIS package matched the signed workspace build and the copy read back from CCNC_APPS. Six prior exported CSVs were verified against their pre-update hashes.
- Bluetooth tests on the actual Gen5W, Android pairing UI, live RPM, supported ECU readings, logging, and reconnect after restart are pending. The PC's ADB device list was empty during this work.

Reproduce the desktop checks with `bash test.sh` or `.\build.ps1` from the project directory. The parked test sequence is in [BLUETOOTH-TEST-MATRIX.md](../BLUETOOTH-TEST-MATRIX.md).
