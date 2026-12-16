# Parked verification | Forte OBD 0.4.2

## Before connecting

Use the verified original signing certificate and check Setup shows 0.4.2. Park outdoors, transmission in P, parking brake on. Finish diagnostics and switch ignition off before inserting, removing or swapping adapters. Use ignition ON for communication. Optional outdoor idle allows a nonzero RPM check. No driving or active tests are required.

1. Exit Anyscan. Turn Bluetooth off on the S25+ and other remembered clients. Check whether the A30M Bluetooth indicator stops showing a solid blue connection. A phone paired to the radio alone does not establish competition.
2. In Forte OBD open **Setup > Connect > Scan** with Demo off. Let discovery complete, select the A30M and respond only to the normal Android prompt. Avoid guessing a PIN. Allow up to 30 seconds for bonding. Note device type, bond change, createBond result, last success and headline.
3. If live, wait at least 15 seconds, check Fresh inputs and the four rows below, then tap **Disconnect / cancel**. For a failed attempt, record the status. The app saves one CSV for each selected adapter. The performance logger is separate.
4. While disconnected, tap **Inspect BT > Scan**, choose the same A30M and allow up to 12 seconds. Scroll to the UUID list. With the update stick inserted, tap **Setup > Export CSV > Copy saved diagnostics to USB** to copy the Connect and Inspect BT logs together. Check the dialog and verify the files on the PC. If Android offers native peripheral pairing, optionally try it once and then select the paired A30M through Connect. Skip a settings page that only invites phones to find the Kia.
5. End the session and swap adapters with ignition off. Turn ignition on. Keep the phone isolated. Briefly press the LX Pair button and select **Setup > Connect > Scan > OBDLink LX**. Compare results and export. Inspect BT is optional and never required before Connect.
6. Restore the phone's Bluetooth after testing. Keep logs private until you have checked their contents.

## Interpret the last successful step

| Observation | What to check |
|---|---|
| Adapter selected, createBond false | Android declined to start pairing. |
| BONDING to NONE | Android ended the pairing attempt without bonding. The public state does not reveal a specific reason. |
| Pairing timeout | Check for a pending Android prompt before retrying. A late result cannot start a closed attempt. |
| Android bonded, serial failed | Check SPP service availability and competing hosts. ELM setup has not run. |
| SPP socket open or Accepted AT command | Check the next command and response. A rejection is more informative than silence. |
| ELM setup complete | The five initialization checks passed. Check 0100 with ignition on. |
| PID scan complete | Check advertised support and valid replies for each requested PID. |
| Primary PID received | LIVE requires one valid RPM, speed or MAP. Verify all four separately. |
| Inspect displays SPP listed | Android reported the serial service UUID. The service may be cached. This does not verify ELM compatibility. |
| SPP unconfirmed or SDP timeout | Inconclusive. Try normal Connect and compare with the LX. |

A successful LX run establishes the shared path for that adapter. It cannot prove the A30M's protocol. If both adapters fail at the same step, investigate the common layer first.

## Measurement and regression checks

- Verify 0C RPM against the tachometer, 0D speed as a fresh zero, and 0B MAP and 33 BARO as absolute psi. Check that boost equals fresh MAP minus fresh positive BARO. When disconnected, numeric readings clear.
- Confirm Inspect BT never starts polling or recording. Cancel an inspection and verify that a late callback does not change the closed attempt. On a new Connect attempt, verify a new filename. Confirm the previous log remains intact.
- While parked, test switching styles, recording a short idle session, stopping it, History and performance export. Confirm Demo never creates a live log. Check CSV export through the Android picker or external app exports folder. Opening a system picker can stop an active session.
- Verify the Setup controls fit the Gen5W, including the Disconnect button, and confirm service details remain legible when scrolled. Record adapter model and FCC ID, prompt behavior and the final status alongside each CSV.

References: [XTOOL Anyscan manual, sections 2.5 and 2.6 and FAQ Q1](https://www.xtooltech.com/official/product_document/1655462903934.pdf) and [LX Quick Start Guide, steps 4 and 5](https://www.obdlink.com/wp-content/uploads/2023/05/obdlink_lx_qsg_interactive_20210615_1127.pdf).
