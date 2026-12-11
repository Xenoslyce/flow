#!/usr/bin/env python3
"""Where a cold start's time goes, read from the macrobenchmark traces (Flow Ultra, measuring only).

    trace_slices.py "this build=benchmark/build/outputs/connected_android_test_additional_output" \
        ["baseline=/path/to/other/additional_output"] [--match REGEX] [--top N]

Each argument is a label and a folder of .perfetto-trace files. For every cold start trace whose
file name matches --match, it splits the start in two at the activity's start:

  process   from bindApplication to activityStart, the application being made
  activity  from activityStart to the end of the first frame that draws, so the splash's hold too

and prints, as medians over the iterations, how the main thread spent each part (running, waiting
to run, sleeping, blocked on I/O), the slices that took its time (self time, grouped by name), and,
for the middle iteration, a timeline of the main thread and the longest slices on other threads.
It reads only: nothing here changes a build or a result. Needs the perfetto package (pip install
perfetto), which fetches its own trace processor on first use.
"""

import argparse
import re
import statistics
import sys
from collections import defaultdict
from pathlib import Path

PACKAGE = "io.github.aedev.flow"
# The class and file names inside these change per call, so they are grouped by their start.
PREFIX_BUCKETS = (
    "VerifyClass",
    "OpenDexFilesFromOat",
    "Open dex file",
    "Open oat file",
    "Choreographer#doFrame",
    "binder transaction async",
    "binder transaction",
    "inflate",
    "ResourcesCompat",
    "Lock contention on a monitor lock",
    "monitor contention",
)
STATES = {"Running": "running", "R": "runnable", "R+": "runnable", "S": "sleeping", "D": "I/O", "DK": "I/O"}


def bucket(name):
    if not name:
        return "(unnamed)"
    for prefix in PREFIX_BUCKETS:
        if name.startswith(prefix):
            return prefix + " (all)"
    name = re.sub(r"0x[0-9a-fA-F]+", "#", name)
    name = re.sub(r"\d+", "#", name)
    return name[:90]


def ms(ns):
    return ns / 1e6


def one(tp, sql):
    rows = list(tp.query(sql))
    return rows[0] if rows else None


def rows_or_none(tp, sql):
    """Rows of a query on a table an older or newer trace processor may not have; empty when it fails."""
    try:
        return list(tp.query(sql))
    except Exception:
        return []


def read_trace(path, top_other):
    from perfetto.trace_processor import TraceProcessor

    tp = TraceProcessor(trace=str(path))
    try:
        app = one(
            tp,
            f"""
            select p.upid as upid, p.pid as pid from slice s
            join thread_track tt on s.track_id = tt.id join thread t using (utid) join process p using (upid)
            where s.name = 'activityStart' and p.name like '{PACKAGE}%' order by s.ts limit 1
            """,
        )
        if app is None:
            return None
        main = one(tp, f"select utid from thread where upid = {app.upid} and (is_main_thread = 1 or tid = {app.pid}) limit 1")
        if main is None:
            return None
        utid = main.utid

        def first(name):
            return one(
                tp,
                f"""
                select s.id as id, s.ts as ts, s.dur as dur from slice s join thread_track tt on s.track_id = tt.id
                where tt.utid = {utid} and s.name = '{name}' order by s.ts limit 1
                """,
            )

        bind = first("bindApplication")
        activity = first("activityStart")
        if bind is None or activity is None:
            return None
        # The first frame that draws after the activity starts: while the splash holds, frames skip drawing.
        draw = one(
            tp,
            f"""
            select s.ts as ts from slice s join thread_track tt on s.track_id = tt.id
            where tt.utid = {utid} and s.ts > {activity.ts} and s.name in ('draw', 'Record View#draw()')
            order by s.ts limit 1
            """,
        )
        if draw is None:
            return None
        frame = one(
            tp,
            f"""
            select s.ts + s.dur as end_ts from slice s join thread_track tt on s.track_id = tt.id
            where tt.utid = {utid} and s.depth = 0 and s.ts <= {draw.ts} and s.ts + s.dur >= {draw.ts}
            limit 1
            """,
        )
        end = frame.end_ts if frame else draw.ts
        t0 = bind.ts
        phases = {"process": (t0, activity.ts), "activity": (activity.ts, end)}

        slices = list(
            tp.query(
                f"""
                select s.id as id, s.ts as ts, s.dur as dur, s.depth as depth, s.name as name, s.parent_id as parent
                from slice s join thread_track tt on s.track_id = tt.id
                where tt.utid = {utid} and s.ts < {end} and s.ts + s.dur > {t0} and s.dur >= 0
                """
            )
        )
        children = defaultdict(int)
        for s in slices:
            if s.parent is not None:
                children[s.parent] += s.dur

        result = {"total": end - t0, "phases": {}, "t0": t0}
        for phase, (start, stop) in phases.items():
            self_time = defaultdict(int)
            for s in slices:
                if start <= s.ts < stop:
                    self_time[bucket(s.name)] += max(0, s.dur - children.get(s.id, 0))
            states = defaultdict(int)
            for row in rows_or_none(
                tp,
                f"""
                select state, sum(min(ts + dur, {stop}) - max(ts, {start})) as d from thread_state
                where utid = {utid} and ts < {stop} and ts + dur > {start} group by state
                """,
            ):
                states[STATES.get(row.state, "other")] += row.d or 0
            result["phases"][phase] = {"dur": stop - start, "self": self_time, "states": states}

        result["timeline"] = [
            (s.ts - t0, s.dur, s.depth, s.name)
            for s in sorted(slices, key=lambda s: s.ts)
            if s.depth <= 2 and s.dur >= 8_000_000 and s.ts >= t0
        ]
        result["marks"] = [
            (row.name, row.ts - t0, row.dur)
            for row in rows_or_none(
                tp,
                f"""
                select s.name as name, s.ts as ts, s.dur as dur from slice s join process_track pt on s.track_id = pt.id
                where pt.upid = {app.upid} and s.ts < {end} order by s.ts
                """,
            )
        ]
        result["others"] = [
            (row.thread, row.name, row.ts - t0, row.dur)
            for row in tp.query(
                f"""
                select t.name as thread, s.name as name, s.ts as ts, s.dur as dur from slice s
                join thread_track tt on s.track_id = tt.id join thread t using (utid)
                where t.upid = {app.upid} and tt.utid != {utid} and s.depth <= 1 and s.ts >= {t0} and s.ts < {end}
                order by s.dur desc limit {top_other}
                """
            )
        ]
        return result
    finally:
        tp.close()


