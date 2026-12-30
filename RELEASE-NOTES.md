## GT Performance for iPhone 0.5.3 · build 17 · test release

Use iOS 16 or later with AltStore Classic. Export important drives before updating. [Installation guide](https://whiskey6.xyz/gt-performance/setup/#iphone) · [Kia display setup](https://whiskey6.xyz/gt-performance/setup/#ios-kia)

### What changed

- Performance mode adapts to scanner speed, reserves time for speed, RPM and manifold pressure, and rotates secondary readings. Turn off **Adaptive Performance polling** under **Setup check & recording options** before connecting to use the classic schedule.
- Measured and commanded AFR have separate retry intervals. Changes in pressure or throttle can trigger an earlier check. Missing data alone never triggers FUEL CUT. Returning to the foreground clears old fuel-cut evidence.
- The recorder captures speed and AFR replies directly. The summary reports speed gaps and invalid replies. Timing still requires continuous valid speed readings no more than 500 ms apart.
- Connection troubleshooting includes sample ages, response types, retries, local network path and acknowledgment freshness. Saved display sessions check for a recent reply when resuming. Keep reports private.

### One parked check

Try demo first. End demo, then check live RPM and start a short recording with experimental background Bluetooth enabled. Confirm the phone and optional radio agree. Switch away and return once. Check for gaps, end the drive and save the ZIP. If the display drops out, share the connection diagnostic report privately.

The phone works on its own. Factory radio gauges require compatible Gen5W hardware, NEMESIS and the GT Performance radio app. Keep radio 0.7.3 if already installed. A trusted local connection over Bluetooth PAN or Wi-Fi is required for the iPhone display. Enable remembered pairing on both devices. A changed radio IP may need manual entry. A receiver reply confirms delivery only. Verify the screen directly.

### Test limits

The base Veepeak OBDCheck BLE and OBDLink CX need in-car confirmation on this build. Simulations show faster recovery on responsive links. Slow links can still miss timing windows, some readings may expire and retries can increase when sensors are unavailable. Background Bluetooth depends on iOS and may be interrupted. GPS and motion stay in the foreground. Android remains on 0.7.0.


## iPhone 0.5.2 test and Gen5W radio 0.7.3 beta

Save a trusted pairing on both devices to reconnect after leaving the iPhone app. One-time pairing remains available. The phone records reply timing and reconnect counters. Radio diagnostics include the iPhone link CSV. During live recording the optional Bluetooth background mode can keep sending updates while iOS permits. The Android phone stays at 0.7.0.

### First parked check

Use [iPhone 0.5.2](https://github.com/paulblair1987-glitch/forte-obd/releases/tag/ios-v0.5.2-test) with [radio 0.7.3](https://github.com/paulblair1987-glitch/forte-obd/releases/tag/v0.7.3). [Follow the PAN or Wi-Fi steps](https://whiskey6.xyz/gt-performance/setup/#ios-kia). Select Pair and remember on the radio and enable Remember on the phone. Enter the radio address and private 16-digit code. Confirm changing demo RPM, end demo, then check live RPM. Switch away and return. Use Reconnect saved radio with the new address if it changes. Forget on both devices to revoke pairing. Use a trusted network because other devices can see gauge values.

A tester reported live PAN gauges with the preceding build. Remembered pairing, background delivery and physical reconnection on this release still need in-car confirmation.

## iPhone 0.5.1 test and Gen5W radio 0.7.2 beta

[Installation guide](https://whiskey6.xyz/gt-performance/setup/#ios-kia) · [iPhone 0.5.1](https://github.com/paulblair1987-glitch/forte-obd/releases/tag/ios-v0.5.1-test) · [Radio 0.7.2](https://github.com/paulblair1987-glitch/forte-obd/releases/tag/v0.7.2)

Try the optional foreground Wi-Fi display on a compatible Gen5W with NEMESIS. Check changing demo RPM on the radio before connecting your scanner. The iPhone adds a shareable connection report, startup handling, interrupted-file cleanup and replay expiry corrections. The radio retains session ranges through brief Wi-Fi gaps and uses the phone’s fuel ratio and time-limited fuel-cut estimate. The Android phone stays at 0.7.0. Physical iPhone-to-radio and wireless CarPlay coexistence tests remain open.

## Earlier releases

## GT Performance for iPhone 0.4.1 · Build 12 · Hardware test

[Install with screenshots](https://whiskey6.xyz/gt-performance/setup/#iphone) · [IPA checksum](https://whiskey6.xyz/gt-performance/downloads/ios-0.4.1-test/SHA256SUMS.txt) · [Private feedback](https://whiskey6.xyz/gt-performance/feedback/)

Requires iOS 16 or later, AltStore Classic and AltServer on a Windows PC or Mac. This is an experimental, phone-only build. No radio modification is required. Kia relay and 7-DCT data remain Android-only.

- The simulator and 35 automated tests passed. Physical installation, live RPM and reconnect still need verification. Try the demo first. Please use hardware you already have.
- New since 0.3.0: Dashboard Studio, a live custom view, saved-drive Track Mode, more recording choices and clearer interruption reports. Slow links prioritize RPM and speed. Dashes indicate missing or expired data. FUEL CUT is an estimate.
- 0.4.1 adds connection diagnostics, manual confirmation for some Veepeak names, polling adjustments and improved gauge layout on smaller screens.
- Export existing drives first. Save the IPA to Files. With AltServer reachable, choose AltStore Classic → My Apps → + and select the IPA. Try demo → Start drive → End drive → Export latest CSV. End demo before connecting.
- Stay parked outdoors. Select the base Veepeak OBDCheck BLE or OBDLink CX. Turn on Capture connection diagnostics before Connect scanner. If RPM fails, save Share connection report or a screenshot before disabling capture. Skip BLE+, LX and unknown devices.
- With live idle RPM, record 60 seconds, end and save the CSV and diagnostic ZIP. Disconnect, reconnect once and repeat for 20 seconds. Keep the app visible and unlocked. Interruptions end a segment. Start a fresh recording after reconnect.
- Review files and send privately. Include iPhone, iOS, car, exact adapter, RPM and reconnect result. Omit identifiers and account details. Never submit a demo or parked test to the public leaderboard.

## GT Performance 0.7.0 · Android phone and Kia Gen5W beta

[Installation with pictures](https://whiskey6.xyz/gt-performance/setup/#android) · [Checksums](https://whiskey6.xyz/gt-performance/downloads/0.7.0/SHA256SUMS.txt)

- Android 12+ phone (36) with OBDLink LX. The optional Kia display (47) requires a compatible Gen5W radio with NEMESIS already installed. The radio ZIP contains the GT app only.
- Export and check your logs first. Install the phone APK over the previous public beta. Extract the entire radio ZIP to a dedicated USB, then install from NEMESIS Manager while parked. Stop if you see a signature conflict. Keep the existing app and data.
- Drive history distinguishes interrupted sessions and shows missing data. FUEL CUT needs corroborating signals and can still be unavailable. It is an estimate.
- Design a dashboard while parked. Preview the reduced twelve-slot Kia layout before sending. Review completed recordings in Track Mode. Timing is for closed courses only.
- Replay, package and offline checks passed. An engineering build streamed engine data in a Forte GT. Please check first connection, reconnect and both exports. If the radio waits for the phone, confirm phone readiness before tapping RELAY. Send issues and reviewed logs [privately](https://whiskey6.xyz/gt-performance/feedback/).

GT Performance is independent of Kia, NEMESIS and the scanner vendors.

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
