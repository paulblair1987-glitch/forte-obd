## GT Performance for iPhone 0.3.0 · Build 10 · Hardware test

[Download the AltStore IPA](https://whiskey6.xyz/gt-performance/downloads/ios-0.3.0-test/GT-Performance-iOS-0.3.0-AltStore.ipa) · [Installation with screenshots](https://whiskey6.xyz/gt-performance/setup/#iphone) · [Send beta feedback](https://whiskey6.xyz/gt-performance/feedback/)

Use iOS 16 or later and AltStore Classic with AltServer on a Windows PC or Mac. This IPA is for testing on an iPhone through AltStore. The GitHub source archives contain the Android reference project. Choose the IPA under Assets for iPhone.

### Changes since 0.2.0

- Filter additional gauges with All, Turbo, Fuel or Health. The filter changes what you see. Your recording mode determines which readings the app requests.
- Choose a saved session in **Drive history and replay**, then tap **Explore drive graphs**. Pick two signals, drag the time slider or press **Play** at 0.25× to 10×. Each graph has its own scale. Missing values and gaps longer than 1.5 seconds break the line.
- Foreground reconnect attempts are limited to two. Stable RPM readings for 30 seconds restore the retry allowance. A disconnect ends the recording. Start a new drive after reconnecting.

### Try the demo first

1. Export important drives before updating. Keep the existing installation. Save **GT-Performance-iOS-0.3.0-AltStore.ipa** to Files. In **AltStore Classic → My Apps → +**, choose the IPA. Confirm **0.3.0** beside the GT Performance logo.
2. Choose **Performance → Try demo → Start drive**. Wait 20 seconds, then tap **End drive**. Open **Explore drive graphs**, play the session and try the time slider.
3. Return to the saved session, tap **Prepare diagnostic ZIP** and save the file. Try **Export latest CSV** too.

### Live test

All 24 Swift tests and simulator checks passed. Installation on a physical iPhone and live Bluetooth behavior still need testing. No purchase is needed for the demo. If you already own the base **Veepeak OBDCheck BLE** or **OBDLink CX**, try the parked test in the installation guide. Check live RPM, a one-minute recording, reconnect, a second recording and export. Send your iPhone model, iOS version, adapter model and any errors. Review files for personal data before sharing.

This build is phone-only. Kia radio relay, 7-DCT monitoring and the Android LX setup are unavailable on iPhone. The Android and Gen5W public beta remains at 0.6.1.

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