def median(values):
    return statistics.median(values) if values else 0


def report(label, folder, pattern, top, top_other):
    files = sorted(p for p in Path(folder).rglob("*.perfetto-trace") if pattern.search(p.name))
    print(f"\n## Where the cold start goes: {label}")
    if not files:
        print(f"No traces matching {pattern.pattern} under {folder}.")
        return
    runs = []
    for path in files:
        try:
            run = read_trace(path, top_other)
        except Exception as error:  # A trace that cannot be read is skipped, not fatal.
            print(f"Could not read {path.name}: {error}")
            continue
        if run is None:
            print(f"{path.name}: no app start found in it.")
            continue
        runs.append(run)
    if not runs:
        return
    print(f"{len(runs)} traces ({files[0].name.split('_iter')[0]}). Medians, in ms.")
    print(f"From bindApplication to the end of the first drawn frame: {ms(median([r['total'] for r in runs])):.0f}")
    for phase in ("process", "activity"):
        parts = [r["phases"][phase] for r in runs]
        print(f"\n### {phase}: {ms(median([p['dur'] for p in parts])):.0f} ms")
        names = set().union(*(p["states"].keys() for p in parts))
        if names:
            line = ", ".join(f"{n} {ms(median([p['states'].get(n, 0) for p in parts])):.0f}" for n in sorted(names))
            print(f"Main thread: {line}")
        else:
            print("Main thread: no scheduler data in the traces.")
        buckets = set().union(*(p["self"].keys() for p in parts))
        ranked = sorted(((median([p["self"].get(b, 0) for p in parts]), b) for b in buckets), reverse=True)[:top]
        print("| self ms | main thread slice |")
        print("|---:|---|")
        for value, name in ranked:
            if value >= 500_000:
                print(f"| {ms(value):.1f} | {name.replace('|', '/')} |")

    middle = sorted(runs, key=lambda r: r["total"])[len(runs) // 2]
    print(f"\n### The middle iteration ({ms(middle['total']):.0f} ms), main thread slices of 8 ms or more")
    for offset, dur, depth, name in middle["timeline"][:120]:
        print(f"{ms(offset):8.1f} {ms(dur):7.1f}  {'  ' * depth}{(name or '')[:110]}")
    if middle["marks"]:
        print("\nApp sections (start, length):")
        for name, offset, dur in middle["marks"]:
            print(f"{ms(offset):8.1f} {ms(dur):7.1f}  {name}")
    print("\nLongest slices on the app's other threads:")
    for thread, name, offset, dur in middle["others"]:
        print(f"{ms(offset):8.1f} {ms(dur):7.1f}  [{thread}] {(name or '')[:100]}")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("folders", nargs="+", help="label=folder of .perfetto-trace files")
    parser.add_argument("--match", default=r"^StartupBenchmark_coldStartup_iter", help="regex on the trace file name")
    parser.add_argument("--top", type=int, default=30)
    parser.add_argument("--top-other", type=int, default=25)
    args = parser.parse_args()
    try:
        import perfetto.trace_processor  # noqa: F401
    except ImportError:
        print("The perfetto package is missing (pip install perfetto), so the startup traces were not read.")
        return 0
    pattern = re.compile(args.match)
    for item in args.folders:
        label, _, folder = item.rpartition("=")
        report(label or folder, folder, pattern, args.top, args.top_other)
    return 0


if __name__ == "__main__":
    sys.exit(main())
