## GT Performance 0.6.1 Android and Kia Gen5W beta

[Installation with pictures](https://whiskey6.xyz/gt-performance/setup/) · [Whiskey Six downloads](https://whiskey6.xyz/gt-performance/)

Export your saved drives before updating. Install the phone APK on Android 12 or newer while parked. For the optional radio display, use the matching radio USB ZIP on a compatible Gen5W radio already running NEMESIS. Extract the ZIP to a dedicated USB drive. Open NEMESIS Manager, select USB and choose GT Performance 0.6.1. Public beta users can update in place. Private test installations use a different certificate. Use the attached installers for this version. GitHub's source archives contain the earlier public reference code.

### Changes

- Fueling mode prioritizes measured and commanded AFR. With experimental 7-DCT enabled, transmission readings update less frequently to give the engine more polling time.
- Both screens show **FUEL CUT** during supported deceleration events. This is an estimate from fresh engine signals and upper-limit readings on both lambda channels. A missing reply alone still leaves a blank. A valid numeric reading clears the estimate.
- Drive reports show the count and duration of recorded estimates. The elapsed-time replay graph shades the affected RPM samples. Older recordings retain their original event history.
- Opted-in DCT monitoring can pause after three slow valid cycles and try again up to twice with fresh engine data. Incomplete transmission cleanup still stops the session.
- LX startup allows more settling time on a quick restart and after a long failed connection. The first adapter prompt has more time to arrive.
- A connection loss shortly after both engine and vehicle speed reach zero can be marked as a likely shutdown. Interrupted logs remain partial. With automatic export enabled, reopen the phone app after a drive to finish pending exports and check Downloads.

### Testing

Offline replay, synthetic timing and package checks cover software behavior. In-car validation of this beta is pending. Start with an engine-only session and check live RPM while parked. For an optional 7-DCT session, select the LX and start in Park. After parking, end the recording and check the ZIP in Downloads. Include the connection details and the partial ZIP if a session stops unexpectedly. Review logs for sensitive data before sharing.

This update covers Android and Gen5W. The public iPhone test build is unchanged.


## GT Performance 0.5.26 Android and Gen5W beta

[Installation with pictures](https://whiskey6.xyz/gt-performance/setup/) · [Whiskey Six downloads](https://whiskey6.xyz/gt-performance/)

Download the **Phone APK** for Android 12 or newer. The **Radio NEMESIS USB ZIP** is optional and needs a compatible Kia Gen5W radio already running NEMESIS. Export saved drives first. Update both apps while parked. Use the attached installers for this beta. The GitHub source archives contain the older public reference code.

### Changes since 0.5.19

- Improved LX startup retries and recovery when the radio reconnects. After a drive, check the connection details to see how far startup got.
- Open **Setup check** to check permissions, pairing, selected devices and log storage. If a saved device disappears, choose it again or switch to phone only.
- Radio setup explains how to distinguish phone recording from the separate radio logger.
- The installation guide now suggests steps for your phone, scanner and display.

The OBDLink LX is the tested Android adapter. The base Veepeak OBDCheck BLE profile is experimental, requires a manual start and does not support 7-DCT. Live RPM was recorded on a 2023 Forte GT with the LX. Automatic retries can still occur. The paired public installs and radio recovery still need in-car confirmation. iPhone remains a separate 0.2.0 test build.

## Previous Android beta 0.5.19

Android open beta. Share the latest completed run from the phone app, approve the proposed results on Whiskey Six, then view your placement. Publishing is for closed-course runs. The original drive stays on the phone. The radio adds an experimental Factory signals page. RPM, speed and boost show drive min/max. Desktop regression and package checks passed. The updated radio display and reconnect behavior still need an in-car check.
