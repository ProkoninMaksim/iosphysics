# v0.4 — эффект «падения» (низ первым, верх следом) на Transaction-хуках
Убрано как нерабочее на 8.01.03.343: SpringParamsHooks, IconPress, UnlockZoom, probe-ref (Java-классов com.miui.home в сборке нет).

## Что делает эффект (DropEffect.kt + TransactionHooks.kt)
Только при закрытии/сворачивании (скорость прогресса > DROP_RATE_MIN). В setMatrix подменяется матрица:
- масштаб по Y с якорем у верха (DROP_PIVOT_Y) + опережение по скорости (DROP_LEAD_S) -> низ едет дальше верха;
- shear по X (DROP_TILT) -> наклон; позиция лиша компенсируется (setPosition), якорь не уезжает.
Ограничение: матрица аффинная 2D — перспективы и настоящей задержки между краями нет, это имитация.
Тюнинг без правки логики: Config.DROP_* . Выкл. на лету: `setprop sys.iosphysics.drop 0` (перезапуск лаунчера), полностью: ENABLE_DROP=false.

## Чеклист (LSPosed -> Logs или `logcat | grep IosPhysics`)
1. `TransactionHooks installed ... hyper=` и затем каждые 5 с `setMatrix calls=N` (N растёт на жесте).
2. Во время закрытия: `drop n=.. s=.. rate=.. fy=0.xx tiltX=0.0xx anchor=640,332` (fy<1 и tiltX≠0 = матрица реально меняется). Строки раз в 2 с.
3. При открытии приложения строк `drop` быть не должно (rate<0).
4. Нет `ERR[` и `Motion disabled after N errors`; `logcat -b crash` без падений лаунчера/SystemUI.
5. Артефакты (окно «уезжает», обрезка): снизьте DROP_STRENGTH / DROP_TILT или поправьте DROP_PIVOT_Y; откат — ENABLE_DROP=false или rollback.sh.
