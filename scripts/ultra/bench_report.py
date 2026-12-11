#!/usr/bin/env python3
"""Collects Flow Ultra's benchmark results into one report (docs/ultra/benchmarks.md).

Reads what scripts/ultra/bench.sh produced, whichever parts ran:
  - JVM: app/build/reports/*-benchmark/*.txt, the reports the *BenchmarkTest classes write.
  - APK: the githubNightly APKs, split by what takes the room (code, native code, resources).
  - Device: the macrobenchmark JSON under benchmark/build/outputs.
Writes <out>/results.json (flat: key -> value, unit) and <out>/report.md, and prints the report.
With --baseline, every number also in the baseline gets a before column and a ratio.
Every cost number here is lower-is-better (time, bytes, memory, frame time). The recommendation
quality reports are compared apart, measure by measure: the ones in QUALITY have a direction and
get a verdict, the rest are shown when they move. --root reads another tree's outputs, so a
baseline commit is read with this script's rules.
"""

import argparse
import json
import re
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
JVM_REPORTS = ROOT / "app/build/reports"
APK_DIR = ROOT / "app/build/outputs/apk/github/nightly"
DEVICE_OUTPUT = ROOT / "benchmark/build/outputs"
# JVM reports whose numbers are costs. The others (recommendation quality) are shown, not compared.
COST_REPORT = re.compile(r"(cost|speed|shorts|recap)", re.IGNORECASE)
NUMBER_LINE = re.compile(r"^\s*([A-Za-z][^=:]*?)\s*[=:]\s*([0-9]+(?:\.[0-9]+)?)\s*([A-Za-zµ%/]*)\s*$")
# A quality report's section header: "SERVING (8 refreshes, top-20)", "RETENTION (...)".
SECTION_LINE = re.compile(r"^\s*([A-Z][A-Z ]*[A-Z])(?:\s*\(.*\))?\s*$")
# Which way is better for the recommendation measures that have a clear direction:
# (report, section, label) -> "higher" or "lower". Everything else is shown, never judged.
QUALITY = {
    ("neuro-benchmark/report", "SERVING", "meanSeenRepeatRate (r2+)"): "lower",
    ("neuro-benchmark/report", "SERVING", "meanServedRepeatRate"): "lower",
    ("neuro-benchmark/report", "SERVING", "uniqueServedRatio"): "higher",
    ("neuro-benchmark/report", "SERVING", "meanGroupCoverage"): "higher",
    ("neuro-benchmark/report", "SERVING", "cumulativeGroupCoverage"): "higher",
    ("neuro-benchmark/report", "SERVING", "weakGroupServiceRate"): "higher",
    ("neuro-benchmark/report", "SERVING", "meanNdcg"): "higher",
    ("neuro-benchmark/report", "SERVING", "meanIld"): "higher",
    ("neuro-benchmark/report", "DISCOVERY", "cumulativeGroupCoverage"): "higher",
    ("neuro-benchmark/report", "DISCOVERY", "meanSessionOverlap"): "lower",
    ("neuro-benchmark/learning", "RETENTION", "profileShare after"): "higher",
    ("neuro-benchmark/learning", "RETENTION", "comedyShare after"): "higher",
    ("neuro-benchmark/learning", "REJECTION", "phonk after 3 thumbs-down"): "lower",
    ("neuro-benchmark/learning", "REJECTION", "phonk after 4 not-interested"): "lower",
    ("neuro-benchmark/learning", "REJECTION", "profileShare (top 20)"): "higher",
    ("neuro-benchmark/learning", "THIN TIME BUCKET", "profileShare"): "higher",
    ("ultra-benchmark/rare-word", "HISTORY", "tournamentShare"): "lower",
    ("ultra-benchmark/rare-word", "HISTORY", "minecraftShare"): "higher",
    ("ultra-benchmark/rare-word", "ACCIDENTAL TAPS", "taps"): "lower",
    ("ultra-benchmark/rare-word", "ACCIDENTAL TAPS", "tournamentShare"): "lower",
    ("ultra-benchmark/rare-word", "ACCIDENTAL TAPS", "minecraftShare"): "higher",
    ("ultra-benchmark/rare-word", "MEANT", "chessShare after"): "higher",
    ("music-benchmark/report", "", "quick_picks hitRate@10"): "higher",
    ("music-benchmark/report", "", "blocked leaks"): "lower",
}


