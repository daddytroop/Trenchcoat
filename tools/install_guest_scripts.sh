#!/bin/bash
# Put the app's helper scripts into a rootfs, the way the app does it.
#
#   tools/install_guest_scripts.sh <rootfs-directory>
#
# On a phone, ContainerSetup.syncScripts() copies these from the APK before
# every start of the desktop, and the desktop does not come up without them.
# The list is read from the app's source, so the test always runs with
# exactly the files the app installs.
set -euo pipefail

ROOT="${1:?usage: install_guest_scripts.sh <rootfs-directory>}"
TOOLS="$(cd "$(dirname "${BASH_SOURCE[0]:-$0}")" && pwd)"
SOURCE="$TOOLS/../app/src/main/java/com/trooplabs/trenchcoat/linux/NetworkSetup.kt"

[ -x "$ROOT/usr/bin/bash" ] || { echo "not a rootfs: $ROOT" >&2; exit 1; }

# (Without the carriage returns a checkout on Windows has.)
list=$(tr -d '\r' <"$SOURCE" | sed -n '/SCRIPT_TARGETS = mapOf(/,/^    )/p')

count=0
while read -r name target; do
  case "$name" in
    tint2rc | 99linx-tidy | linx-shell.sh | *.xml) mode=0644 ;;
    *) mode=0755 ;;
  esac
  install -D -m "$mode" "$TOOLS/$name" "$ROOT/$target"
  count=$((count + 1))
done < <(sed -n 's/^ *"\([^"]*\)" to "\([^"]*\)",*$/\1 \2/p' <<<"$list")

# An empty or short list means the source has changed shape, and the test
# would go on to fail for a reason that has nothing to do with the desktop.
expected=$(grep -c '" to "' <<<"$list" || true)
if [ "$count" -lt 1 ] || [ "$count" -ne "$expected" ]; then
  echo "read $count of $expected scripts from $SOURCE" >&2
  exit 1
fi
echo "GUEST_SCRIPTS_OK ($count files)"
