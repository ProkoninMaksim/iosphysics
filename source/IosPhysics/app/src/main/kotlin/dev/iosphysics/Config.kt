package dev.iosphysics

import kotlin.math.ln
import kotlin.math.roundToInt

object Config {
    const val TAG = "IosPhysics"
    const val LAUNCHER = "com.mi.android.globallauncher"
    const val SYSTEMUI = "com.android.systemui"

    // ---------- Отладка (включите на время подбора имён, потом выключите) ----------
    /** Логировать каждый PathInterpolator: параметры + кто создал. Смотреть в LSPosed -> Logs. */
    const val LOG_CURVES = false
    /** Логировать имена layout'ов, содержащих "folder" / "recents" (для поиска нужных view). */
    const val LOG_LAYOUTS = true

    /** Раз в 5 с писать счётчик setMatrix (доказывает, что Flutter-переходы идут через наш хук). */
    const val LOG_LEASH = true

    // ---------- Единый прогресс перехода (Transaction-хуки; основной рычаг для Flutter-лаунчера) ----------
    const val ENABLE_TRANSACTION_HOOKS = true
    /** true = «Hyper Spring» (заметный перелёт blur/скруглений ~9 %), false = спокойный iOS. Рантайм: setprop sys.iosphysics.hyper 0/1 */
    const val HYPER_DEFAULT = true
    /** Масштаб лиша, при котором прогресс = 1 (карточка недавних ≈ 0.30–0.45, иконка ≈ 0.15–0.25). Подберите по логу. */
    const val SCALE_MIN = 0.30f
    const val TAIL_TICK = true
    const val OVERRIDE_CORNER = true
    /** Экранный радиус окна: на весь экран -> в карточке (dp). CORNER_FULL_DP подгоните под скругление дисплея. */
    const val CORNER_FULL_DP = 44f
    const val CORNER_CARD_DP = 30f
    const val CORNER_MAX_LOCAL_PX = 400f
    /** true: blur растёт, когда окно уменьшается (как недавние). false: наоборот. */
    const val BLUR_AT_SMALL = true

    // ---------- SpringForce: в SystemUI (шторка/flingSpring) тоже, но мягко ----------
    const val SPRINGFORCE_IN_SYSTEMUI = true
    /** 0 = родные значения, 1 = полный ремап. */
    const val SPRING_BLEND = 0.6f

    // ---------- Замена кривых на пружину ----------
    const val ENABLE_CURVE_REPLACE = true
    /** Анимации вне этого диапазона длительности не трогаем (микро-фейды, ambient-анимации). */
    const val MIN_DURATION_MS = 150L
    const val MAX_DURATION_MS = 700L
    /** Свойства, где перелёт пружины выглядит плохо. */
    val SKIP_PROPERTIES = setOf("alpha", "textAlpha")
    /** Меньше трение у OverScroller = длиннее «глиссада» после броска (по умолчанию в Android 0.015). */
    const val SCROLL_FRICTION = 0.011f

    // ---------- Ремап пружин androidx.dynamicanimation.SpringForce ----------
    const val ENABLE_SPRINGFORCE_REMAP = true
    // stiffness в Android обычно 50..10000 (log-шкала) -> сжимаем в «айосный» диапазон
    const val K_MIN = 180f
    const val K_MAX = 420f
    // dampingRatio сжимаем в [Z_MIN, Z_MAX]: iOS system UI почти не «болтается»
    const val Z_MIN = 0.78f
    const val Z_MAX = 0.96f

    fun remapStiffness(k: Float, blend: Float = 1f): Float {
        val t = ((ln(k.coerceIn(50f, 10000f)) - ln(50f)) / (ln(10000f) - ln(50f)))
        val full = K_MIN + t * (K_MAX - K_MIN)
        return k + (full - k) * blend
    }

    fun remapDamping(z: Float, blend: Float = 1f): Float {
        val full = Z_MIN + z.coerceIn(0f, 1f) * (Z_MAX - Z_MIN)
        return z + (full - z) * blend
    }

    // ---------- Перенос из эталона HyperSpring (com.icehome.up), см. PATCH_NOTES.md ----------
    /** Прогресс-пружина зависит от направления (открытие/закрытие) по значениям iOS26-режима эталона. Только при hyper=false. */
    const val DIRECTIONAL_PROGRESS = true
    /** Множитель скорости всех пружин SpringParams (эталон: icehome_anim_speed, 1.0 = родная). */
    const val ANIM_SPEED = 1.0f

    // ---------- Эффект «падения»: низ уходит первым, верх догоняет с наклоном (только закрытие/сворачивание) ----------
    // Матрица SurfaceControl аффинная (2D): настоящей задержки по краям и 3D-перспективы нет. Эффект =
    // (1) якорь масштаба у верхнего края (низ едет дальше) + опережение по скорости, (2) сдвиг-наклон (shear) по X.
    // Позиция лиша компенсируется, чтобы якорь оставался на месте. Рантайм-выключатель: setprop sys.iosphysics.drop 0
    const val ENABLE_DROP = true
    /** Общая сила 0..1.5 (0 = выкл.). Умножает и опережение, и наклон. */
    const val DROP_STRENGTH = 1.0f
    /** Опережение низа, секунд «по скорости прогресса» (0.03..0.10). */
    const val DROP_LEAD_S = 0.05f
    /** Наклон: сдвиг низа по X как доля высоты окна (0.03..0.08). Знак — DROP_TILT_DIR. */
    const val DROP_TILT = 0.05f
    const val DROP_TILT_DIR = 1f
    /** Якорь в долях экрана: X (0.5 = центр) и Y (0 = верхний край, 0.12 = чуть ниже верха). */
    const val DROP_PIVOT_X = 0.5f
    const val DROP_PIVOT_Y = 0.12f
    /** Порог скорости прогресса (ед./с): ниже — эффекта нет (медленный драг пальцем, открытие). */
    const val DROP_RATE_MIN = 0.8f
    /** Жёсткие пределы безопасности: коэффициент высоты и модуль shear. */
    const val DROP_FY_MIN = 0.5f
    const val DROP_TILT_MAX = 0.12f
    /** Лог: раз в 2 с «scale / fy / tilt / pos» во время эффекта. */
    const val LOG_DROP = true

    // ---------- Блюр ----------
    const val ENABLE_BLUR_REMAP = true
    const val BLUR_GAIN = 1.25f
    const val BLUR_MAX_PX = 120

    fun remapBlur(r: Int): Int =
        if (r <= 0) 0 else (r * BLUR_GAIN).roundToInt().coerceAtMost(BLUR_MAX_PX)

    // ---------- Liquid glass для папок ----------
    const val ENABLE_FOLDER_GLASS = true
    /** Имена layout-ресурсов контейнера открытой папки. Дополните из лога LOG_LAYOUTS / JADX. */
    val FOLDER_LAYOUTS = setOf("user_folder_icon_normalized", "user_folder", "launcher_folder", "folder")
    /** Если знаете имя метода закрытия папки (в JADX), впишите: тогда стекло закроется синхронно. */
    val FOLDER_CLOSE_METHOD: String? = null
    const val GLASS_BLUR_SIGMA_PX = 22f
    const val GLASS_REFRACTION_PX = 26f
    const val GLASS_RIM_PX = 46f
    const val GLASS_CORNER_DP = 32f
    const val GLASS_DIM = 0.14f
}
