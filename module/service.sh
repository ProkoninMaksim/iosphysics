#!/system/bin/sh
# Поздняя стадия: ставит APK, следит за лаунчером, подтверждает «здоровую» загрузку.
MODDIR=${0%/*}
D=/data/adb/iosphysics
PKG=dev.iosphysics
LAUNCHER=com.mi.android.globallauncher
SYSUI=com.android.systemui
APK="$MODDIR/payload/IosPhysics.apk"
LOG="$D/service.log"

mkdir -p "$D"
log() { echo "$(date '+%F %T') $*" >> "$LOG"; }

[ -f "$D/PANIC" ] && exit 0
[ -f "$MODDIR/disable" ] && exit 0
[ -f "$LOG" ] && [ "$(wc -c < "$LOG")" -gt 65536 ] && mv -f "$LOG" "$LOG.old"

# ---- ждём систему ----
while [ "$(getprop sys.boot_completed)" != "1" ]; do sleep 3; done
i=0
until pm path android >/dev/null 2>&1; do
  i=$((i + 1))
  [ "$i" -gt 40 ] && { log "pm не отвечает, выходим"; exit 0; }
  sleep 3
done
log "boot_completed, pm ready"

# ---- установка APK (однократно на versionCode) ----
# -t: допускает testOnly-сборки (debug из Actions/Android Studio), -r: переустановка, -d: даунгрейд версии
installed_now=0
want=$(sed -n 's/^versionCode=//p' "$MODDIR/module.prop" | head -n1)
have=$(cat "$D/installed_vc" 2>/dev/null)
if [ -f "$APK" ] && { ! pm path "$PKG" >/dev/null 2>&1 || [ "$have" != "$want" ]; }; then
  tmp=/data/local/tmp/iosphysics_install.apk
  if cp "$APK" "$tmp" && chmod 644 "$tmp"; then
    out=""
    for flags in "-r -t -d --user 0" "-r -t -d" "-r -t"; do
      if out=$(pm install $flags "$tmp" 2>&1); then
        echo "$want" > "$D/installed_vc"
        installed_now=1
        log "APK установлен (vc=$want, flags: $flags)"
        break
      fi
      log "install [$flags] FAILED: $out"
    done
    if [ "$installed_now" = 0 ]; then
      case "$out" in
        *UPDATE_INCOMPATIBLE*|*SIGNATURE*) log "другая подпись: удалите dev.iosphysics вручную (потеряется scope в LSPosed)" ;;
        *TEST_ONLY*) log "APK testOnly, а -t не помог — пересоберите без android:testOnly" ;;
      esac
    fi
    rm -f "$tmp"
  else
    log "не удалось скопировать APK в /data/local/tmp"
  fi
fi

setp() { if command -v resetprop >/dev/null 2>&1; then resetprop "$1" "$2"; else setprop "$1" "$2"; fi; }

# ---- профиль пружин: файл $D/hyper = 0|1 (по умолчанию 1: Hyper Spring). Хуки читают sys.iosphysics.hyper ----
case "$(cat "$D/hyper" 2>/dev/null)" in
  0) setp sys.iosphysics.hyper 0; log "profile: iOS (без перелёта)" ;;
  *) setp sys.iosphysics.hyper 1; log "profile: Hyper Spring" ;;
esac

# ---- после (пере)установки один раз перезапускаем лаунчер, чтобы LSPosed подгрузил хуки ----
if [ "$installed_now" = 1 ] && [ ! -f "$D/PANIC" ]; then
  sleep 3
  am force-stop "$LAUNCHER" >/dev/null 2>&1 && log "лаунчер перезапущен (подгрузка хуков)"
  sleep 15
  # диагностика: дошёл ли LSPosed до лаунчера (если нет — scope не включён или процесс не инжектится)
  if logcat -d -s LSPosedFramework:I 2>/dev/null | grep -q "IosPhysics\] loaded into $LAUNCHER"; then
    log "хуки в лаунчере: OK"
  else
    log "хуки в лаунчере: НЕТ -> LSPosed > iOS Physics > включить и отметить $LAUNCHER в scope"
  fi
fi

# ---- опционально: свойства блюра (ВЫКЛЮЧЕНО по умолчанию, непроверено) ----
# Включить: touch /data/adb/iosphysics/enable_blur_props. Применяются только если ROM уже знает свойство.
if [ -f "$D/enable_blur_props" ]; then
  for p in persist.sys.background_blur_supported persist.sys.background_blur_status_default; do
    if [ -n "$(getprop "$p")" ]; then
      cur=$(getprop "$p")
      case "$cur" in 0|1) v=1 ;; *) v=true ;; esac
      setp "$p" "$v"
      log "set $p=$v (было: $cur)"
    else
      log "skip $p (нет в этой прошивке)"
    fi
  done
fi

# ---- сторож: краш-луп лаунчера + подтверждение здоровой загрузки ----
last=""; changes=0; t=0; confirmed=0
[ "$installed_now" = 1 ] && last=$(pidof "$LAUNCHER" 2>/dev/null | cut -d' ' -f1)
while [ "$t" -lt 240 ]; do
  [ -f "$D/PANIC" ] && exit 0
  lp=$(pidof "$LAUNCHER" 2>/dev/null | cut -d' ' -f1)
  sp=$(pidof "$SYSUI" 2>/dev/null | cut -d' ' -f1)
  if [ -n "$lp" ] && [ "$lp" != "$last" ]; then
    [ -n "$last" ] && changes=$((changes + 1))
    last=$lp
  fi
  if [ "$changes" -ge 4 ]; then
    log "краш-луп лаунчера ($changes перезапусков) -> rollback"
    sh "$MODDIR/rollback.sh" launcher-crashloop
    exit 0
  fi
  if [ "$confirmed" = 0 ] && [ "$t" -ge 90 ] && [ -n "$lp" ] && [ -n "$sp" ] && [ "$changes" -eq 0 ]; then
    echo 0 > "$D/bootcount"
    confirmed=1
    log "загрузка подтверждена"
  fi
  sleep 5
  t=$((t + 5))
done
log "сторож завершён (changes=$changes confirmed=$confirmed)"
exit 0
