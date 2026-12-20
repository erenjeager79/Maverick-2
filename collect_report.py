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


def test_failure_details(log_path: str) -> str:
    """Extract Gradle 'X > y FAILED' blocks with their assertion messages."""
    if not os.path.exists(log_path):
        return ""
    lines = open(log_path, errors="replace").read().splitlines()
    out = []
    i = 0
    while i < len(lines):
        line = lines[i]
        if " FAILED" in line and ("Test" in line or "#" in line):
            out.append(line.strip())
            j = i + 1
            while j < len(lines) and j - i <= 14 and (
                lines[j].startswith("    ") or lines[j].startswith("\t")
            ):
                out.append(lines[j].rstrip())
                j += 1
            out.append("---")
            i = j
        else:
            i += 1
    return "\n".join(out[:120])


def lint_error(path: str) -> str:
    """Lint's own error format: 'path:line: Error: message [IssueId]'."""
    try:
        with open(path, encoding="utf-8", errors="replace") as f:
            lines = f.readlines()
    except OSError:
        return "(no file)"
    hits = [ln.rstrip() for ln in lines if ": Error: " in ln or ": error: " in ln]
    if hits:
        return "\n".join(hits[:20])
    return gradle_error(path)


def gradle_error(path: str) -> str:
    """Extract the root message: 'What went wrong' block or first 'e:' line.
    Raw stack-trace tails hide the actual cause (learned from CI run #2)."""
    if not os.path.exists(path):
        return f"(no {path})"
    with open(path, errors="replace") as f:
        lines = f.readlines()
    # Kotlin/compiler errors first
    errs = [l for l in lines if l.startswith("e: ") or l.startswith("w: ")]
    if errs:
        return "".join(errs[:60])
    # Gradle failure block
    text = "".join(lines)
    idx = text.find("What went wrong:")
    if idx >= 0:
        block = text[idx:idx + 3000]
        # cut at next major section
        for marker in ("\nTry:", "\n* Try:", "\n\nFAILURE:", "\nGet more help"):
            p = block.find(marker)
            if p > 0:
                block = block[:p]
                break
        return block
    # fallback: first Caused by
    for i, l in enumerate(lines):
        if "Caused by:" in l:
            return "".join(lines[i:i + 15])
    return tail(path, 25)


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
    bench_apk = sorted(__import__("glob").glob(
        "app/build/outputs/apk/benchmark/*.apk"))
    print("## Benchmark APK (§22/§25, non-debuggable)")
    if bench_apk:
        bsize = os.path.getsize(bench_apk[0])
        import hashlib as _h
        bh = _h.sha256(open(bench_apk[0], "rb").read()).hexdigest()
        print(f"- `{bench_apk[0]}` ({bsize} bytes)")
        print(f"- SHA-256: `{bh}`")
    else:
        print("- (no benchmark APK produced)")
    print()
    print("## lint.log — root error")
    print("```")
    print(lint_error("lint.log"))
    print("```")
    print()
    print("## build.log — root error")
    print("```")
    print(gradle_error("build.log"))
    print("```")
    if status != "SUCCESS":
        print()
        print("## test.log — root error")
        print("```")
        print(gradle_error("test.log"))
        print("```")
        details = test_failure_details("test.log")
        if details:
            print()
            print("## Test failure details")
            print("```")
            print(details)
            print("```")

    # Dependency metadata probe (spec §03) — informs version fixes.
    if os.path.exists("dep-probe.txt"):
        print()
        print("## Dependency probe (official maven metadata)")
        print("```")
        with open("dep-probe.txt") as f:
            print(f.read().strip())
        print("```")

    # Benchmark results produced by :engine:test (SegmentedBenchmarkTest, §12).
    bench = "engine/build/benchmark-results.txt"
    if os.path.exists(bench):
        print()
        print("## Benchmark results")
        print("```")
        with open(bench) as f:
            print(f.read().strip())
        print("```")

    # §10 buffer benchmark (BufferBenchmarkTest) — cwd of the test JVM may
    # be the module or the repo root, so probe both.
    for cand in ("engine/buffer-bench.log", "buffer-bench.log",
                 "engine/build/buffer-bench.log"):
        if os.path.exists(cand):
            print()
            print("## Buffer benchmark (§10)")
            print("```")
            with open(cand) as f:
                print(f.read().strip())
            print("```")
            break


if __name__ == "__main__":
    main()
