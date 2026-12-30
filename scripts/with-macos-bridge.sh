#!/bin/bash
# Runs a command with IrohaSwift pointed at the local Debug macOS bridge, e.g.
#   scripts/with-macos-bridge.sh swift test --package-path wallet-kit/SDK
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
artifact="$(python3.12 "$here/build-macos-bridge.py" | tail -1)"
export MOBILE_SDK_LOCAL_UNIT_ARTIFACT_DIR="$artifact"
exec "$@"
