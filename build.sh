#!/usr/bin/env bash
# Build GimmeFrames. Paper API is 'provided', so nothing gets shaded in.
set -euo pipefail

cd "$(dirname "$0")"

VERSION="${VERSION:-$(git describe --tags --always --dirty 2>/dev/null || echo dev)}"
MVN="${MVN:-mvn}"
# Resolved after packaging rather than hardcoded, so bumping the pom does not
# silently break --install.
JAR=""

# Where --install drops the jar. Override with PLUGINS_DIR=... ./build.sh --install
PLUGINS_DIR="${PLUGINS_DIR:-$HOME/mc/plugins}"

usage() {
  cat <<'EOF'
Usage: ./build.sh [--install|--check|--clean]

  (no args)  Build the plugin jar into ./target
  --install  Build, then copy the jar into $PLUGINS_DIR
  --check    Compile and run tests without packaging
  --clean    Remove build output
EOF
}

require_jdk() {
  if ! command -v "$MVN" >/dev/null 2>&1; then
    echo "maven not found — run this inside 'nix develop'" >&2
    exit 1
  fi

  local major
  major="$(java -version 2>&1 | head -n1 | sed -E 's/.*"([0-9]+).*/\1/')"
  if [ "$major" -lt 25 ] 2>/dev/null; then
    echo "Java $major found, but Paper 26.2 needs 25+ — run this inside 'nix develop'" >&2
    exit 1
  fi
}

build() {
  require_jdk
  echo "Building GimmeFrames ${VERSION}"
  "$MVN" -q -B package

  JAR="$(find target -maxdepth 1 -name 'gimmeframes-*.jar' ! -name '*-sources.jar' | head -n1)"
  if [ -z "$JAR" ]; then
    echo "Build produced no jar in ./target" >&2
    exit 1
  fi
  echo "  -> ./${JAR} ($(du -h "$JAR" | cut -f1))"
}

install_jar() {
  build

  if [ ! -d "$PLUGINS_DIR" ]; then
    echo "No such directory: $PLUGINS_DIR" >&2
    echo "Set PLUGINS_DIR to your server's plugins folder." >&2
    exit 1
  fi

  cp "$JAR" "$PLUGINS_DIR/GimmeFrames.jar"
  echo "  -> $PLUGINS_DIR/GimmeFrames.jar"
  echo
  echo "Restart the server to pick it up (/reload will not register the command properly)."
}

check() {
  require_jdk
  echo "mvn verify"
  "$MVN" -B verify
}

case "${1:-}" in
  "")         build ;;
  --install)  install_jar ;;
  --check)    check ;;
  --clean)    "$MVN" -q clean; echo "Cleaned." ;;
  -h|--help)  usage ;;
  *)          echo "Unknown option: $1" >&2; echo; usage; exit 1 ;;
esac