def jvm(results, sections):
    reports = sorted(JVM_REPORTS.glob("*-benchmark/*.txt"))
    if not reports:
        return
    lines = ["## JVM benchmarks", "", "Desktop JVM wall time on the CI runner: it compares code with code, not a phone."]
    for report in reports:
        name = f"{report.parent.name}/{report.stem}"
        text = report.read_text().rstrip()
        lines += ["", f"### {name}", "", "```", text, "```"]
        if not COST_REPORT.search(name):
            quality(results, name, text)
            continue
        for line in text.splitlines():
            match = NUMBER_LINE.match(line)
            if match:
                label, value, unit = match.groups()
                key = "jvm." + name + "." + re.sub(r"[^a-z0-9]+", "_", label.lower()).strip("_")
                results[key] = {"value": float(value), "unit": unit or "", "label": f"{name}: {label}"}
    sections.append("\n".join(lines))


def slug(text):
    return re.sub(r"[^a-z0-9]+", "_", text.lower()).strip("_")


def quality(results, name, text):
    """Every number in a recommendation report, keyed by its section, with its direction if known."""
    section, seen = "", {}
    for line in text.splitlines():
        header = SECTION_LINE.match(line)
        if header:
            section = header.group(1).strip()
            continue
        match = NUMBER_LINE.match(line)
        if not match:
            continue
        label, value, unit = match.groups()
        key = f"quality.{name}.{slug(section) or 'top'}.{slug(label)}"
        # A label repeated within a section (a second pass of the same check) gets its own key.
        count = seen[key] = seen.get(key, 0) + 1
        if count > 1:
            key += f"_{count}"
        where = f"{section.lower()}, " if section else ""
        entry = {"value": float(value), "unit": unit or "", "label": f"{name}: {where}{label}"}
        better = QUALITY.get((name, section, label)) if count == 1 else None
        if better:
            entry["better"] = better
        results[key] = entry


def apk_parts(path):
    parts = {"code (dex)": 0, "native libraries": 0, "resources": 0, "assets": 0, "other": 0}
    dex_uncompressed = 0
    with zipfile.ZipFile(path) as archive:
        for entry in archive.infolist():
            name = entry.filename
            if name.endswith(".dex"):
                part = "code (dex)"
                dex_uncompressed += entry.file_size
            elif name.startswith("lib/"):
                part = "native libraries"
            elif name.startswith("res/") or name == "resources.arsc":
                part = "resources"
            elif name.startswith("assets/"):
                part = "assets"
            else:
                part = "other"
            parts[part] += entry.compress_size
    return parts, dex_uncompressed


def apk(results, sections):
    apks = sorted(APK_DIR.glob("*.apk"))
    if not apks:
        return
    lines = ["## APK size", "", "| APK | Size | Code (dex) | Dex unpacked | Native | Resources | Assets | Other |", "|---|---|---|---|---|---|---|---|"]
    for path in apks:
        name = path.stem.replace("app-github-", "").replace("-nightly", "")
        parts, dex = apk_parts(path)
        total = path.stat().st_size
        results[f"apk.{name}.bytes"] = {"value": total, "unit": "B", "label": f"APK {name}"}
        results[f"apk.{name}.dex_bytes"] = {"value": dex, "unit": "B", "label": f"APK {name}: dex unpacked"}
        for part, size in parts.items():
            key = re.sub(r"[^a-z]+", "_", part).strip("_")
            results[f"apk.{name}.{key}_bytes"] = {"value": size, "unit": "B", "label": f"APK {name}: {part}"}
        cells = [kib(parts["code (dex)"]), kib(dex), kib(parts["native libraries"]), kib(parts["resources"]), kib(parts["assets"]), kib(parts["other"])]
        lines.append(f"| {name} | {kib(total)} | " + " | ".join(cells) + " |")
    sections.append("\n".join(lines))


