#!/bin/bash
# Creates iroha/, the one Iroha checkout that js, macos, ios and android build
# against, at the exact commit named in IROHA_COMMIT.
#
#   scripts/setup-iroha.sh           use ../iroha for objects if it has the commit
#   IROHA_SOURCE=/path scripts/...   use another local clone
#
# The checkout is separate from ../iroha on purpose: that working tree moves
# several times a day, and each move invalidates every native build here.
set -euo pipefail
cd "$(dirname "$0")/.."
root="$PWD"
commit="$(tr -d '[:space:]' < IROHA_COMMIT)"
[[ "$commit" =~ ^[0-9a-f]{40}$ ]] || { echo "error: IROHA_COMMIT must be one full commit hash." >&2; exit 1; }
upstream="https://github.com/hyperledger-iroha/iroha.git"
source_dir="${IROHA_SOURCE:-$root/../iroha}"

if [[ -L iroha ]]; then
    echo "error: iroha/ must be a real directory; the SDK rejects symbolic links." >&2
    exit 1
fi
if [[ -d iroha/.git ]]; then
    if [[ "$(git -C iroha rev-parse HEAD 2>/dev/null || true)" == "$commit" ]]; then
        echo "iroha/ is already at $commit"
        exit 0
    fi
    if [[ -n "$(git -C iroha status --porcelain --untracked-files=no)" ]]; then
        echo "error: iroha/ has local edits. Commit or remove them before changing the pin." >&2
        exit 1
    fi
else
    git init -q iroha
    git -C iroha remote add origin "$upstream"
fi

common=""
if [[ -d "$source_dir" ]]; then
    common="$(git -C "$source_dir" rev-parse --path-format=absolute --git-common-dir 2>/dev/null || true)"
fi
if [[ -n "$common" ]] && git -C "$source_dir" cat-file -e "$commit^{commit}" 2>/dev/null; then
    # Borrow the objects; nothing in the source clone is written.
    echo "$common/objects" > iroha/.git/objects/info/alternates
else
    git -C iroha fetch --quiet --depth 1 origin "$commit"
fi
git -C iroha checkout --quiet --detach "$commit"
echo "iroha/ is at $commit"
