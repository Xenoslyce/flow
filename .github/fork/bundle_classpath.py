#!/usr/bin/env python3
"""Copy what export-classpath.gradle listed into one folder with relative paths.

The folder is uploaded as the flow-classpath artifact. A local check compiles the app against it
and runs the unit tests with it, so compile errors and failing tests show up before a push.

Usage: bundle_classpath.py <app/build/flow-classpath> <out dir>
"""

import shutil
import sys
from pathlib import Path

# The app's own compiled classes: the local check puts its fresh output in their place.
OWN_OUTPUTS = {
    "/tmp/kotlin-classes/githubDebug": "@MAIN_CLASSES@",
    "/tmp/kotlin-classes/githubDebugUnitTest": "@TEST_CLASSES@",
}


def main() -> None:
    listing, out = Path(sys.argv[1]), Path(sys.argv[2])
    build_dir, root_dir = (listing / "build-dir.txt").read_text().split("\n")[:2]
    if out.exists():
        shutil.rmtree(out)
    (out / "cp").mkdir(parents=True)
    copied: dict[str, str] = {}

    def keep(path: str) -> str:
        """Copy one classpath entry once and return its path inside the bundle."""
        for suffix, marker in OWN_OUTPUTS.items():
            if path.endswith(suffix):
                return marker
        if path in copied:
            return copied[path]
        source = Path(path)
        if not source.exists():
            copied[path] = ""
            return ""
        target = out / "cp" / f"{len(copied):04d}-{source.name}"
        if source.is_dir():
            shutil.copytree(source, target)
        else:
            shutil.copy2(source, target)
        copied[path] = f"cp/{target.name}"
        return copied[path]

    def relocate(path: str) -> str:
        """Copy a file outside the classpath (an APK, a jar folder) and return its bundle path."""
        source = Path(path)
        if not source.exists() or not (path.startswith(build_dir) or path.startswith(root_dir)):
            return path
        target = out / "files" / Path(path).relative_to(root_dir)
        if not target.exists():
            target.parent.mkdir(parents=True, exist_ok=True)
            if source.is_dir():
                shutil.copytree(source, target)
            else:
                shutil.copy2(source, target)
        return "@BUNDLE@/" + str(target.relative_to(out))

    for name in ("main-classpath.txt", "test-classpath.txt", "test-runtime.txt"):
        entries = [keep(line) for line in (listing / name).read_text().splitlines() if line]
        (out / name).write_text("\n".join(e for e in entries if e) + "\n")

    for name in ("main-generated.txt", "test-generated.txt"):
        kept = []
        for line in (listing / name).read_text().splitlines():
            if not line:
                continue
            target = out / "gen" / Path(line).relative_to(build_dir)
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(line, target)
            kept.append(str(target.relative_to(out)))
        (out / name).write_text("\n".join(kept) + "\n")

    plugins = [keep(line) for line in (listing / "plugins.txt").read_text().splitlines() if line]
    (out / "plugins.txt").write_text("\n".join(plugins) + "\n")

    # Robolectric reads its Android image and the merged resources from absolute paths.
    jvm = []
    for arg in (listing / "test-jvm.txt").read_text().splitlines():
        if arg.startswith("-D") and "=" in arg:
            key, value = arg.split("=", 1)
            arg = f"{key}={relocate(value)}"
        jvm.append(arg)
    (out / "test-jvm.txt").write_text("\n".join(jvm) + "\n")
    for config in (out / "cp").rglob("test_config.properties"):
        lines = []
        for line in config.read_text().splitlines():
            if "=" in line and not line.startswith("#"):
                key, value = line.split("=", 1)
                line = f"{key}={relocate(value)}"
            lines.append(line)
        config.write_text("\n".join(lines) + "\n")

    for name in ("free-args.txt", "plugin-options.txt"):
        shutil.copy2(listing / name, out / name)
    print(f"Bundled {len(copied)} classpath entries into {out}")


if __name__ == "__main__":
    main()