def device(results, sections):
    files = sorted(DEVICE_OUTPUT.rglob("*benchmarkData.json"))
    if not files:
        return
    lines = ["## Device macrobenchmarks"]
    for path in files:
        data = json.loads(path.read_text())
        build = data.get("context", {}).get("build", {})
        model = " ".join(str(build.get(field, "")) for field in ("brand", "model")).strip()
        lines += ["", f"{model or 'Device'}, Android SDK {build.get('version', {}).get('sdk', '?')}, from {path.name}", ""]
        lines += ["| Benchmark | Metric | Median | Min | Max |", "|---|---|---|---|---|"]
        for bench in data.get("benchmarks", []):
            test = f"{bench.get('className', '').rsplit('.', 1)[-1]}.{bench.get('name', '')}"
            for metric, values in bench.get("metrics", {}).items():
                # A frame count says how much a journey drew, not how well: shown, never compared.
                if metric != "frameCount":
                    key = f"device.{test}.{metric}"
                    results[key] = {"value": values["median"], "unit": unit_of(metric), "label": f"{test} {metric} (median)"}
                lines.append(f"| {test} | {metric} | {num(values['median'])} | {num(values['minimum'])} | {num(values['maximum'])} |")
            for metric, values in bench.get("sampledMetrics", {}).items():
                for percentile in ("P50", "P90", "P95", "P99"):
                    if percentile in values:
                        key = f"device.{test}.{metric}.{percentile}"
                        results[key] = {"value": values[percentile], "unit": unit_of(metric), "label": f"{test} {metric} {percentile}"}
                summary = ", ".join(f"{p} {num(values[p])}" for p in ("P50", "P90", "P99") if p in values)
                lines.append(f"| {test} | {metric} | {summary} | | |")
    sections.append("\n".join(lines))


def unit_of(metric):
    if metric.endswith("Ms"):
        return "ms"
    if metric.endswith("Kb"):
        return "KiB"
    return ""


def kib(size):
    return f"{size / 1024:,.0f} KiB"


def num(value):
    return f"{value:,.1f}" if isinstance(value, float) else f"{value:,}"


def compare_quality(results, baseline):
    rows = []
    for key, now in results.items():
        before = baseline.get(key)
        if not key.startswith("quality.") or not before:
            continue
        change = now["value"] - before["value"]
        better = now.get("better")
        moved = abs(change) >= 0.0005
        if not better and not moved:
            continue
        verdict = ""
        if better and moved:
            verdict = "better" if (change > 0) == (better == "higher") else "worse"
        elif better:
            verdict = "same"
        rows.append(f"| {now['label']} | {before['value']:.3f} | {now['value']:.3f} | {change:+.3f} | {verdict} |")
    if not rows:
        return None
    head = [
        "## Recommendation quality against the baseline",
        "",
        "Every measure with a known direction, and any other that moved. Change is after minus before.",
        "",
    ]
    return "\n".join(head + ["| Measure | Before | After | Change | Verdict |", "|---|---|---|---|---|"] + rows)


def compare(results, baseline_path):
    baseline = json.loads(Path(baseline_path).read_text())
    rows = []
    for key, now in results.items():
        if key.startswith("quality."):
            continue
        before = baseline.get(key)
        if not before or not before["value"] or not now["value"]:
            continue
        ratio = before["value"] / now["value"]
        unit = f" {now['unit']}" if now["unit"] else ""
        rows.append(f"| {now['label']} | {num(before['value'])}{unit} | {num(now['value'])}{unit} | {ratio:.2f}x |")
    if not rows:
        return None
    head = ["## Against the baseline", "", f"Baseline: `{baseline_path}`. Ratio is before / after: above 1 is better.", ""]
    return "\n".join(head + ["| Measure | Before | After | Ratio |", "|---|---|---|---|"] + rows)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", required=True)
    parser.add_argument("--baseline")
    parser.add_argument("--root", help="the tree whose outputs to read (default: this script's)")
    args = parser.parse_args()
    if args.root:
        global JVM_REPORTS, APK_DIR, DEVICE_OUTPUT
        root = Path(args.root).resolve()
        JVM_REPORTS = root / "app/build/reports"
        APK_DIR = root / "app/build/outputs/apk/github/nightly"
        DEVICE_OUTPUT = root / "benchmark/build/outputs"
    results, sections = {}, []
    apk(results, sections)
    device(results, sections)
    jvm(results, sections)
    if args.baseline:
        quality_table = compare_quality(results, json.loads(Path(args.baseline).read_text()))
        if quality_table:
            sections.insert(0, quality_table)
        table = compare(results, args.baseline)
        if table:
            sections.insert(0, table)
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    (out / "results.json").write_text(json.dumps(results, indent=1, sort_keys=True) + "\n")
    report = "# Flow Ultra benchmarks\n\n" + ("\n\n".join(sections) if sections else "Nothing was measured.") + "\n"
    (out / "report.md").write_text(report)
    print(report)


if __name__ == "__main__":
    main()
