#!/system/bin/sh
# Кнопка «Action» в менеджере KernelSU: только показывает состояние, ничего не меняет.
D=/data/adb/iosphysics
MODDIR=${0%/*}
echo "== iOS Physics: статус =="
if pm path dev.iosphysics >/dev/null 2>&1; then echo "APK: установлен"; else echo "APK: НЕ установлен"; fi
echo "installed_vc: $(cat $D/installed_vc 2>/dev/null || echo -)  (module vc: $(sed -n 's/^versionCode=//p' $MODDIR/module.prop))"
echo "bootcount:    $(cat $D/bootcount 2>/dev/null || echo -)"
[ -f "$D/PANIC" ] && echo "PANIC:        $(cat $D/PANIC)" || echo "PANIC:        нет"
echo "kill-switch:  $(getprop sys.iosphysics.disable)"
echo "-- service.log (последние 12) --"
tail -n 12 "$D/service.log" 2>/dev/null
echo "Откат: su -c sh $MODDIR/rollback.sh"
