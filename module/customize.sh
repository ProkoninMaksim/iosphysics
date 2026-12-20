#!/system/bin/sh
# iOS Physics — установщик KernelSU. SKIPUNZIP=1: распаковываем сами и проверяем содержимое.
SKIPUNZIP=1

LAUNCHER=com.mi.android.globallauncher
DATA=/data/adb/iosphysics
MIN_SDK=33

ui_print "*******************************"
ui_print " iOS Physics (POCO Launcher)"
ui_print "*******************************"

# ---------- окружение ----------
if [ "$KSU" = "true" ]; then
  ui_print "- KernelSU ver=$KSU_VER code=$KSU_VER_CODE"
else
  ui_print "! KSU != true: модуль рассчитан на KernelSU, продолжаю на свой риск"
fi

[ "$(id -u)" = "0" ] || abort "! Нужен root"

ABI=$(getprop ro.product.cpu.abi)
[ "$ABI" = "arm64-v8a" ] || abort "! Нужен arm64-v8a, у вас: $ABI"

SDK=$(getprop ro.build.version.sdk)
case "$SDK" in
  ''|*[!0-9]*) abort "! Не удалось определить версию SDK" ;;
esac
[ "$SDK" -ge "$MIN_SDK" ] || abort "! Нужен SDK >= $MIN_SDK (Android 13+), у вас SDK $SDK"
ui_print "- Android SDK $SDK, ABI $ABI"

DEV=$(getprop ro.product.device)
[ "$DEV" = "onyx" ] || ui_print "! Устройство '$DEV', ожидалось 'onyx' (POCO F7). Продолжаю"

mkdir -p "$DATA" || abort "! /data/adb недоступен для записи"

# ---------- распаковка и проверка ----------
ui_print "- Распаковка"
unzip -o "$ZIPFILE" -x 'META-INF/*' -d "$MODPATH" >&2 || abort "! Ошибка распаковки"

APK="$MODPATH/payload/IosPhysics.apk"
SUM="$APK.sha256"
[ -s "$APK" ] || abort "! Нет payload/IosPhysics.apk — соберите ZIP через pack.sh (см. BUILD.md)"
[ -s "$SUM" ] || abort "! Нет payload/IosPhysics.apk.sha256"

EXP=$(cut -d' ' -f1 "$SUM")
ACT=$(sha256sum "$APK" | cut -d' ' -f1)
[ -n "$EXP" ] && [ "$EXP" = "$ACT" ] || abort "! SHA-256 APK не совпал — архив повреждён"

unzip -l "$APK" 2>/dev/null | grep -q 'assets/xposed_init' || abort "! В APK нет assets/xposed_init — это не Xposed-модуль"
unzip -l "$APK" 2>/dev/null | grep -q 'lib/arm64-v8a/libdexkit.so' || abort "! В APK нет libdexkit.so (arm64-v8a)"
ui_print "- APK проверен (sha256 ok)"

# ---------- мягкие проверки ----------
if [ -d /data/adb/modules/zygisk_lsposed ] || [ -d /data/adb/modules/zygisk-lsposed ] || [ -d /data/adb/lspd ]; then
  ui_print "- LSPosed найден"
else
  ui_print "! LSPosed не обнаружен. Без него хуки работать НЕ будут"
fi
pm path "$LAUNCHER" >/dev/null 2>&1 || ui_print "! $LAUNCHER не найден через pm (проверьте, что это ваш лаунчер)"

# ---------- чистое состояние защиты ----------
rm -f "$DATA/PANIC" "$DATA/installed_vc"
echo 0 > "$DATA/bootcount"
if command -v resetprop >/dev/null 2>&1; then resetprop sys.iosphysics.disable 0 2>/dev/null; fi

# ---------- права ----------
set_perm_recursive "$MODPATH" 0 0 0755 0644
for f in customize.sh post-fs-data.sh service.sh uninstall.sh rollback.sh action.sh; do
  [ -f "$MODPATH/$f" ] && set_perm "$MODPATH/$f" 0 0 0755
done

ui_print "- Готово. После ПЕРЕЗАГРУЗКИ APK установится сам (лог: $DATA/service.log)."
ui_print "- Затем вручную: LSPosed -> Модули -> iOS Physics -> включить, scope: лаунчер + System UI."
