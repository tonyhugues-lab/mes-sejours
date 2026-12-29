#!/usr/bin/env bash
# Release vN : bump versionCode + tests + build + CONTRÔLE aapt + commit + push + release GitHub.
# L'ordre est imposé par le script : impossible d'attacher un APK construit avant le bump.
# Usage : tools/release.sh [N] [message de commit]   |   DRY=1 tools/release.sh [N]
set -euo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME='D:\IA\Android\jdk17' ANDROID_HOME='D:\IA\Android\sdk' ANDROID_SDK_ROOT='D:\IA\Android\sdk' GRADLE_USER_HOME='D:\IA\Android\.gradle'

GRADLE=app/build.gradle.kts
APK=app/build/outputs/apk/debug/app-debug.apk
AAPT='D:\IA\Android\sdk\build-tools\34.0.0\aapt.exe'

N=${1:-}
if [ -z "$N" ]; then
  N=$(grep -m1 'versionCode = ' "$GRADLE" | grep -o '[0-9]\+')
  N=$((N + 1))
fi
MSG=${2:-"v$N"}

# 1. bump
sed -i "s/versionCode = [0-9]\+/versionCode = $N/; s/versionName = \"[0-9]\+\"/versionName = \"$N\"/" "$GRADLE"
echo "== bump vers v$N"

# 2. tests + build APRÈS le bump
./gradlew testDebugUnitTest assembleDebug > "$TMPDIR/release-$N.log" 2>&1 || {
  echo "ABORT: tests/build KO (voir $TMPDIR/release-$N.log)"; tail -5 "$TMPDIR/release-$N.log"; exit 1; }
echo "== tests + build OK"

# 3. garde-fou : l'APK porte bien le versionCode N
VC=$("$AAPT" dump badging "$APK" | grep -m1 versionCode | grep -o "versionCode='[0-9]\+'" | grep -o '[0-9]\+')
if [ "$VC" != "$N" ]; then
  echo "ABORT: APK versionCode=$VC != tag v$N (APK périmé)"; exit 1
fi
echo "== aapt OK: versionCode=$VC"

if [ "${DRY:-0}" = "1" ]; then
  echo "== DRY: commit/release ignorés"
  exit 0
fi

# 4. commit + push + release
git add -A
git commit -m "$MSG" -q
git push -q origin main
gh release create "v$N" "$APK" --title "v$N" --notes "Release $MSG"
echo "== release v$N OK"