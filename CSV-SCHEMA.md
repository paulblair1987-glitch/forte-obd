# Performance CSV format

The manual logger writes a UTF-8 CSV for each session. The automatic connection CSV remains a separate file with timestamped commands, raw replies, decoded samples and state changes.

| Column | Meaning |
|---|---|
| `kind` | `start`, `sample` or `end` |
| `utc` | Device wall-clock time in UTC with milliseconds |
| `elapsed_ms` | Monotonic milliseconds since recording started. At the footer this describes the elapsed snapshot time, which can include a dropped final snapshot. |
| `session` | User-entered name, in the start row |
| `graph_channels_mask` | Bit mask of displayed channels at start, using the measurement order below with RPM at bit 0 |
| `gear_source` | `ECU reported`, `ECU ratio matched`, `Estimated` or `Unavailable` |
| `a4_raw_hex` | Four A4 payload bytes in hexadecimal while fresh, including availability bits |
| `end_reason` | Session end such as `user_stop`, `connection_ended`, `disconnected`, `app_left`, `storage_limit` or `queue_overflow` |
| `samples_written`, `samples_dropped` | Writer counters in a completed footer |
| `sample_interval_ms` | Minimum interval selected at the start, 200 or 400 ms |

Each measurement has a value and adjacent `_age_ms` column. The fields below are listed in CSV order.

| Field | Unit and source |
|---|---|
| `rpm`, `speed_mph` | rpm and mph, Mode 01 PIDs 0C and 0D |
| `map_psi_abs`, `baro_psi_abs` | Absolute psi, PIDs 0B and 33 |
| `boost_psi_rel` | Relative psi, MAP minus BARO |
| `coolant_f`, `intake_f` | °F, PIDs 05 and 0F |
| `throttle_pct`, `timing_deg` | Percent and degrees, PIDs 11 and 0E |
| `torque_pct`, `reference_torque_nm` | ECU percent torque and reference Nm, PIDs 62 and 63 |
| `a4_ratio`, `a4_status` | ECU transmission ratio and status code, independently flagged by PID A4 |
| `gear` | Forward gear, with provenance in `gear_source` |
| `engine_hp_ecu_est`, `wheel_hp_road_est` | Estimated engine and wheel horsepower, respectively |

A blank value means unavailable at that snapshot. Numeric zero is a valid reading. If a measured value goes stale, its age can still show the time since the last successful reply. Derived channel age reflects the oldest relevant current input, except wheel HP uses the freshest speed sample at the end of its rolling regression window. Select a 200 or 400 ms minimum interval, for up to five or 2.5 snapshots per second. Repeated snapshots may refer to the same ECU reply. Summary statistics operate over valid snapshots, so the count can differ from the number of unique ECU replies.

The graph retains up to 601 samples and breaks the line at blank samples or gaps longer than 650 ms. The bounded write queue terminates a session rather than silently skipping data after overflow. Performance storage defaults to 64 MiB total, with 32 and 128 MiB options and a 16 MiB per-session limit. The logger leaves prior sessions in place. The writer reserves space for a footer when it can. A session missing its footer is shown as interrupted. The provided synthetic CSV includes an intentional signal gap and contains no vehicle data.

## Automatic diagnostic CSV in 0.4.1

A new log begins on adapter selection, including inspection or pairing failure. The header remains `utc,elapsed_ms,event,pid_or_command,value,unit_or_state,raw_reply`. Here elapsed_ms is the device monotonic clock since boot, unlike the manual performance log. Compare differences within a run. UTC reflects the radio clock.

- For event `bluetooth`, pid_or_command is the field name and value is its observation. Fields include operation, family, type, initial_bond, uuids_Cache, uuids_broadcast, createBond, bond_change, fetchUuidsWithSdp, last_success, final_stage, outcome and duration_ms. Only relevant fields appear. Duration is measured from adapter selection.
- Version 0.4.3 also records the test method, adapter class, window and Settings observations, discoverability state and broadcasts, pairing variant, raw bond reason when present, time since pairing began, and ACL link events. The displayed AOSP 4.4.2 bond reason is a reference mapping. A vendor code can be absent or differ. CSVs keep per-attempt operation and outcome fields, and exclude pairing credentials and device addresses.
- The family field uses the selected name as a hint. No full Bluetooth address or serial number is required in those fields. Review raw replies and OS errors before sharing.
- A Connect log may also include state, reply, supported and sample events. Replies record complete responses. A timeout can leave no raw reply. Each attempt has a unique filename. Inspect BT produces only diagnostic metadata.
- Export after disconnection or a terminal failure for a complete file. While connected, a snapshot can omit unflushed rows. Check the CSV line in Setup for storage or queue errors. Export before the next selection.

## Diagnostic CSV additions in 0.4.5

