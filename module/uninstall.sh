#!/system/bin/sh
# KernelSU запускает это при удалении модуля, когда pm ещё недоступен (ранняя стадия).
# Поэтому оставляем одноразовый скрипт в service.d: он дождётся загрузки, удалит APK и сам себя.
SD=/data/adb/service.d
mkdir -p "$SD"
cat > "$SD/iosphysics_cleanup.sh" <<'EOF'
#!/system/bin/sh
while [ "$(getprop sys.boot_completed)" != "1" ]; do sleep 3; done
sleep 10
pm uninstall dev.iosphysics >/dev/null 2>&1
rm -rf /data/adb/iosphysics
rm -f "$0"
EOF
chmod 755 "$SD/iosphysics_cleanup.sh"
exit 0
