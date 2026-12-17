"""Verify the active NEMESIS USB menu, nested metadata and expected package versions."""
import argparse
import configparser
from pathlib import Path, PurePosixPath
from zipfile import BadZipFile, ZipFile

def manifest(text):
    # NEMESIS permits quoted descriptions to continue without indentation.
    # Indent these lines for ConfigParser, leaving catalog and identity fields strict.
    descriptions = {"short-desc", "detailed-desc", "changelog"}
    lines = []
    continued = False
    for line in text.splitlines():
        if continued:
            lines.append(" " + line)
            continued = not line.rstrip().endswith('"')
        else:
            lines.append(line)
            key, sep, value = line.partition("=")
            value = value.strip()
            continued = bool(sep and key.strip() in descriptions and
                             value.startswith('"') and not value[1:].endswith('"'))
    if continued:
        raise ValueError("Unterminated quoted NEMESIS description")
    cfg = configparser.ConfigParser(interpolation=None)
    cfg.read_string("\n".join(lines))
    return cfg

def validate(root, expected):
    root = root.resolve()
    active = manifest((root / "NEMESIS.data").read_text(encoding="utf-8-sig"))
    packages = {}
    referenced = set()
    for name in active.sections():
        if not name.startswith("package."):
            continue
        relative = active[name]["path"].strip()
        path = PurePosixPath(relative)
        if path.is_absolute() or ".." in path.parts or "\\" in relative or ":" in relative:
            raise ValueError(f"Unsafe catalog path: {relative}")
        target = (root / relative).resolve()
        if not target.is_relative_to(root) or not target.is_file():
            raise ValueError(f"Catalog package missing: {relative}")
        if target in referenced:
            raise ValueError(f"Repeated catalog path: {relative}")
        referenced.add(target)
        with ZipFile(target) as archive:
            bad = archive.testzip()
            if bad:
                raise ValueError(f"Corrupt entry: {relative} / {bad}")
            meta = manifest(archive.read("NEMESIS.data").decode("utf-8-sig"))["nemesis"]
            identity = meta["id"]
            version = meta["package-version"]
        if identity in packages:
            raise ValueError(f"Duplicate catalog package ID: {identity}")
        packages[identity] = (version, relative)
    if not packages:
        raise ValueError("No package entries in active USB menu.")
    for identity, version in expected.items():
        found = packages.get(identity)
        if found is None or found[0] != version:
            raise ValueError(f"{identity}: menu must resolve to version {version}; found {found}")
    return packages

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", type=Path)
    parser.add_argument("--expect", action="append", default=[], metavar="ID=VERSION")
    args = parser.parse_args()
    try:
        expected = dict(arg.split("=", 1) for arg in args.expect)
        packages = validate(args.root, expected)
    except (OSError, ValueError, KeyError, configparser.Error, BadZipFile) as exc:
        parser.exit(1, f"USB menu check failed: {exc}\n")
    for identity, (version, path) in packages.items():
        print(f"{identity} {version}  {path}")

