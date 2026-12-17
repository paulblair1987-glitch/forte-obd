from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile
from validate_usb_menu import validate

with TemporaryDirectory() as scratch:
    root = Path(scratch)
    new = root / "packages" / "release-0.5.13.zip"
    new.parent.mkdir()
    with ZipFile(new, "w") as z:
        z.writestr("NEMESIS.data", '[nemesis]\nid=com.fortegt.obd\n'
                   'detailed-desc="Features:\n- Gauges\n- DCT"\npackage-version=0.5.13\n')
    menu = root / "NEMESIS.data"
    def catalog(path):
        menu.write_text(f"[nemesis]\ntype=list\n[package.0]\npath={path}\n")
    def reject(expected, phrase):
        try:
            validate(root, expected)
        except ValueError as err:
            assert phrase in str(err), err
        else:
            raise AssertionError("Invalid catalog passed")
    expected = {"com.fortegt.obd":"0.5.13"}
    catalog("packages/release-0.5.12.zip")
    reject(expected, "Catalog package missing")
    with ZipFile(root / "packages/release-0.5.12.zip", "w") as z:
        z.writestr("NEMESIS.data", "[nemesis]\nid=com.fortegt.obd\npackage-version=0.5.12\n")
    reject(expected, "menu must resolve to version 0.5.13")
    catalog("../outside.zip")
    reject(expected, "Unsafe catalog path")
    catalog("packages/release-0.5.13.zip")
    assert validate(root, expected)["com.fortegt.obd"][0] == "0.5.13"
print("PASS USB catalog resolves expected version and rejects both forms of stale menu")

