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
want=$(sed -n 's/^versionCode=//p' "$MODDIR/module.prop" | head -n1)
have=$(cat "$D/installed_vc" 2>/dev/null)
if [ -f "$APK" ] && { ! pm path "$PKG" >/dev/null 2>&1 || [ "$have" != "$want" ]; }; then
  tmp=/data/local/tmp/iosphysics_install.apk
  if cp "$APK" "$tmp" && chmod 644 "$tmp"; then
    if out=$(pm install -r --user 0 "$tmp" 2>&1); then
      echo "$want" > "$D/installed_vc"
      log "APK установлен (vc=$want)"
    else
      log "install FAILED: $out"
      log "если INSTALL_FAILED_UPDATE_INCOMPATIBLE — другая подпись: удалите dev.iosphysics вручную (потеряется scope в LSPosed)"
    fi
    rm -f "$tmp"
  else
    log "не удалось скопировать APK в /data/local/tmp"
  fi
fi

# ---- опционально: свойства блюра (ВЫКЛЮЧЕНО по умолчанию, непроверено) ----
# Включить: touch /data/adb/iosphysics/enable_blur_props. Применяются только если ROM уже знает свойство.
if [ -f "$D/enable_blur_props" ]; then
  for p in persist.sys.background_blur_supported persist.sys.background_blur_status_default; do
    if [ -n "$(getprop "$p")" ]; then
      if command -v resetprop >/dev/null 2>&1; then resetprop "$p" true; else setprop "$p" true; fi
      log "set $p=true"
    else
      log "skip $p (нет в этой прошивке)"
    fi
  done
fi

# ---- сторож: краш-луп лаунчера + подтверждение здоровой загрузки ----
last=""; changes=0; t=0; confirmed=0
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
