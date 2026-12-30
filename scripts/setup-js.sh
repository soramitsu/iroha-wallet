#!/bin/bash
# Prepares iroha/javascript for the Electron wallet: SDK packages, the SDK
# distribution, and the wallet's own packages.
#
# The native signing addon takes many minutes to compile. When a clone at
# ../iroha (or IROHA_SOURCE) already holds one built from the same commit with no
# local edits, that addon is copied. Otherwise `npm test` and `npm run build` in
# js/ compile it once.
set -euo pipefail
cd "$(dirname "$0")/.."
scripts/setup-iroha.sh
commit="$(tr -d '[:space:]' < IROHA_COMMIT)"
sdk="iroha/javascript/iroha_js"
[[ -d "$sdk/node_modules" ]] || npm ci --prefix "$sdk" --ignore-scripts --no-audit --no-fund
built="${IROHA_SOURCE:-../iroha}/javascript/iroha_js/native"
manifest="iroha_js_host.checksums.json"
if [[ ! -e "$sdk/native/$manifest" && -r "$built/$manifest" ]] \
    && grep -q "\"source_git_revision\": *\"$commit\"" "$built/$manifest" \
    && grep -q '"source_tree_clean": *true' "$built/$manifest"; then
    mkdir -p "$sdk/native"
    cp -p "$built/$manifest" "$built/iroha_js_host.node" "$sdk/native/"
fi
(cd "$sdk" && node scripts/build-dist.mjs)
[[ -d js/node_modules ]] || npm ci --prefix js --no-audit --no-fund
