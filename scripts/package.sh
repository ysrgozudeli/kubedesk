#!/usr/bin/env bash
#
# Build a native KubeDesk package with jpackage (macOS / Linux).
#
# Produces a self-contained app that bundles its own Java runtime — the target
# machine does NOT need Java installed. Default output is an "app-image" (a folder
# you can archive and share), which needs no extra tooling.
#
# Usage:
#   ./scripts/package.sh                # app-image (default)
#   ./scripts/package.sh dmg            # macOS .dmg installer
#   ./scripts/package.sh pkg            # macOS .pkg installer
#   ./scripts/package.sh deb            # Linux .deb  (needs dpkg + fakeroot)
#   ./scripts/package.sh rpm            # Linux .rpm  (needs rpmbuild)
#   ./scripts/package.sh app-image 1.2.3   # override version
#
set -euo pipefail

TYPE="${1:-app-image}"
APP_VERSION="${2:-0.1.0}"

cd "$(dirname "$0")/.."

JPACKAGE="${JAVA_HOME:-}/bin/jpackage"
if [ ! -x "$JPACKAGE" ]; then
  JPACKAGE="$(command -v jpackage || true)"
fi
[ -n "$JPACKAGE" ] || { echo "jpackage not found (need a JDK 17+); set JAVA_HOME." >&2; exit 1; }

echo "==> Building fat jar (mvn package)..."
mvn -B package

echo "==> Staging jar..."
rm -rf staging dist
mkdir -p staging
cp target/kubedesk.jar staging/
# This platform's pty4j native files (the kubectl console's Terminal mode), trimmed by the pom's os-* profile.
# Unpacking from the jar drops the exec bit, which macOS's spawn helper needs.
if [ -d target/native ]; then
  cp -R target/native staging/
  find staging/native -name 'pty4j-unix-spawn-helper' -exec chmod +x {} \;
fi

ARGS=(
  --type "$TYPE"
  --name KubeDesk
  --app-version "$APP_VERSION"
  --input staging
  --main-jar kubedesk.jar
  --main-class com.kubedesk.Launcher
  --dest dist
  --vendor "KubeDesk"
  --description "Lightweight Kubernetes desktop client"
)

# Pick a platform-appropriate icon if present (.icns for macOS, .png for Linux).
case "$(uname -s)" in
  Darwin) ICON="src/main/resources/icons/kubedesk.icns" ;;
  *)      ICON="src/main/resources/icons/kubedesk.png" ;;
esac

# On macOS, derive an .icns from the PNG (best-effort) so the app is branded.
if [ "$(uname -s)" = "Darwin" ] && [ ! -f "$ICON" ] && [ -f src/main/resources/icons/kubedesk.png ]; then
  ICONSET="$(mktemp -d)/kubedesk.iconset"
  mkdir -p "$ICONSET"
  ok=1
  for sz in 16 32 128 256 512; do
    sips -z "$sz" "$sz" src/main/resources/icons/kubedesk.png --out "$ICONSET/icon_${sz}x${sz}.png" >/dev/null 2>&1 || ok=0
    d=$((sz * 2))
    sips -z "$d" "$d" src/main/resources/icons/kubedesk.png --out "$ICONSET/icon_${sz}x${sz}@2x.png" >/dev/null 2>&1 || ok=0
  done
  if [ "$ok" = "1" ] && iconutil -c icns "$ICONSET" -o src/main/resources/icons/kubedesk.icns >/dev/null 2>&1; then
    ICON="src/main/resources/icons/kubedesk.icns"
  fi
fi

[ -f "$ICON" ] && ARGS+=(--icon "$ICON")

# Linux installers get a desktop entry.
case "$TYPE" in
  deb|rpm) ARGS+=(--linux-shortcut --resource-dir scripts/linux-resources) ;;
esac

echo "==> Running jpackage ($TYPE)..."
"$JPACKAGE" "${ARGS[@]}"

# jpackage's default file names carry no platform hint (and differ per type), so rename the
# installers to one self-describing pattern for the GitHub Release assets:
#   KubeDesk-<version>-<os>[-<arch>].<ext>
ARCH="$(uname -m)"
case "$TYPE" in
  deb) OS_TAG="linux"; PATTERN="dist/*.deb"; EXT="deb"; ARCH="$( (dpkg --print-architecture 2>/dev/null) || echo "$ARCH")" ;;
  rpm) OS_TAG="linux"; PATTERN="dist/*.rpm"; EXT="rpm" ;;
  dmg) OS_TAG="macos"; PATTERN="dist/*.dmg"; EXT="dmg" ;;
  pkg) OS_TAG="macos"; PATTERN="dist/*.pkg"; EXT="pkg" ;;
  *)   OS_TAG="" ;;
esac
if [ -n "$OS_TAG" ]; then
  # shellcheck disable=SC2086
  PRODUCED=$(ls $PATTERN 2>/dev/null | head -1 || true)
  if [ -n "$PRODUCED" ]; then
    NEW_NAME="dist/KubeDesk-${APP_VERSION}-${OS_TAG}-${ARCH}.${EXT}"
    if [ "$PRODUCED" != "$NEW_NAME" ]; then
      mv "$PRODUCED" "$NEW_NAME"
    fi
    echo "==> Renamed -> $NEW_NAME"
  fi
fi

echo "==> Done. Output in dist/"
ls -la dist
