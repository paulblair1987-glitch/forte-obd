**0.4.4 update**  See the [physical LX findings](validation/LX-20261215.md), [parked C/F procedure](PARKED-TEST.md) and [local checks](validation/results-0.4.4.md). Tests A through E remain available. F is a one-shot comparison on an already bonded LX. Earlier pairing guidance applies only when unpaired.

# Forte OBD 0.4.3 parked LX test

The update keeps package `com.fortegt.obd` and the original signer. Export any remaining sessions you want to keep before installing. Install the signed 0.4.3 update through the NEMESIS USB Package Store. Open **Forte OBD → Setup** and check the version at the top. Stay parked in P. Keep the update stick available for one export at the end. The LX's blue indicator should flash rapidly during each new pairing attempt.

## Shortest useful sequence

1. With the car parked and the LX powered, pair it to the S25+ and check idle RPM through the official OBDLink app. Note whether a confirmation appeared and whether RPM arrived. Disconnect the OBDLink app, then turn Bluetooth off on the phone and unplug the AAWireless Two. Move the NEMESIS stick to the radio’s USB data port if needed.
2. On the radio open **Setup → BT Tests → Show Android system bars**. If the test menu closes, reopen it. Briefly press Pair on the LX. Choose **A · Explicit pairing → Scan**, wait for **SCAN COMPLETE**, then select **OBDLink LX**. Accept the matching Android pairing confirmation if one appears. If the app shows `LIVE`, stay with this path and complete the live check below.
3. If A fails, briefly press Pair again and choose **B · Secure RFCOMM → Scan**, wait for the scan to finish and select the LX. If Android prompts, accept the confirmation. B closes after the socket opens. If it says `SECURE RFCOMM PASSED`, choose **C · Already paired → OBDLink LX** to run the live OBD checks. C offers only existing Android bonds and performs no new scan.
4. If no bond forms, try **E · Last selected, no scan** after a fresh brief Pair press. E uses the last adapter selected in 0.4.3. If the A/E result suggests a scan race, repeat E with **Discovery settle delay → 2 seconds** and record the result. Use **D · Inspect services** as a separate test after the connect attempts. If window behavior is still unclear, repeat the same method once with **Use fullscreen**, leaving phone Bluetooth and AAWireless in the same state for comparison.
5. Before leaving the car, tap **Setup → Export CSV → Copy saved diagnostics to USB**. Wait for **Saved to USB**. The default folder is **Forte-OBD-Logs**. Bring the stick back once with all the CSVs. Useful notes are the phone result, whether the blue light flashed rapidly, and whether you saw a pairing dialog or a notification on the radio.

## Interpret results

| Result | What it establishes | Next action |
| --- | --- | --- |
| Phone pairs and reads RPM | LX and its link to the Forte work through another Bluetooth host | Continue on the radio with phone Bluetooth off and AAWireless unplugged |
| Phone also fails to pair | The LX has not passed its reference test | Check power and rapid blue pairing light, then use OBDLink's documented troubleshooting before interpreting the radio failures |
| A succeeds after idle or E succeeds without a scan | A direct Android pairing path works under these conditions | Repeat after a normal vehicle restart and compare Bluetooth event timing before concluding discovery was causal |
| AOSP reason 5 appears | The reported code corresponds to discovery in progress in AOSP 4.4.2 | Compare `initial_discovery`, the finished event, the idle check and the 2 s option |
| Pairing request appears only with system bars visible | Prompt or notification presentation affects the result in that configuration | Repeat with the same conditions and compare request variant plus focus events |
| B opens and C reaches live data | Secure socket pairing and already-paired direct OBD work | Verify readings, logs and restart/reconnect before promoting that path |
| B times out and A/E return to `NONE` | The tested application paths fail before serial and vehicle commands | Review reason and pairing-request evidence. If an authorized Android log is available, match its timestamp to the CSV |
| D returns the SPP UUID | Android reported an SPP advertisement or cache entry | Test B or C for actual socket operation |
| D times out | Service lookup was inconclusive | Continue interpreting pairing and socket traces independently |

## Live-data and restart check

After **`LIVE`**, compare steady RPM with the cluster and verify **0 mph** while parked. In Setup check which supported temperatures and pressures are fresh. MAP and BARO are absolute pressure. The dashboard can calculate boost/vacuum only when both are fresh. Record a one-minute Logger session and export it through History. After a normal restart, verify **Reconnect** brings readings back. Reconnect AAWireless and check that normal phone calling, audio and wireless Android Auto work while parked.

## Optional phone comparison with the same application

The signed 0.4.3 APK can be considered for an ordinary S25+ install where supported by the phone's app policies. Disconnect and close the official OBDLink app before attempting the same **B → C** tests in Forte OBD. The phone comparison is an optional control. The 1920 × 720 layout is designed for the head unit, so menu fit on the S25+ remains unverified.
