#!/usr/bin/env sh
# ==============================================================================
# bootstrap-gradle-wrapper.sh
#
# Downloads the Gradle 8.9 wrapper JAR into gradle/wrapper/gradle-wrapper.jar
# when it is not present, so that ./gradlew works from a fresh source checkout.
# Verified source: gradle/gradle v8.9.0 tag (raw.githubusercontent.com).
# If neither curl nor wget is available, falls back to `gradle wrapper`.
# ==============================================================================
set -eu

SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
ROOT_DIR=$(dirname -- "$SCRIPT_DIR")
JAR="$ROOT_DIR/gradle/wrapper/gradle-wrapper.jar"
URL="https://raw.githubusercontent.com/gradle/gradle/v8.9.0/gradle/wrapper/gradle-wrapper.jar"
GRADLE_VERSION="8.9"

if [ -s "$JAR" ]; then
    echo "Gradle wrapper JAR already present: $JAR"
    exit 0
fi

mkdir -p "$(dirname "$JAR")"
echo "Bootstrapping Gradle wrapper JAR -> $JAR"

TMP="$JAR.tmp.$$"
cleanup() { rm -f "$TMP"; }
trap cleanup EXIT HUP INT TERM

if command -v curl >/dev/null 2>&1; then
    echo "Downloading from $URL (curl)..."
    curl -fSL --retry 3 --connect-timeout 15 -o "$TMP" "$URL"
elif command -v wget >/dev/null 2>&1; then
    echo "Downloading from $URL (wget)..."
    wget -q -O "$TMP" "$URL"
else
    echo "curl/wget unavailable; falling back to: gradle wrapper --gradle-version $GRADLE_VERSION"
    if ! command -v gradle >/dev/null 2>&1; then
        echo "ERROR: no curl/wget and no 'gradle' found on PATH." >&2
        echo "Install curl (or Gradle $GRADLE_VERSION), then re-run this script." >&2
        exit 1
    fi
    (cd "$ROOT_DIR" && gradle wrapper --gradle-version "$GRADLE_VERSION")
    if [ -s "$JAR" ]; then
        echo "Gradle wrapper JAR generated: $JAR"
        trap - EXIT HUP INT TERM
        exit 0
    fi
    echo "ERROR: 'gradle wrapper' ran but $JAR is still missing or empty." >&2
    exit 1
fi

if [ ! -s "$TMP" ]; then
    echo "ERROR: download produced an empty file (check network / URL)." >&2
    exit 1
fi

# A JAR is a ZIP archive and must begin with the ASCII bytes 'PK'.
HEAD_BYTES=$(od -An -tx1 -N2 "$TMP" 2>/dev/null | tr -d ' \n' || true)
if [ -n "$HEAD_BYTES" ] && [ "$HEAD_BYTES" != "504b" ]; then
    echo "ERROR: downloaded file does not look like a JAR (header: $HEAD_BYTES)." >&2
    exit 1
fi

mv -f "$TMP" "$JAR"
trap - EXIT HUP INT TERM
echo "Done. Gradle wrapper JAR ready: $JAR"
