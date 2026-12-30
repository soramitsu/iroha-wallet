#!/bin/bash
# Builds the Debug NoritoBridge for Apple Silicon iOS simulators from iroha/.
# IrohaSwift will not resolve without it. Run once per IROHA_COMMIT.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/bridge-environment.sh
nice -n 15 iroha/scripts/build_norito_simulator.sh
