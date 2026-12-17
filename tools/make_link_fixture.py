"""Builds test/fixtures/link-replay.tsv from the exported Forte OBD attempt CSVs.

Usage: python tools/make_link_fixture.py <handoff-root>/evidence/attempts test/fixtures/link-replay.tsv

Only link timing is kept: the elapsed clock, the event kind and the app's own error text.
No Bluetooth address, device name, UUID list or OBD reply is copied. Standard library only.
"""
import csv
import hashlib
import sys
from pathlib import Path

KEYS = {
    "ACTION_ACL_CONNECTED": "ACL_UP",
    "ACTION_ACL_DISCONNECTED": "ACL_DOWN",
    "uuids_broadcast": "UUID",
    "secure_rfcomm": "CONNECT_CALL",
    "socket_error": "SOCKET_ERROR",
    "io_error": "IO_ERROR",
    "outcome": "OUTCOME",
}
PROFILE = {"0 -> 1": "A2DP_CONNECTING", "1 -> 0": "A2DP_DOWN", "1 -> 2": "A2DP_CONNECTED", "2 -> 0": "A2DP_DOWN"}


def main():
    source, target = Path(sys.argv[1]), Path(sys.argv[2])
    out = ["# Derived from the 0.4.3 and 0.4.4 parked-test CSVs of 2026-12-15 by tools/make_link_fixture.py.",
           "# Hardware timing only. Columns: version, attempt, method, elapsed_ms, kind, detail.",
           "# SOURCE lines give the SHA-256 of each original export so the fixture can be re-derived."]
    for path in sorted(source.glob("0.4.[34]/*.csv")):
        with path.open(encoding="utf-8-sig", newline="") as handle:
            rows = list(csv.reader(handle))[1:]
        attempt = path.name[len("Forte-OBD-"):len("Forte-OBD-") + 24]
        method = next(r[4] for r in rows if r[3] == "selected_test").split(" ")[0]
        version = path.parent.name
        out.append("# SOURCE\t%s\t%s\t%s" % (version, attempt, hashlib.sha256(path.read_bytes()).hexdigest()))
        opened = False
        for r in rows:
            elapsed, event, key, value = r[1], r[2], r[3], r[4]
            kind = detail = None
            if key in KEYS:
                kind = KEYS[key]
                detail = value if kind in ("IO_ERROR", "OUTCOME", "SOCKET_ERROR") else ""
            elif key == "selected_A2DP":
                kind, detail = PROFILE.get(value), value
            elif key == "last_success" and value == "SPP socket open":
                kind, detail, opened = "SOCKET_OPEN", "", True
            elif event == "state" and value.startswith("Adapter link ended") and version == "0.4.3":
                # 0.4.3 had no io_error row. The terminal state row is the failure instant.
                kind, detail = "STATE_FAIL", value
            if kind:
                out.append("\t".join((version, attempt, method, elapsed, kind, detail.replace("\t", " "))))
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text("\n".join(out) + "\n", encoding="utf-8", newline="\n")
    print("%s: %d lines" % (target, len(out)))


if __name__ == "__main__":
    main()
