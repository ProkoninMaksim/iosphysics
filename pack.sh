#!/usr/bin/env bash
# Упаковка установочного ZIP для KernelSU из собранного APK.
# Использование: ./pack.sh путь/к/app-debug.apk
set -euo pipefail

APK="${1:?usage: ./pack.sh path/to/app-debug.apk}"
HERE="$(cd "$(dirname "$0")" && pwd)"
MOD="$HERE/module"
VER="$(sed -n 's/^version=//p' "$MOD/module.prop" | head -n1)"
OUT="$HERE/IosPhysics-KSU-${VER}.zip"

for t in unzip zip sha256sum; do
  command -v "$t" >/dev/null || { echo "нужна утилита: $t"; exit 1; }
done
[ -f "$APK" ] || { echo "нет файла: $APK"; exit 1; }

LIST="$(unzip -Z1 "$APK")"
for f in AndroidManifest.xml classes.dex assets/xposed_init lib/arm64-v8a/libdexkit.so; do
  echo "$LIST" | grep -qx "$f" || { echo "В APK нет $f — это не тот APK (нужен assembleDebug из source/IosPhysics)"; exit 1; }
done
unzip -p "$APK" assets/xposed_init | grep -q 'dev.iosphysics.MainHook' \
  || { echo "xposed_init не указывает на dev.iosphysics.MainHook"; exit 1; }
echo "$LIST" | grep -q '^META-INF/.*\.\(RSA\|DSA\|EC\)$' \
  || { echo "APK не подписан (нужен assembleDebug или подписанный release)"; exit 1; }

STAGE="$(mktemp -d)"; trap 'rm -rf "$STAGE"' EXIT
cp -r "$MOD"/. "$STAGE"/
mkdir -p "$STAGE/payload"
cp "$APK" "$STAGE/payload/IosPhysics.apk"
( cd "$STAGE/payload" && sha256sum IosPhysics.apk > IosPhysics.apk.sha256 )

# LF-концы и права на скрипты
find "$STAGE" -type f \( -name '*.sh' -o -name 'update-binary' -o -name 'module.prop' -o -name 'system.prop' \) \
  -exec sed -i 's/\r$//' {} +
find "$STAGE" -type f \( -name '*.sh' -o -name 'update-binary' \) -exec chmod 755 {} +

rm -f "$OUT"
( cd "$STAGE" && zip -r -X -q "$OUT" . )
echo "Готово: $OUT"
unzip -l "$OUT" | sed -n '1,40p'
