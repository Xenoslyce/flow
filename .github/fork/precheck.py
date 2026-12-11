#!/usr/bin/env python3
"""Compile the whole app and run its unit tests locally, before a push.

CI is slow to find a missing import or a test fake that lacks a new method. This compiles every
main and test source with kotlinc against the exact classpath CI used (the flow-classpath artifact
from a test build run with classpath=true), then runs the unit tests for what changed.

  precheck.py fetch <run id>     download that run's flow-classpath artifact
  precheck.py [--tests changed|all|none] [--base REF]

Environment: FLOW_CLASSPATH (bundle folder), FLOW_KOTLINC (kotlinc home), FLOW_KTLINT (ktlint jar).
"""

import argparse
import os
import re
import shutil
import subprocess
import sys
import time
import zipfile
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
BUNDLE = Path(os.environ.get("FLOW_CLASSPATH", "/root/scratch/flow-classpath"))
KOTLINC = Path(os.environ.get("FLOW_KOTLINC", "/root/scratch/kc/kotlinc"))
KTLINT = Path(os.environ.get("FLOW_KTLINT", "/root/scratch/ktlint/ktlint-cli-1.8.0-all.jar"))
OUT = Path(os.environ.get("FLOW_PRECHECK_OUT", "/root/scratch/precheck-out"))
MAIN_SOURCES = ["app/src/main/java", "app/src/github/java", "app/src/debug/java"]
TEST_SOURCES = ["app/src/test/java", "app/src/testGithub/java"]
# Gradle's own inputs: when these change after the bundle was made, its classpath may be stale.
BUILD_FILES = ["gradle/libs.versions.toml", "app/build.gradle.kts", "build.gradle.kts", "settings.gradle.kts"]


def run(cmd, **kw) -> subprocess.CompletedProcess:
    return subprocess.run(cmd, text=True, capture_output=True, **kw)


def fetch(run_id: str) -> None:
    listing = run(
        [
            "gh", "api", f"repos/Xenoslyce/flow/actions/runs/{run_id}/artifacts",
            "--jq", '.artifacts[] | select(.name=="flow-classpath") | .id',
        ]
    )
    artifact = listing.stdout.strip()
    if not artifact:
        sys.exit(f"Run {run_id} has no flow-classpath artifact.")
    archive = BUNDLE.with_suffix(".zip")
    with open(archive, "wb") as sink:
        got = subprocess.run(["gh", "api", f"repos/Xenoslyce/flow/actions/artifacts/{artifact}/zip"], stdout=sink)
    if got.returncode != 0:
        sys.exit("Download failed.")
    if BUNDLE.exists():
        shutil.rmtree(BUNDLE)
    with zipfile.ZipFile(archive) as z:
        z.extractall(BUNDLE)
    archive.unlink()
    sha = run(["gh", "api", f"repos/Xenoslyce/flow/actions/runs/{run_id}", "--jq", ".head_sha"]).stdout.strip()
    (BUNDLE / "source.txt").write_text(f"{run_id} {sha}\n")
    print(f"Bundle from run {run_id} ({sha[:9]}) is in {BUNDLE}")


def entries(name: str, main_out: Path | None = None, test_out: Path | None = None) -> list[str]:
    paths = []
    for line in (BUNDLE / name).read_text().splitlines():
        if not line:
            continue
        if line == "@MAIN_CLASSES@":
            if main_out:
                paths.append(str(main_out))
        elif line == "@TEST_CLASSES@":
            if test_out:
                paths.append(str(test_out))
        else:
            paths.append(str(BUNDLE / line))
    return paths


def changed_files(base: str) -> list[str]:
    committed = run(["git", "diff", "--name-only", f"{base}...HEAD"], cwd=REPO).stdout.split()
    working = run(["git", "status", "--porcelain"], cwd=REPO).stdout.splitlines()
    files = set(committed) | {line[3:].strip() for line in working}
    return sorted(f for f in files if (REPO / f).exists())


def stale_warning() -> None:
    source = BUNDLE / "source.txt"
    if not source.exists():
        return
    sha = source.read_text().split()[1]
    changed = run(["git", "diff", "--name-only", sha, "--", *BUILD_FILES], cwd=REPO).stdout.split()
    if changed:
        print(f"! Build files changed since the bundle was made ({', '.join(changed)}); fetch a new one.")


def kotlinc(name: str, module: str, sources: list[str], classpath: list[str], out: Path, extra: list[str]) -> bool:
    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)
    plugins = [f"-Xplugin={BUNDLE / p}" for p in (BUNDLE / "plugins.txt").read_text().split()]
    options = []
    for line in (BUNDLE / "plugin-options.txt").read_text().splitlines():
        if line and not line.startswith("#") and ":" in line:
            options += ["-P", f"plugin:{line}"]
    free = [a for a in (BUNDLE / "free-args.txt").read_text().splitlines() if a]
    argfile = OUT / f"{name}.args"
    args = [
        "-d", str(out), "-jvm-target", "17", "-no-stdlib", "-no-reflect", "-module-name", module,
        "-classpath", os.pathsep.join(classpath), *plugins, *options, *free, *extra, *sources,
    ]
    argfile.write_text("\n".join(f'"{a}"' if " " in a else a for a in args))
    started = time.time()
    env = dict(os.environ, JAVA_OPTS="-Xmx10g -Xss8m")
    result = run([str(KOTLINC / "bin" / "kotlinc"), f"@{argfile}"], env=env)
    errors = [line for line in (result.stdout + result.stderr).splitlines() if line.startswith("error:") or re.match(r"^\S+\.(kt|java):\d+:\d+: error", line)]
    print(f"{name}: {'ok' if result.returncode == 0 else 'FAILED'} in {time.time() - started:.0f}s")
    if result.returncode != 0:
        shown = errors or (result.stdout + result.stderr).splitlines()[-30:]
        print("\n".join(shown[:60]))
    return result.returncode == 0


