package dev.iosphysics

import kotlin.math.ln
import kotlin.math.roundToInt

object Config {
    const val TAG = "IosPhysics"
    const val LAUNCHER = "com.mi.android.globallauncher"
    const val SYSTEMUI = "com.android.systemui"

    // ---------- Отладка (включите на время подбора имён, потом выключите) ----------
    /** Логировать каждый PathInterpolator: параметры + кто создал. Смотреть в LSPosed -> Logs. */
    const val LOG_CURVES = true
    /** Логировать имена layout'ов, содержащих "folder" / "recents" (для поиска нужных view). */
    const val LOG_LAYOUTS = true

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

    fun remapStiffness(k: Float): Float {
        val t = ((ln(k.coerceIn(50f, 10000f)) - ln(50f)) / (ln(10000f) - ln(50f)))
        return K_MIN + t * (K_MAX - K_MIN)
    }

    fun remapDamping(z: Float): Float = Z_MIN + z.coerceIn(0f, 1f) * (Z_MAX - Z_MIN)

    // ---------- Блюр ----------
    const val ENABLE_BLUR_REMAP = true
    const val BLUR_GAIN = 1.25f
    const val BLUR_MAX_PX = 150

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
