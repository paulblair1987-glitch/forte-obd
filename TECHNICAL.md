# Technical notes and data validity

## Read-only OBD

Bluetooth Classic RFCOMM SPP UUID 00001101-0000-1000-8000-00805F9B34FB. ELM setup commands limited to ATE0/ATL0/ATS0/ATH0/ATSP0. Engine telemetry uses Mode 01 with an allowlist. The manual phone-only 7-DCT option also uses the single read-only TCM request in Dct.java when enabled for the Forte GT. No DTC clearing, arbitrary diagnostic commands, PID guessing or ECU writes. Sequential transactions wait for `>` prompt. A valid zero is displayed; unsupported, malformed, conflicting, missing or expired values are blank/dash. Headerless support bitmap responses are unioned; conflicting data replies are rejected, not arbitrarily selected. This does not identify responder ECU; if conflicting or header-format issues occur, use logs to design a header-aware follow-up. Mode 01 discovery follows advertised continuation bits through 0xE0, stopping if continuation absent or no valid bitmap returned.

| PID | Value | Poll interval after reply | Expiry after last valid reply |
|---|---|---:|---:|
| 0C | RPM | 180 ms | 1500 ms |
| 0D | Speed mph | 180 ms | 1500 ms |
| 0B | MAP absolute psi | 180 ms | 1500 ms |
| 33 | Barometric absolute psi | 5000 ms | 12000 ms |
| 05 | Coolant F | 3000 ms | 9000 ms |
| 0F | Intake F | 3000 ms | 9000 ms |
| 11 | Absolute throttle % | 800 ms | 2200 ms |
| 0E | Timing advance degrees | 800 ms | 2200 ms |
| 62 | Actual engine torque % | 800 ms | 2200 ms |
| 63 | Reference torque Nm | 15000 ms | 35000 ms |
| A4 | Actual gear status and/or gear ratio | 800 ms | 2200 ms |

The scheduler selects earliest due supported PID; never promises the target rate. UI redraw is nominal 5 Hz; OBD readings have independent arrival times. Diagnostics rates = (valid sample count - 1) / time between first and last successful samples; no-data intervals between successful samples lower the rate. A4 ratio rate is separate from the raw status code; if ratio is not supported the ratio field can show no valid reply even if A0 gear status is present. Actual gear code is shown separately in diagnostics and CSV. A stale displayed value is replaced with a dash. Boost = standard downstream manifold absolute pressure minus fresh barometric pressure; not the upstream sensor in the described Anyscan capture. No fallback to assumed 14.7 psi. Display scales -15 to +30 psi and 0–8000 RPM are visual choices, not calibrated limits or warnings; numeric readings remain unclamped.

## Gear

A4: A bit 0 indicates status availability; B bits 4–7 contain the status code; A bit 1 indicates ratio availability; C/D encode ratio /1000. Record raw bytes, status and ratio independently. Use ECU gear code only if valid and agrees with road-ratio estimate; ratio-only matched gear explicitly says ECU ratio. Never label a fallback as actual. Vehicle speed is unsigned; first/reverse overall gearing is nearly identical, so first gear is withheld unless a valid A4 gear ratio specifically confirms first. Below 8 mph, RPM below 900, skew >650 ms, uncertain ratio or shift: dash. Need at least 3 distinct RPM/speed sample pairs and 600 ms stable ratio, error <=7.5%, with separation from the next candidate; abrupt >5.5% change resets. This is a conservative heuristic, not guaranteed shift detection; DCT clutch slip, tire sizes and asynchronous samples can still cause error. Standard A4 support on the Forte remains unknown.

Kia lists GT DCT ratios of 3.643, 2.174, 1.826, 1.024, .809, .854 and .717, with 4.696 reverse. Final drives are 4.643 for 1/2/4/5 and 3.611 for 3/6/7/reverse. The estimator uses the nominal circumference from Kia's 225/40R18 specification. Actual rolling circumference and gear detection still need validation against stable gear logs. [Kia 2023 Forte specifications](https://www.kiamedia.com/us/en/models/forte/2023/specifications)

