#!/usr/bin/env bash
#
# Install a locally built Flow over the build published by GitHub Actions.
#
# Android only replaces an installed app when the new APK is signed with the
# same certificate. The nightly workflow signs with the key in the
# NIGHTLY_KEYSTORE_BASE64 secret, so put that keystore at the repo root as
# nightly.keystore and provide NIGHTLY_STORE_PASSWORD, NIGHTLY_KEY_ALIAS and
# NIGHTLY_KEY_PASSWORD (or the nightly* keys in local.properties).
#
# The GitHub nightly is numbered by workflow run, so this script reads the
# installed versionCode and builds one higher. That makes the local build a
# real upgrade instead of a downgrade.
#
# Usage:
#   scripts/install-nightly.sh [--nightly|--stable] [--fresh]
#
#   (default)  the GitHub Actions artifact: io.github.aedev.flow.nightly.pr
#   --nightly  the official nightly channel: io.github.aedev.flow.nightly
#   --stable   the stable app: io.github.aedev.flow
#   --fresh    uninstall first when the signing keys differ; this erases app data
#
set -euo pipefail

usage() {
    sed -n '2,22p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
}

mode=github
fresh=false
for arg in "$@"; do
    case "$arg" in
        --github | --pr) mode=github ;;
        --nightly) mode=nightly ;;
        --stable) mode=stable ;;
        --fresh) fresh=true ;;
        -h | --help)
            usage
            exit 0
            ;;
        *)
            echo "Unknown option: $arg" >&2
            usage >&2
            exit 2
            ;;
    esac
done

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
cd "$root"

case "$mode" in
    github)
        task=:app:assembleGithubNightly
        package=io.github.aedev.flow.nightly.pr
        keystore=nightly.keystore
        apk=app/build/outputs/apk/github/nightly/app-github-universal-nightly.apk
        build_args=("$task" -Pflow.prBuild=true)
        ;;
    nightly)
        task=:app:assembleGithubNightly
        package=io.github.aedev.flow.nightly
        keystore=nightly.keystore
        apk=app/build/outputs/apk/github/nightly/app-github-universal-nightly.apk
        build_args=("$task")
        ;;
    stable)
        task=:app:assembleGithubRelease
        package=io.github.aedev.flow
        keystore=release.keystore
        apk=app/build/outputs/apk/github/release/app-github-universal-release.apk
        build_args=("$task")
        ;;
esac

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$sdk" ] && [ -f local.properties ]; then
    sdk=$(sed -n 's/^sdk\.dir=//p' local.properties | head -1)
fi
if [ -z "$sdk" ] || [ ! -x "$sdk/platform-tools/adb" ]; then
    echo "Could not find adb. Set ANDROID_HOME or sdk.dir in local.properties." >&2
    exit 1
fi

adb="$sdk/platform-tools/adb"
apksigner=$(ls -d "$sdk"/build-tools/*/apksigner 2>/dev/null | tail -1)

"$adb" start-server >/dev/null
if ! "$adb" get-state >/dev/null 2>&1; then
    echo "No device or emulator is connected." >&2
    exit 1
fi

installed_code=$("$adb" shell dumpsys package "$package" 2>/dev/null |
    sed -n 's/.*versionCode=\([0-9][0-9]*\).*/\1/p' | head -1 | tr -d '\r')
if [ -n "$installed_code" ]; then
    echo "Installed $package has versionCode $installed_code."
    if [ "$mode" != "stable" ]; then
        export GITHUB_RUN_NUMBER=$((installed_code + 1))
        echo "Building as versionCode $GITHUB_RUN_NUMBER."
    fi
fi

if [ ! -f "$keystore" ]; then
    echo "WARNING: $keystore is missing. Gradle will fall back to the local debug key," >&2
    echo "so this build will not replace the GitHub build unless it happens to match." >&2
fi

if [ -z "$apksigner" ]; then
    echo "WARNING: apksigner not found; skipping the signing certificate check." >&2
fi

echo "Building $task..."
./gradlew "${build_args[@]}" --console=plain

if [ ! -f "$apk" ]; then
    echo "Expected APK not found: $apk" >&2
    exit 1
fi

signer_of() {
    [ -n "$apksigner" ] || return 0
    "$apksigner" verify --print-certs "$1" 2>/dev/null |
        sed -n 's/^Signer #1 certificate SHA-256 digest: //p' | head -1
}

new_signer=$(signer_of "$apk")
old_signer=""
if [ -n "$installed_code" ]; then
    installed_path=$("$adb" shell pm path "$package" | head -1 | sed 's/^package://' | tr -d '\r')
    if [ -n "$installed_path" ]; then
        pulled=$(mktemp "${TMPDIR:-/tmp}/flow-installed.XXXXXX.apk")
        if "$adb" pull "$installed_path" "$pulled" >/dev/null 2>&1; then
            old_signer=$(signer_of "$pulled")
        fi
        rm -f "$pulled"
    fi
fi

if [ -n "$old_signer" ] && [ -n "$new_signer" ] && [ "$old_signer" != "$new_signer" ]; then
    if [ "$fresh" = false ]; then
        echo "The signing keys differ, so Android will refuse to replace $package." >&2
        echo "Installed: $old_signer" >&2
        echo "New APK:   $new_signer" >&2
        echo "Put the GitHub Actions $keystore at $root/$keystore and set its passwords," >&2
        echo "or rerun with --fresh to uninstall first (this erases app data)." >&2
        exit 1
    fi
    echo "Signing keys differ; uninstalling $package because --fresh was given."
    "$adb" uninstall "$package" >/dev/null || true
fi

"$adb" install -r -d "$apk"
"$adb" shell monkey -p "$package" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 || true
echo "Installed $apk over $package."
