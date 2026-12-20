# IosPhysics — LSPosed-модуль для POCO Launcher (com.mi.android.globallauncher)

Spring-физика в духе iOS, усиленный blur и «liquid glass» для папок.
**Статус: код написан без доступа к вашему APK и НЕ компилировался/не тестировался на устройстве**
(в среде, где он писался, нет сети для Gradle). Ожидайте пары правок при первой сборке и подбора имён.

## Что делает

| Файл | Механизм | Зависит от обфускации? |
|---|---|---|
| `CurveHooks.kt` | Ловит все `PathInterpolator` лаунчера, «замедляющие» кривые (y2≈1) подменяет на `SpringInterpolator` (аналитическая пружина) и подгоняет длительность под время успокоения. Плюс уменьшает `getScrollFriction` (длиннее инерция). | Нет (классы фреймворка) |
| `SpringForceHooks.kt` | DexKit ищет `SpringForce.setStiffness/setDampingRatio` по строкам исключений и ремапит значения на iOS-диапазон. Это рычаг для `RectFSpringAnim` (иконка → окно). | Нет (поиск по строкам) |
| `BlurHooks.kt` | Усиливает радиус в `SurfaceControl.Transaction.setBackgroundBlurRadius` / `Window.setBackgroundBlurRadius` (недавние, шторка в SystemUI). | Нет |
| `LiquidGlass.kt` | AGSL-линза (рефракция у края, хроматическая аберрация, блик, дим) на фоне за открытой папкой + пружинное появление. | Частично: нужно имя layout папки |

## Параметры пружин (`IosSpring.kt`)

Связь с SwiftUI точная: `stiffness = (2π / response)²`, `dampingRatio = dampingFraction`, масса 1.

| Профиль | response, с | damping | stiffness | ≈ settle |
|---|---|---|---|---|
| OPEN (иконка → окно) | 0.44 | 0.88 | ≈204 | ~0.55 с |
| CLOSE (окно → иконка) | 0.40 | 0.92 | ≈247 | ~0.42 с |
| RELEASE (отпускание свайпа) | 0.46 | 0.80 | ≈187 | ~0.6 с |
| FOLDER_OPEN | 0.42 | 0.80 | ≈224 | ~0.55 с |
| FOLDER_CLOSE | 0.36 | 0.90 | ≈305 | ~0.35 с |
| RECENTS | 0.50 | 0.86 | ≈158 | ~0.65 с |

Это **мои подобранные приближения** «ощущения» iOS, а не опубликованные значения Apple (про iOS 27 точных данных у меня нет).
Bezier-аналоги: open `(0.22, 1, 0.36, 1)`, close `(0.32, 0.72, 0, 1)`, ease-in-out `(0.42, 0, 0.58, 1)`.
Проекция инерции по формуле Apple: `distance = v/1000 · 0.998/(1−0.998)` — функция `Ios.project()`.

## Сборка

1. Android Studio (Ladybug+) → Open → папка `IosPhysics`. JDK 17.
2. Xposed API: если `api.xposed.info` недоступен — скачайте `api-82.jar`, положите в `app/libs/`, в `app/build.gradle.kts` замените строку `compileOnly("de.robv...")` на `compileOnly(files("libs/api-82.jar"))`.
3. Версию DexKit (`2.0.3`) сверьте с актуальной на GitHub LuckyPray/DexKit; если API DSL отличается — правьте `SpringForceHooks.kt`.
4. `compileSdk = 36`; если у вас в SDK есть платформа Android 17 — можно поднять.
5. Build → Build APK(s) → установить.

Структура: `AndroidManifest.xml` (meta-data `xposedmodule`, `xposedminversion`, `xposedscope`), `assets/xposed_init` (`dev.iosphysics.MainHook`), `res/values/arrays.xml` (scope). Используется классический Xposed API — LSPosed его поддерживает.

## Установка

1. LSPosed → Модули → включить **iOS Physics**, scope: POCO Launcher и System UI.
2. `su -c am force-stop com.mi.android.globallauncher` (и перезапуск SystemUI/ребут для блюра в шторке).
3. Логи: LSPosed → Журналы (фильтр `IosPhysics`).

## Подбор имён под ВАШ APK (JADX / MT Manager)

Включены `Config.LOG_CURVES` и `Config.LOG_LAYOUTS`. Откройте приложение/папку/недавние и смотрите лог:

- `PathInterpolator(...) <- класс.метод:строка` — кто создаёт кривую. Так находятся реальные классы переходов.
- `inflate layout='…' -> класс` — имена layout. Добавьте имя контейнера папки в `Config.FOLDER_LAYOUTS`.
- `probe[...]` в `SpringForceHooks.probe()` — добавьте свои строки из JADX, чтобы получить обфусцированные имена.

Что искать в JADX (Text search):

- `setBackgroundBlurRadius` — вызов в depth-контроллере (blur недавних/папок); имена платформенных методов не обфусцируются.
- `Spring stiffness constant must be positive.` — класс `SpringForce`; его пользователи — `RectFSpringAnim`, `SpringAnimationBuilder`.
- `user_folder` / `folder_icon` в ресурсах → layout папки; в классе — метод открытия `animateOpen` и закрытия (имя впишите в `Config.FOLDER_CLOSE_METHOD`).
- `TaskView` / `task_thumbnail` / `RecentsView` — карточки недавних (стеклянные карточки сюда не включены, нужен их класс).
- `RemoteAnimationTarget`, `SurfaceTransaction` — менеджер перехода «иконка → окно» (аналог `QuickstepTransitionManager`).

## Честные ограничения

- **Liquid glass — аппроксимация.** `RenderEffect` не умеет читать пиксели *под* view, поэтому эффект применяется к фону (Workspace/Hotseat) с линзой в прямоугольнике папки. Настоящий backdrop-sampling как в iOS платформой не предусмотрен.
- **Инерция свайпа вверх** считается кодом лаунчера (его скорость уходит в `SpringForce.startVelocity`); мы сохраняем её и меняем только жёсткость/демпфирование. Полная замена логики жеста требует хука на конкретный `AbsSwipeUpHandler`-аналог из вашего APK.
- Замена интерполяторов глобальна для процесса лаунчера: если какая-то анимация выглядит плохо, добавьте ей исключение (свойство в `SKIP_PROPERTIES` или условие по `caller()` из лога).
- Класс-имена в HyperOS 4 / Android 17 мне неизвестны, всё, что можно, сделано через платформенные API и поиск по строкам.
