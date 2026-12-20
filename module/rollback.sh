#!/system/bin/sh
# Полный откат. Запуск вручную:  su -c sh /data/adb/modules/iosphysics/rollback.sh
# Важно: хуки живут в APK под управлением LSPosed, а не в файлах модуля KSU, поэтому
# одного файла `disable` мало — APK надо убрать, иначе LSPosed продолжит его грузить.
MODDIR=${0%/*}
D=/data/adb/iosphysics
PKG=dev.iosphysics
LAUNCHER=com.mi.android.globallauncher
REASON="${1:-manual}"

mkdir -p "$D"
echo "rollback: $REASON ($(date '+%F %T'))" > "$D/PANIC"

# 1) аварийный флаг для уже запущенных/будущих процессов
if command -v resetprop >/dev/null 2>&1; then resetprop sys.iosphysics.disable 1; else setprop sys.iosphysics.disable 1; fi

# 2) убрать APK
pm uninstall "$PKG" >/dev/null 2>&1 || pm uninstall --user 0 "$PKG" >/dev/null 2>&1
rm -f "$D/installed_vc"

# 3) отключить модуль KSU
touch "$MODDIR/disable"

# 4) перезапустить лаунчер без хуков
am force-stop "$LAUNCHER" >/dev/null 2>&1

echo "$(date '+%F %T') rollback done: $REASON" >> "$D/service.log"
echo "iOS Physics: откат выполнен ($REASON)."
echo "Вернуть: удалите $D/PANIC, включите модуль в KernelSU и перезагрузитесь (или переустановите ZIP)."
