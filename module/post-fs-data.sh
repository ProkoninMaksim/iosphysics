#!/system/bin/sh
# Ранняя стадия загрузки. Только быстрые операции, никакого pm/am (их ещё нет).
MODDIR=${0%/*}
D=/data/adb/iosphysics
mkdir -p "$D"

setp() {
  if command -v resetprop >/dev/null 2>&1; then resetprop "$1" "$2"; else setprop "$1" "$2"; fi
}

# Режим паники уже включён: оставляем аварийный выключатель и выходим.
if [ -f "$D/PANIC" ]; then
  setp sys.iosphysics.disable 1
  exit 0
fi

# Счётчик «неподтверждённых» загрузок. service.sh обнуляет его, когда система жива.
c=$(cat "$D/bootcount" 2>/dev/null)
case "$c" in ''|*[!0-9]*) c=0 ;; esac
c=$((c + 1))
echo "$c" > "$D/bootcount"

if [ "$c" -ge 4 ]; then
  echo "bootloop-guard: $c boots without healthy confirmation" > "$D/PANIC"
  touch "$MODDIR/disable"
  setp sys.iosphysics.disable 1     # хуки в процессах увидят флаг и ничего не сделают
  exit 0
fi

exit 0
