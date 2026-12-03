"""Record actual APK sizes and native/asset digests, and enforce split parity."""
from hashlib import sha256
from pathlib import Path
from zipfile import ZipFile
import json
import sys


def record(apk, expected_abi, dest):
    with ZipFile(apk) as z:
        bad_member = z.testzip()
        if bad_member:
            raise ValueError(f"APK ZIP integrity failed for {bad_member}")
        entries = z.infolist()
        abis = {e.filename.split("/")[1] for e in entries if e.filename.startswith("lib/") and e.filename.endswith(".so")}
        expected = {"arm64-v8a", "armeabi-v7a", "x86_64", "x86"} if expected_abi == "universal" else {expected_abi}
        if not expected == abis:
            raise ValueError(f"Expected ABIs {expected}, received {abis}")
        if not any(e.filename.endswith(".dex") for e in entries):
            raise ValueError("No compiled Android code in the APK")
        report = {
            "apk_bytes": apk.stat().st_size,
            "dex_bytes": sum(e.file_size for e in entries if e.filename.endswith(".dex")),
            "native_bytes": sum(e.file_size for e in entries if e.filename.startswith("lib/") and e.filename.endswith(".so")),
            "abis": sorted(abis),
            "sha256": sha256(apk.read_bytes()).hexdigest(),
            "payload_sha256": {
                e.filename: sha256(z.read(e)).hexdigest()
                for e in entries if e.filename.startswith(("assets/", "res/", "lib/")) and not e.is_dir()
            },
        }
    dest.write_text(json.dumps(report, indent=2, sort_keys=True) + "\n")
    print(f"{expected_abi}: {report['apk_bytes']:,} APK bytes, {report['dex_bytes']:,} unpacked DEX bytes")


def compare(root):
    baseline = json.loads((root / "universal-baseline" / "inventory.json").read_text())
    variants = ("universal-baseline", "arm64-baseline", "universal-r8", "arm64-r8", "x64-r8", "armv7-r8", "x86-r8")
    print("| Variant | APK bytes | Difference from universal baseline | Unpacked DEX bytes |")
    print("| --- | ---: | ---: | ---: |")
    for variant in variants:
        other = json.loads((root / variant / "inventory.json").read_text())
        payload = {
            p: v for p, v in baseline["payload_sha256"].items()
            if not p.startswith("lib/") or p.split("/")[1] in other["abis"]
        }
        if payload != other["payload_sha256"]:
            diff = sorted(p for p in set(payload) | set(other["payload_sha256"]) if payload.get(p) != other["payload_sha256"].get(p))
            raise ValueError(f"{variant} altered native, asset, or packaged UI resources: {diff[:20]}")
        difference = baseline["apk_bytes"] - other["apk_bytes"]
        print(f"| {variant} | {other['apk_bytes']:,} | {difference:,} | {other['dex_bytes']:,} |")


if __name__ == "__main__":
    if sys.argv[1] == "compare":
        compare(Path(sys.argv[2]))
    else:
        record(Path(sys.argv[1]), sys.argv[2], Path(sys.argv[3]))
