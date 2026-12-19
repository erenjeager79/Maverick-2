#!/usr/bin/env python3
"""Generate docs/CI_REPORT.md from Gradle logs and JUnit XML (spec §25:
never fabricate — every number comes from real artifacts)."""
import glob
import os
import sys
import xml.etree.ElementTree as ET


def tail(path: str, lines: int = 40) -> str:
    if not os.path.exists(path):
        return f"(no {path})"
    with open(path, errors="replace") as f:
        content = f.readlines()
    return "".join(content[-lines:])


def test_summary() -> str:
    files = glob.glob("engine/build/test-results/test/TEST-*.xml")
    if not files:
        return "(no test result XML found)"
    tests = fails = errors = skipped = 0
    failed_names = []
    for f in files:
        try:
            r = ET.parse(f).getroot()
        except ET.ParseError:
            continue
        tests += int(r.get("tests", 0))
        fails += int(r.get("failures", 0))
        errors += int(r.get("errors", 0))
        skipped += int(r.get("skipped", 0))
        for tc in r.iter("testcase"):
            if tc.find("failure") is not None or tc.find("error") is not None:
                failed_names.append(f"{tc.get('classname')}#{tc.get('name')}")
    out = f"tests={tests} failures={fails} errors={errors} skipped={skipped}"
    if failed_names:
        out += "\nfailed:\n" + "\n".join(f"  - {n}" for n in failed_names)
    return out


def main() -> None:
    status = sys.argv[1] if len(sys.argv) > 1 else "UNKNOWN"
    sha = sys.argv[2] if len(sys.argv) > 2 else "?"
    apk = glob.glob("app/build/outputs/apk/debug/*.apk")

    print(f"# CI Report — {sha[:8]}")
    print()
    print(f"**Status:** `{status}`")
    print()
    print("## Engine unit tests (JUnit XML)")
    print("```")
    print(test_summary())
    print("```")
    print()
    print("## APK")
    if apk:
        size = os.path.getsize(apk[0])
        import hashlib
        h = hashlib.sha256(open(apk[0], "rb").read()).hexdigest()
        print(f"- `{apk[0]}` ({size} bytes)")
        print(f"- SHA-256: `{h}`")
    else:
        print("- (no APK produced)")
    print()
    print("## lint.log tail")
    print("```")
    print(tail("lint.log"))
    print("```")
    print()
    print("## build.log tail")
    print("```")
    print(tail("build.log"))
    print("```")
    if status != "SUCCESS":
        print()
        print("## test.log tail")
        print("```")
        print(tail("test.log", 80))
        print("```")


if __name__ == "__main__":
    main()