## Horsepower

Engine HP (ECU estimate) = (PID 62 / 100 × PID 63 in Nm × RPM) / 7120.909. Both torque channels and RPM must be fresh, positive and RPM/actual torque skew <=1 s. ECU indicated torque is model-derived, may not reflect modifications, and is not dyno-measured crankshaft horsepower. Negative/zero torque or stopped engine suppresses estimate.

Wheel HP (acceleration estimate) = [mass × acceleration + mass × g × Crr + .5 × air density × CdA × speed²] × speed / 745.699872. SI units. Assumptions: 3380 lb total (provisional 3080 lb vehicle + 300 lb driver/gear; editable in Setup), Crr .012, CdA .68 m², air density 1.225 kg/m³, flat road, no wind, no rotational inertia correction, no drivetrain-loss conversion. Least-squares slope of fresh OBD speed over 1.5–3.5 s with >=4 samples, max sample gap 1.2 s, >=3 mph gain, >15 mph current speed and plausible positive acceleration (0.3–8 m/s²). Suppresses stale or insufficient data. Unsigned speed/quantization, hills, wind, tires and sampling lag limit validity. Wheel HP may lag; not a dyno replacement. Do not perform acceleration tests on public roads. Demo numbers are illustrative, not derived from a real run.

## References consulted

- DCT ratios, final drives, nominal tire size and maximum listed GT DCT curb weight of 3,079 lb. [Kia 2023 Forte specifications](https://www.kiamedia.com/us/en/models/forte/2023/specifications)
- Standard PID decoding reference: https://www.csselectronics.com/pages/obd2-pid-table-on-board-diagnostics-j1979
- A4 status/ratio reference: https://pelican.clutch.engineering/cars/saej1979/parameters and https://lemon-manuals.la/Volkswagen/2022/Taos%20S%2C%20AWD/Repair%20and%20Diagnosis/Transmission/Transmission%20Control%20Systems/Generic%20Scan%20Tool%20%28General%20Information%29/St%20Generic%20Scan%20Tool%20%28General%20Information%29/Diagnostic%20Modes%2001%20-%200A/Diagnostic%20Mode%2001%20-%20Read%20Current%20System%20Data/ (use manufacturer-specific data only as cross-check of standard fields, not proof of Kia support); https://racechrono.com/forum/d/2150-2150.

## Bluetooth diagnostics in 0.4.1

BluetoothAttempt tracks one selection with separate pairing, inspection and serial phases. Android device type is a report from the platform. Unknown or LE does not automatically disable a normal connection. A fresh attempt has a new CSV writer even when bonding fails. Missing bond-state extras stay unknown. Pairing that succeeds in the background requires a foreground reconnect. The serial worker owns log completion after handoff. Timers check attempt identity, terminal state and the normal session generation. Android broadcasts carry no per-request ID. An overlapping broadcast from the same adapter during a subsequent retry cannot always be attributed precisely. Resolve any outstanding system prompt first.

Inspect BT uses getUuids and fetchUuidsWithSdp. It records ACTION_UUID only for the selected device, with a 12 second application deadline. Android may return cached or incomplete information. The list is the union of UUIDs seen during this attempt. Only an exact match for the standard serial UUID is labeled SPP. The normal Connect path reads cached information and may observe a broadcast during pairing, but never waits for service enumeration. The socket lookup remains authoritative. No BLE client, XTOOL protocol implementation or phone bridge is included.

A failure during bonding occurs before ELM setup. A timeout is not proof of a particular protocol. Service discovery and Bluetooth device type cannot prove ELM compatibility. The fresh input count uses the same freshness windows as the gauges. A valid zero counts. LIVE still requires only one fresh primary response at entry.

[Android BluetoothDevice reference](https://developer.android.com/reference/android/bluetooth/BluetoothDevice) covers createBond, ACTION_BOND_STATE_CHANGED, getType, getUuids, fetchUuidsWithSdp, ACTION_UUID and createRfcommSocketToServiceRecord.
