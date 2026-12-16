# Repository instructions

The editable project root is Forte OBD 0.4.4. See README.md and BLUETOOTH-TEST-MATRIX.md for build and validation procedures. Treat earlier archive snapshots as historical references.

- Preserve com.fortegt.obd, .DashboardActivity and Android minSdk 19 (Gen5W, 1920 x 720 landscape). Java 8 source with API 19-safe runtime calls; audit platform/desugaring compatibility.
- Vehicle communication is read-only, standard Mode 01 and existing explicitly allowed ELM setup commands. No ECU writes, DTC clearing, arbitrary commands or unsupported PID probing.
- Never represent stale/unsupported data as zero. Distinguish estimates, demo, simulated tests, and actual hardware results.
- Keep the single SPP serial session and existing cancellation/timeouts; avoid blocking the UI or polling on logging.
- Run `bash test.sh /tmp/forte-previews` from this root for portable tests/previews. Windows APK build: `./build.ps1` with the SDK documented in README.md. Never create or include a private signing key.
- Use original artwork and all three selectable styles. Verify actual rendered layouts at 1920 x 720.
- Keep setup and test procedures parked; timing for controlled closed-course use only.
- Document build/test results, limitations and signing status. Physical vehicle validation requires an actual head-unit and adapter test.
