# IosPhysics → установочный ZIP для KernelSU

## Что нельзя перенести в shell/prop (и почему)

Физика анимаций — это **код, выполняющийся внутри процесса лаунчера**. Свойствами и скриптами KernelSU это не воспроизвести:

| Часть | Почему нужна компиляция |
|---|---|
| `IosSpring.kt` (пружина, `SpringInterpolator`) | Математика, исполняемая каждый кадр в процессе приложения |
| `CurveHooks.kt` | Перехват `PathInterpolator`/`ValueAnimator` в ART — только через Xposed/LSPosed |
| `SpringForceHooks.kt` | DexKit (native `libdexkit.so`) ищет методы в DEX лаунчера и хукает их |
| `BlurHooks.kt` | Хук платформенных методов внутри процессов лаунчера и SystemUI |
| `LiquidGlass.kt` | AGSL-шейдер + `RenderEffect` на view лаунчера |
| `xposed_init`, `AndroidManifest.xml` | Метаданные Xposed-модуля, читаются LSPosed из **установленного APK** |

Поэтому ZIP — это **обёртка**: она доставляет готовый APK и безопасно устанавливает/откатывает его.
Скриптами KSU переносится только: установка/удаление APK, защита от бутлупа, аварийный выключатель, опциональные свойства.
`system.prop` оставлен пустым (только комментарии): подтвердить на вашей прошивке «рабочие» свойства блюра/композитора я не могу.

## Шаг 1. Собрать APK

```
cd source/IosPhysics
gradle wrapper --gradle-version 8.13      # один раз (Gradle-wrapper в проект не входил)
./gradlew assembleDebug
```
Результат: `app/build/outputs/apk/debug/app-debug.apk` (подписан debug-ключом — для установки этого достаточно).
Правки Gradle/DexKit при первой сборке возможны (см. `source/IosPhysics/README.md`).

## Шаг 2. Упаковать ZIP модуля

```
./pack.sh source/IosPhysics/app/build/outputs/apk/debug/app-debug.apk
```
`pack.sh` проверяет, что в APK есть `classes.dex`, `assets/xposed_init` → `dev.iosphysics.MainHook`,
`lib/arm64-v8a/libdexkit.so` и подпись; кладёт APK в `payload/`, считает SHA-256 и создаёт `IosPhysics-KSU-v0.1.zip`.
`customize.sh` при установке повторно сверяет хеш и содержимое APK и **прерывает установку**, если что-то не так
(а если APK в ZIP нет — тоже abort, «пустой» модуль не ставится).

## Шаг 3. Установка

1. KernelSU Manager → Модули → Установить из хранилища → `IosPhysics-KSU-v0.1.zip`.
2. Перезагрузка. После загрузки `service.sh` сам выполнит `pm install` (лог: `/data/adb/iosphysics/service.log`).
3. LSPosed → Модули → **iOS Physics** → включить → scope: `com.mi.android.globallauncher` и `com.android.systemui`.
   Автоматически это не делается намеренно: правка базы LSPosed скриптом хрупка.
4. `su -c am force-stop com.mi.android.globallauncher`.

## Защита и откат

| Механизм | Как работает |
|---|---|
| Счётчик загрузок | `post-fs-data.sh` +1 к `bootcount` при каждой загрузке; `service.sh` обнуляет через ~90 с, если лаунчер и SystemUI живы. 4-я неподтверждённая загрузка → `PANIC` + файл `disable` + флаг `sys.iosphysics.disable=1` |
| Аварийный флаг | Хуки (`MainHook.killSwitchOn`) читают `sys.iosphysics.disable`; при `1` ничего не хукают. Best-effort: SELinux может скрыть свойство от процесса |
| Сторож лаунчера | `service.sh` 4 минуты следит за PID лаунчера; ≥4 перезапусков → `rollback.sh` |
| Ручной откат | `su -c sh /data/adb/modules/iosphysics/rollback.sh` — флаг, `pm uninstall`, `disable`, перезапуск лаунчера |
| Удаление модуля | `uninstall.sh` оставляет одноразовый скрипт в `/data/adb/service.d`, он после загрузки удаляет APK |
| Safe Mode KernelSU | Отключает модули KSU, но **APK остаётся установленным** и LSPosed продолжит его грузить — после входа выполните `rollback.sh` |
| Без загрузки в систему | recovery/ADB: удалите `/data/adb/modules/iosphysics` или создайте там пустой файл `disable` |

Важно: **одного `disable` недостаточно** — хуки живут в APK под LSPosed. Реально выключает только удаление APK (`rollback.sh`) или отключение модуля в LSPosed.
Вернуть после отката: удалить `/data/adb/iosphysics/PANIC`, включить модуль в KSU, перезагрузиться (переустановка ZIP сбрасывает всё сама).

## Проверка после прошивки

```
su -c sh /data/adb/modules/iosphysics/action.sh        # или кнопка Action в менеджере
su -c cat /data/adb/iosphysics/service.log             # "APK установлен", "загрузка подтверждена"
su -c pm list packages dev.iosphysics                  # package:dev.iosphysics
su -c cat /data/adb/iosphysics/bootcount               # через ~2 мин после загрузки: 0
getprop sys.iosphysics.disable                         # пусто или 0
```
LSPosed → Журналы: строки `[IosPhysics] loaded into com.mi.android.globallauncher`, `hooked ...`, затем `PathInterpolator(...) <- класс` при анимациях.
Если `loaded into` нет — модуль не включён в LSPosed или не выбран scope.

## Что проверено, а что нет

Проверено в песочнице: синтаксис всех `.sh`, логика `customize.sh` на подменённом окружении, сборка ZIP `pack.sh` на тестовом APK.
**Не проверено**: сборка Kotlin-кода, установка на реальном KernelSU 3.3.2 / HyperOS 4, поведение `pm install` и SELinux на устройстве, работа хуков.
