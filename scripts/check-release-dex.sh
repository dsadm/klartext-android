#!/usr/bin/env bash
# Checks that everything native code looks up by name survived R8 in a release APK.
# Usage: scripts/check-release-dex.sh [apk]   (default: the unsigned release APK of :app)
# The members to check are listed in scripts/release-dex-checks.txt.
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
apk="${1:-$root/app/build/outputs/apk/release/app-release-unsigned.apk}"
checks="$root/scripts/release-dex-checks.txt"

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-${LOCALAPPDATA:-}/Android/Sdk}}"
dexdump="$(ls "$sdk"/build-tools/*/dexdump* 2>/dev/null | sort -V | tail -1)"
[ -n "$dexdump" ] || { echo "dexdump not found under $sdk/build-tools" >&2; exit 2; }
[ -f "$apk" ] || { echo "APK not found: $apk (run ./gradlew :app:assembleRelease)" >&2; exit 2; }

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
unzip -q -o "$apk" 'classes*.dex' -d "$work"

# One line per field and method: "<class descriptor> <name> <type>".
for dex in "$work"/classes*.dex; do "$dexdump" "$dex"; done 2>/dev/null | awk '
  /Class descriptor/ { split($0, a, "\x27"); cls = a[2]; next }
  /^ +name +:/        { split($0, a, "\x27"); name = a[2]; next }
  /^ +type +:/        { split($0, a, "\x27"); if (name != "") print cls, name, a[2]; name = ""; next }
' | tr -d '\r' | sort -u > "$work/members.txt"

missing=0
while IFS= read -r line; do
  line="${line%%#*}"; line="$(echo "$line" | xargs)"
  [ -z "$line" ] && continue
  if ! grep -qxF "$line" "$work/members.txt"; then
    echo "MISSING: $line"
    missing=1
  fi
done < "$checks"

if [ "$missing" -ne 0 ]; then
  echo "R8 removed or renamed members that native code looks up by name. Add keep rules to the module's consumer-rules.pro." >&2
  exit 1
fi
echo "Release dex: all $(grep -cv '^\s*\(#\|$\)' "$checks") native lookups present."