def test_classes(test_out: Path, only_packages: set[str] | None) -> list[str]:
    classes = []
    for root in TEST_SOURCES:
        for source in (REPO / root).rglob("*.kt"):
            text = source.read_text(errors="ignore")
            if "@Test" not in text:
                continue
            package = re.search(r"^package\s+([\w.]+)", text, re.M)
            name = f"{package.group(1)}.{source.stem}" if package else source.stem
            if only_packages is not None and (package.group(1) if package else "") not in only_packages:
                continue
            if (test_out / (name.replace(".", "/") + ".class")).exists():
                classes.append(name)
    return sorted(classes)


def run_tests(classes: list[str], main_out: Path, test_out: Path) -> bool:
    if not classes:
        print("tests: none to run")
        return True
    classpath = os.pathsep.join(entries("test-runtime.txt", main_out, test_out))
    jvm = [a.replace("@BUNDLE@", str(BUNDLE)) for a in (BUNDLE / "test-jvm.txt").read_text().splitlines() if a]
    jvm = [a for a in jvm if not a.startswith("-Xmx")] + ["-Xmx4g"]
    shards = [classes[i::3] for i in range(3)]
    started = time.time()
    procs = [
        subprocess.Popen(
            ["java", *jvm, "-cp", classpath, "org.junit.runner.JUnitCore", *shard],
            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, cwd=REPO / "app",
        )
        for shard in shards if shard
    ]
    ok = True
    for proc in procs:
        output, _ = proc.communicate()
        summary = [line for line in output.splitlines() if line.startswith(("OK (", "Tests run:"))]
        if proc.returncode != 0:
            ok = False
            failures = re.split(r"\n(?=\d+\) )", output)
            print("\n".join(f[:1500] for f in failures[1:16]))
        print("  " + " ".join(summary))
    print(f"tests: {'ok' if ok else 'FAILED'} ({len(classes)} classes) in {time.time() - started:.0f}s")
    return ok


def main() -> None:
    if len(sys.argv) > 2 and sys.argv[1] == "fetch":
        fetch(sys.argv[2])
        return
    parser = argparse.ArgumentParser()
    parser.add_argument("--tests", choices=["changed", "all", "none"], default="changed")
    parser.add_argument("--base", default="fork/omega")
    args = parser.parse_args()
    if not BUNDLE.exists():
        sys.exit(f"No classpath bundle at {BUNDLE}. Run a test build with classpath=true, then: precheck.py fetch <run id>")
    OUT.mkdir(parents=True, exist_ok=True)
    stale_warning()
    changed = changed_files(args.base)
    ok = True

    kotlin = [f for f in changed if f.endswith((".kt", ".kts"))]
    if kotlin and KTLINT.exists():
        lint = run(["java", "-jar", str(KTLINT), "--relative", *kotlin], cwd=REPO)
        problems = [line for line in lint.stdout.splitlines() if ".kt" in line]
        print(f"ktlint: {'ok' if not problems else 'FAILED'} ({len(kotlin)} files)")
        if problems:
            ok = False
            print("\n".join(problems[:40]))

    main_out, test_out = OUT / "main", OUT / "test"
    main_sources = [str(REPO / d) for d in MAIN_SOURCES if (REPO / d).exists()]
    main_sources += [str(BUNDLE / f) for f in (BUNDLE / "main-generated.txt").read_text().split()]
    if not kotlinc("main", "app_githubDebug", main_sources, entries("main-classpath.txt"), main_out, []):
        sys.exit(1)
    test_sources = [str(REPO / d) for d in TEST_SOURCES if (REPO / d).exists()]
    test_sources += [str(BUNDLE / f) for f in (BUNDLE / "test-generated.txt").read_text().split()]
    test_classpath = entries("test-classpath.txt", main_out)
    if not kotlinc("test", "app_githubDebugUnitTest", test_sources, test_classpath, test_out, [f"-Xfriend-paths={main_out}"]):
        sys.exit(1)

    if args.tests != "none":
        packages = None
        if args.tests == "changed":
            packages = set()
            for f in changed:
                if f.endswith(".kt") and (REPO / f).exists():
                    found = re.search(r"^package\s+([\w.]+)", (REPO / f).read_text(errors="ignore"), re.M)
                    if found:
                        packages.add(found.group(1))
        ok = run_tests(test_classes(test_out, packages), main_out, test_out) and ok
    print("precheck: " + ("ok" if ok else "FAILED"))
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
