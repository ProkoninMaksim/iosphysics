package dev.iosphysics

import android.content.res.Resources
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Эффект «падения» для лиша окна: чистая математика над матрицей [dsdx dtdy; dtdx dsdy] (порядок аргументов setMatrix).
 * Ничего не вызывает у системы сама — возвращает новую матрицу и компенсацию позиции.
 */
object DropEffect {
    @Volatile var off = false

    private val w: Float get() = Resources.getSystem().displayMetrics.widthPixels.toFloat()
    private val h: Float get() = Resources.getSystem().displayMetrics.heightPixels.toFloat()
    val anchorX: Float get() = w * Config.DROP_PIVOT_X
    val anchorY: Float get() = h * Config.DROP_PIVOT_Y

    /** @return [dsdx, dtdx, dtdy, dsdy] или null, если эффект не нужен/небезопасен (тогда матрица остаётся родной). */
    fun effective(s: Float, dsdx: Float, dtdx: Float, dtdy: Float, dsdy: Float): FloatArray? {
        if (!Config.ENABLE_DROP || off || Config.DROP_STRENGTH <= 0f) return null
        if (!(s.isFinite() && dsdx.isFinite() && dtdx.isFinite() && dtdy.isFinite() && dsdy.isFinite())) return null
        // чужая трансформация (поворот/неравномерный масштаб) — не трогаем
        if (abs(dtdx) > 1e-3f || abs(dtdy) > 1e-3f || abs(dsdx - dsdy) > 0.02f * s) return null

        val rate = Motion.rate
        val gate = smooth(((rate - Config.DROP_RATE_MIN) / Config.DROP_RATE_MIN).coerceIn(0f, 1f))
        if (gate <= 0f) return null                                  // открытие / медленный драг
        val r = ((1f - s) / (1f - Config.SCALE_MIN)).coerceIn(0f, 1f)
        val hump = 4f * r * (1f - r)                                 // 0 в начале и в конце -> нет скачка
        val k = Config.DROP_STRENGTH * gate * hump
        if (k < 0.002f) return null

        val rLead = min(1f, r + Config.DROP_LEAD_S * rate * k)       // низ «убегает» по скорости
        val syEff = 1f - rLead * (1f - Config.SCALE_MIN)
        val fy = (syEff / s).coerceIn(Config.DROP_FY_MIN, 1f)
        val tilt = (Config.DROP_TILT * k * s).coerceIn(-Config.DROP_TILT_MAX, Config.DROP_TILT_MAX) * Config.DROP_TILT_DIR
        return floatArrayOf(dsdx, dtdx, dtdy + tilt, dsdy * fy)
    }

    /** Позиция, при которой точка-якорь (в локальных координатах лиша) остаётся там, где её поставил оригинал. */
    fun compensate(o: FloatArray, e: FloatArray, px: Float, py: Float): FloatArray {
        val ax = anchorX; val ay = anchorY
        return floatArrayOf(
            px + (o[0] - e[0]) * ax + (o[2] - e[2]) * ay,
            py + (o[1] - e[1]) * ax + (o[3] - e[3]) * ay,
        )
    }

    private fun smooth(x: Float): Float = x * x * (3f - 2f * x)
}
