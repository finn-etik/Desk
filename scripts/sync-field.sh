#!/usr/bin/env bash
# Refresh field/ (the kit's shared theme and components) from the Relay repo.
# Usage: scripts/sync-field.sh [path-to-Relay-checkout]
set -euo pipefail
cd "$(dirname "$0")/.."
src="${1:-}"
tmp=""
if [ -z "$src" ]; then
  tmp="$(mktemp -d)"
  git clone -q --depth 1 https://github.com/finn-etik/Relay "$tmp"
  src="$tmp"
fi
rev="$(git -C "$src" rev-parse HEAD)"
date="$(git -C "$src" log -1 --format=%cs)"
rm -rf field/src field/build.gradle.kts
cp -r "$src/field/src" "$src/field/build.gradle.kts" field/
printf 'Copied unchanged from finn-etik/Relay, field/ at commit\n%s (%s).\nDo not edit here: change it in Relay, then run scripts/sync-field.sh.\n' "$rev" "$date" > field/UPSTREAM
[ -n "$tmp" ] && rm -rf "$tmp"
echo "field/ now at Relay $rev"