The header and the meaning of every existing field are unchanged. All new rows use event `bluetooth`. None of them contains a device address, a device name, a UUID list beyond what 0.4.3 already wrote, or anything from the vehicle.

Context rows written with every attempt (tests A through G):

| pid_or_command | value |
|---|---|
| `kia_pairing_components` | Whether the factory `com.android.btsettings` package is visible and holds a pairing dialog. 0.4.4 looked only in `com.android.settings`. |
| `adapter_profiles` | Adapter-wide `HEADSET=` and `A2DP=` states from the public API at selection time. 0 disconnected, 1 connecting, 2 connected, 3 disconnecting. Shows whether a phone held a slot. |
| `bonded_summary` | Count of bonded devices by family. Counts only. |
| `radio_uptime_s` | Seconds since the radio started, from the monotonic clock. Every capture before 0.4.5 was taken 75 to 655 seconds after start. |
| `foreground` | Component in front, written once per change while a test is armed or running. Needs `GET_TASKS`. `unavailable (...)` when the radio withholds it. |
| `selected_HFP` | Previous and current state from the radio's hands-free broadcast for the selected adapter. Present only if the radio delivers that vendor broadcast to apps. Absence proves nothing. |
| `stock_bt_activity` | F and G only. One row per factory Bluetooth screen found: component, exported, enabled, permission, entry point, offered. At most 40 rows. |
| `stock_screen_remembered` | F and G only. The factory screen saved by the screen finder, or `none`. |
| `stock_screen_launch` | Written when the app opens a factory screen at the user's request: component and `started` or the exception name. |
| `prestart_cycles` | F only. Kia link cycles seen for the adapter during the 30 second wait, before this app opened anything. |

Rows written by test G (link watch):

| pid_or_command | value |
|---|---|
| `platform_features` | `BLE=` and `USB host=` from the package manager, plus any `connectivity` features the radio declares. |
| `kia_bluetooth` | Factory package versions, matching shared library names, and whether the connection manager client class is visible to a regular app. Names only. Nothing is instantiated or called. |
| `watch_condition` | The radio state the user picked before starting. |
| `watch_plan` | Lead-in and scored duration. |
| `watch_leadin` | Summary of the unscored lead-in. |
| `watch_link_ups` | Link-up notices for the adapter in the scored window. |
| `watch_profile_attempts` | `audio=`, `hands_free=` and `connected=` counts in the scored window. |
| `watch_gaps_ms` | Milliseconds between successive link-ups. |
| `watch_teardown_ms` | Milliseconds from each failed profile attempt to the link-down notice that followed it. |
| `watch_by_screen` | One row per screen that was in front: seconds, link-ups and profile attempts while it was in front. |
| `watch_verdict` | `QUIET`, `KIA AUTO-CONNECT ACTIVE`, `LINK ACTIVITY WITHOUT PROFILE BROADCAST`, `PROFILE ACTIVITY WITHOUT START` or `NOT SCORED`. Early stops are always unscored. |
| `watch_scored_ms` | Observed duration after lead-in. Require 90000 for a complete run. |
| `watch_profile_other` | Disconnected, disconnecting or unrecognized profile notices. |
| `watch_link_downs`, `watch_uuid_count` | Link-down and UUID notices observed during scoring. |

Rows written when a serial open or stream fails:

| pid_or_command | value |
|---|---|
| `io_error` | As before, now followed by `watchdog=` (this app's own reply deadline closed the socket) and `partial=` (up to 24 printable characters that arrived before the failure, with `\r` and `\n` spelled out). |
| `link_loss` | Written after the one second post-close observation. The first word is stable for tools; the rest is supporting timing. |

`link_loss` classes:

| First word | Meaning |
|---|---|
| `LOCAL` | The app closed the socket: stop, time limit, reply timeout or an oversized reply. |
| `KIA_AUTOCONNECT_TEARDOWN` | A Kia hands-free or audio attempt on this adapter ended at most 400 ms before the stream was lost. Recorded hardware delays were 87 to 127 ms. |
| `KIA_TEARDOWN_DURING_OPEN` | The same signature while the socket was still opening. |
| `PROFILE_ATTEMPT_NEARBY` | A Kia profile broadcast 400 to 5000 ms before the loss. Reported without attributing the loss. |
| `LINK_DOWN_WITHOUT_PROFILE_ACTIVITY` | Android reported the link down, with no profile broadcast in the prior five seconds. |
| `STREAM_ENDED_NO_LINK_EVENT`, `OPEN_FAILED_NO_LINK_EVENT` | No profile broadcast and no link-down notice in the observation window of up to one second. |

The KIA labels indicate timing correlations only. A class is a reading of what Android reported to this app. It is not a controller trace. A missing broadcast is inconclusive, and the radio may withhold broadcasts from apps.
